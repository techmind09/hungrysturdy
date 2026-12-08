package com.hungrysturdy

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.DialogFragment
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.Qualities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URI
import java.util.UUID

/**
 * Persistent settings manager for GokuHDProvider, Clone/Moved Domains,
 * Custom Title-Matching Stream Domains & Extractors.
 * Call GokuHdSettings.init(context) inside Plugin.load(context).
 */
object GokuHdSettings {
    private const val PREF_NAME = "gokuhd_plugin_settings_v2"
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    }

    private fun sp(): SharedPreferences? = prefs

    // --- Keys ---
    private const val KEY_DISABLED_SOURCES = "disabled_sources"
    private const val KEY_MIN_RES = "min_res"
    private const val KEY_MAX_RES = "max_res"
    private const val KEY_PREF_LANG = "pref_lang"
    private const val KEY_HIDE_OTHER_LANG = "hide_other_lang"
    private const val KEY_LINKS_PER_SOURCE = "links_per_source"
    private const val KEY_LINK_FORMAT = "link_format"
    private const val KEY_PARALLEL_FETCH = "parallel_fetch"
    private const val KEY_ANILIST_FALLBACK = "anilist_fallback"
    private const val KEY_TIMEOUT_SEC = "timeout_sec"
    private const val KEY_RETRY_ATTEMPTS = "retry_attempts"
    private const val KEY_GOKU_URL = "goku_url"
    private const val KEY_TOON_URL = "toon_url"
    private const val KEY_INFO_API = "info_api"
    private const val KEY_HOME_SECTIONS = "home_sections_json"
    private const val KEY_GOKU_CLONE_DOMAINS = "goku_clone_domains_json"
    private const val KEY_AUTO_FOLLOW_MOVED = "auto_follow_moved_domain"
    private const val KEY_CUSTOM_DOMAINS = "custom_stream_domains_json"
    private const val KEY_AUTO_MATCH_EXTRA = "auto_match_extra_domains"

    // --- Defaults ---
    const val DEFAULT_GOKU_URL = "https://gokuhd.nl"
    const val DEFAULT_TOON_URL = "https://toonplay.in"
    const val DEFAULT_INFO_API = "https://animesalt.streamindia.co.in/api"

    val customDomainModes = listOf("AUTO", "GOKU_CLONE", "TOON_API", "GENERIC_EMBED")

    data class SourceSpec(
        val id: String,
        val name: String,
        val testUrlProvider: () -> String
    )

    data class CustomDomainSource(
        val id: String = UUID.randomUUID().toString().take(8),
        val name: String,
        val baseUrl: String,
        val mode: String = "AUTO",
        val enabled: Boolean = true
    )

    val allSources: List<SourceSpec> = listOf(
        SourceSpec("gokuhd", "GokuHD (Main)") { gokuMainUrl },
        SourceSpec("toonplay", "ToonPlay / AnimeSalt") { "$infoApiBase/home" },
        SourceSpec("streamindia_extract", "StreamIndia Extract API") { "https://anime.streamindia.co.in/api/home" },
        SourceSpec("anilist", "AniList Fallback") { "https://graphql.anilist.co" },
        SourceSpec("ravok", "Ravok Extractor") { toonPlayMainUrl },
        SourceSpec("abyss", "AbyssPlayer Extractor") { toonPlayMainUrl },
        SourceSpec("flixcloud", "FlixCloud Extractor") { toonPlayMainUrl }
    )

    data class HomeSectionItem(
        val key: String,
        val title: String,
        val enabled: Boolean = true
    )

    fun defaultHomeSections(): List<HomeSectionItem> = listOf(
        HomeSectionItem("goku:/", "Home / Latest"),
        HomeSectionItem("goku:/series/", "Series"),
        HomeSectionItem("goku:/series/hindi-dubbed-series/", "Hindi Dubbed Series"),
        HomeSectionItem("goku:/series/english-dubbed-subbed-series/", "English Dubbed & Subbed"),
        HomeSectionItem("goku:/series/hindi-subbed-series/", "Hindi Subbed Series"),
        HomeSectionItem("goku:/movies/", "Movies"),
        HomeSectionItem("goku:/movies/hindi-dubbed-movies/", "Hindi Dubbed Movies"),
        HomeSectionItem("goku:/movies/english-dubbed-subbed-movies/", "English Dubbed & Subbed Movies"),
        HomeSectionItem("goku:/movies/hindi-subbed-movies/", "Hindi Subbed Movies"),
        HomeSectionItem("goku:/ongoing-series/", "Ongoing Series"),
        HomeSectionItem("goku:/trending/", "Trending"),
        HomeSectionItem("toon:global_latest_releases", "Global Latest Releases"),
        HomeSectionItem("toon:popular_series", "Most Popular TV Series"),
        HomeSectionItem("toon:popular_movies", "Blockbuster Anime Movies"),
        HomeSectionItem("toon:hero", "Featured Spotlight"),
        HomeSectionItem("goku:/language/hindi/", "Language: Hindi"),
        HomeSectionItem("goku:/language/english/", "Language: English"),
        HomeSectionItem("goku:/language/japanese/", "Language: Japanese"),
        HomeSectionItem("toon:lang:tel", "Language: Telugu"),
        HomeSectionItem("toon:lang:tam", "Language: Tamil"),
        HomeSectionItem("toon:lang:mal", "Language: Malayalam"),
        HomeSectionItem("toon:lang:kan", "Language: Kannada"),
        HomeSectionItem("toon:lang:ben", "Language: Bengali"),
        HomeSectionItem("goku:/genres/action/", "Genre: Action"),
        HomeSectionItem("goku:/genres/adventure/", "Genre: Adventure"),
        HomeSectionItem("goku:/genres/comedy/", "Genre: Comedy"),
        HomeSectionItem("goku:/genres/dark-fantasy/", "Genre: Dark Fantasy"),
        HomeSectionItem("goku:/genres/drama/", "Genre: Drama"),
        HomeSectionItem("goku:/genres/ecchi/", "Genre: Ecchi"),
        HomeSectionItem("goku:/genres/fantasy/", "Genre: Fantasy"),
        HomeSectionItem("goku:/genres/harem/", "Genre: Harem"),
        HomeSectionItem("goku:/genres/historical/", "Genre: Historical"),
        HomeSectionItem("goku:/genres/horror/", "Genre: Horror"),
        HomeSectionItem("goku:/genres/isekai/", "Genre: Isekai"),
        HomeSectionItem("goku:/genres/magic/", "Genre: Magic"),
        HomeSectionItem("goku:/genres/mystery/", "Genre: Mystery"),
        HomeSectionItem("goku:/genres/psychological/", "Genre: Psychological"),
        HomeSectionItem("goku:/genres/romance/", "Genre: Romance"),
        HomeSectionItem("goku:/genres/school/", "Genre: School"),
        HomeSectionItem("goku:/genres/sci-fi/", "Genre: Sci-Fi")
    )

    val resolutions = listOf("Any", "480p", "720p", "1080p", "2160p")
    val languages = listOf(
        "None", "Hindi", "English", "Japanese",
        "Telugu", "Tamil", "Malayalam", "Kannada", "Bengali"
    )
    val linksPerSourceOptions = listOf("All", "1", "2", "3", "5", "10")
    val linkFormats = listOf("Classic", "Emoji", "Clean", "Brackets", "Compact")

    fun normalizeDomainUrl(raw: String): String {
        val trimmed = raw.trim().removeSuffix("/")
        if (trimmed.isBlank()) return ""
        return if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    fun extractOrigin(url: String): String? {
        return try {
            val uri = URI(normalizeDomainUrl(url))
            val scheme = uri.scheme?.lowercase() ?: return null
            val host = uri.host?.lowercase() ?: return null
            val portPart = if (uri.port > 0 && uri.port != 80 && uri.port != 443) ":${uri.port}" else ""
            "$scheme://$host$portPart"
        } catch (_: Exception) {
            null
        }
    }

    // --- Getters / Setters ---
    var disabledSources: Set<String>
        get() = sp()?.getStringSet(KEY_DISABLED_SOURCES, emptySet())?.toSet() ?: emptySet()
        set(value) {
            sp()?.edit()?.putStringSet(KEY_DISABLED_SOURCES, value)?.apply()
        }

    fun isSourceEnabled(id: String): Boolean = !disabledSources.contains(id)

    var minResolution: String
        get() = sp()?.getString(KEY_MIN_RES, "Any") ?: "Any"
        set(value) {
            sp()?.edit()?.putString(KEY_MIN_RES, value)?.apply()
        }

    var maxResolution: String
        get() = sp()?.getString(KEY_MAX_RES, "Any") ?: "Any"
        set(value) {
            sp()?.edit()?.putString(KEY_MAX_RES, value)?.apply()
        }

    var preferredLanguage: String
        get() = sp()?.getString(KEY_PREF_LANG, "None") ?: "None"
        set(value) {
            sp()?.edit()?.putString(KEY_PREF_LANG, value)?.apply()
        }

    var hideOtherLanguages: Boolean
        get() = sp()?.getBoolean(KEY_HIDE_OTHER_LANG, false) ?: false
        set(value) {
            sp()?.edit()?.putBoolean(KEY_HIDE_OTHER_LANG, value)?.apply()
        }

    var linksPerSource: String
        get() = sp()?.getString(KEY_LINKS_PER_SOURCE, "All") ?: "All"
        set(value) {
            sp()?.edit()?.putString(KEY_LINKS_PER_SOURCE, value)?.apply()
        }

    fun maxLinksPerSourceInt(): Int? = linksPerSource.toIntOrNull()

    var linkFormat: String
        get() = sp()?.getString(KEY_LINK_FORMAT, "Classic") ?: "Classic"
        set(value) {
            sp()?.edit()?.putString(KEY_LINK_FORMAT, value)?.apply()
        }

    var parallelFetch: Boolean
        get() = sp()?.getBoolean(KEY_PARALLEL_FETCH, true) ?: true
        set(value) {
            sp()?.edit()?.putBoolean(KEY_PARALLEL_FETCH, value)?.apply()
        }

    var anilistFallback: Boolean
        get() = sp()?.getBoolean(KEY_ANILIST_FALLBACK, true) ?: true
        set(value) {
            sp()?.edit()?.putBoolean(KEY_ANILIST_FALLBACK, value)?.apply()
        }

    var timeoutSeconds: Int
        get() = sp()?.getInt(KEY_TIMEOUT_SEC, 25) ?: 25
        set(value) {
            sp()?.edit()?.putInt(KEY_TIMEOUT_SEC, value.coerceIn(5, 60))?.apply()
        }

    var retryAttempts: Int
        get() = sp()?.getInt(KEY_RETRY_ATTEMPTS, 3) ?: 3
        set(value) {
            sp()?.edit()?.putInt(KEY_RETRY_ATTEMPTS, value.coerceIn(1, 5))?.apply()
        }

    var gokuMainUrl: String
        get() = sp()?.getString(KEY_GOKU_URL, DEFAULT_GOKU_URL)?.let { normalizeDomainUrl(it) }
            ?.takeIf { it.isNotBlank() } ?: DEFAULT_GOKU_URL
        set(value) {
            val clean = normalizeDomainUrl(value)
            if (clean.isNotBlank()) sp()?.edit()?.putString(KEY_GOKU_URL, clean)?.apply()
        }

    var toonPlayMainUrl: String
        get() = sp()?.getString(KEY_TOON_URL, DEFAULT_TOON_URL)?.let { normalizeDomainUrl(it) }
            ?.takeIf { it.isNotBlank() } ?: DEFAULT_TOON_URL
        set(value) {
            val clean = normalizeDomainUrl(value)
            if (clean.isNotBlank()) sp()?.edit()?.putString(KEY_TOON_URL, clean)?.apply()
        }

    var infoApiBase: String
        get() = sp()?.getString(KEY_INFO_API, DEFAULT_INFO_API)?.let { normalizeDomainUrl(it) }
            ?.takeIf { it.isNotBlank() } ?: DEFAULT_INFO_API
        set(value) {
            val clean = normalizeDomainUrl(value)
            if (clean.isNotBlank()) sp()?.edit()?.putString(KEY_INFO_API, clean)?.apply()
        }

    var autoFollowMovedDomain: Boolean
        get() = sp()?.getBoolean(KEY_AUTO_FOLLOW_MOVED, true) ?: true
        set(value) {
            sp()?.edit()?.putBoolean(KEY_AUTO_FOLLOW_MOVED, value)?.apply()
        }

    var autoMatchExtraDomains: Boolean
        get() = sp()?.getBoolean(KEY_AUTO_MATCH_EXTRA, true) ?: true
        set(value) {
            sp()?.edit()?.putBoolean(KEY_AUTO_MATCH_EXTRA, value)?.apply()
        }

    // --- Clone / Moved Mirror Domains for GokuHD ---
    var gokuCloneDomains: List<String>
        get() {
            val raw = sp()?.getString(KEY_GOKU_CLONE_DOMAINS, null) ?: return emptyList()
            return try {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val u = normalizeDomainUrl(arr.optString(i))
                        if (u.isNotBlank()) add(u)
                    }
                }.distinct()
            } catch (_: Exception) {
                emptyList()
            }
        }
        set(value) {
            val clean = value.map { normalizeDomainUrl(it) }.filter { it.isNotBlank() }.distinct()
            sp()?.edit()?.putString(KEY_GOKU_CLONE_DOMAINS, JSONArray(clean).toString())?.apply()
        }

    fun allGokuCandidateDomains(): List<String> {
        return (listOf(gokuMainUrl) + gokuCloneDomains)
            .map { normalizeDomainUrl(it) }
            .filter { it.isNotBlank() }
            .distinct()
    }

    /**
     * When GokuHD moves to a new domain or a clone works while main is down,
     * promote the new domain to active mainUrl and keep the old domain in clones.
     */
    fun promoteActiveGokuDomain(newDomain: String) {
        val cleanNew = normalizeDomainUrl(newDomain)
        if (cleanNew.isBlank()) return
        val oldMain = gokuMainUrl
        if (oldMain.equals(cleanNew, ignoreCase = true)) return
        val updatedClones = (listOf(oldMain) + gokuCloneDomains)
            .map { normalizeDomainUrl(it) }
            .filter { it.isNotBlank() && !it.equals(cleanNew, ignoreCase = true) }
            .distinct()
        gokuMainUrl = cleanNew
        gokuCloneDomains = updatedClones
    }

    // --- Custom External Stream Domains (Auto Title-Matching) ---
    var customDomainSources: List<CustomDomainSource>
        get() {
            val raw = sp()?.getString(KEY_CUSTOM_DOMAINS, null) ?: return emptyList()
            return try {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val url = normalizeDomainUrl(o.optString("baseUrl"))
                        if (url.isBlank()) continue
                        val name = o.optString("name").trim().ifBlank {
                            extractOrigin(url)?.removePrefix("https://")?.removePrefix("http://") ?: "Custom"
                        }
                        val id = o.optString("id").ifBlank { UUID.randomUUID().toString().take(8) }
                        val mode = o.optString("mode", "AUTO").takeIf { it in customDomainModes } ?: "AUTO"
                        val enabled = o.optBoolean("enabled", true)
                        add(CustomDomainSource(id, name, url, mode, enabled))
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }
        set(value) {
            val arr = JSONArray()
            value.forEach { item ->
                val cleanUrl = normalizeDomainUrl(item.baseUrl)
                if (cleanUrl.isNotBlank()) {
                    arr.put(JSONObject().apply {
                        put("id", item.id)
                        put("name", item.name.trim())
                        put("baseUrl", cleanUrl)
                        put("mode", item.mode)
                        put("enabled", item.enabled)
                    })
                }
            }
            sp()?.edit()?.putString(KEY_CUSTOM_DOMAINS, arr.toString())?.apply()
        }

    fun getEnabledCustomDomains(): List<CustomDomainSource> {
        if (!autoMatchExtraDomains) return emptyList()
        return customDomainSources.filter { it.enabled && it.baseUrl.isNotBlank() }
    }

    /**
     * Checks if a URL redirects (301/302/meta-refresh/canonical) to a moved domain.
     * Returns the new origin URL if moved, or null if unchanged / failed.
     */
    suspend fun detectMovedDomain(url: String, timeoutSec: Long = timeoutSeconds.toLong()): String? {
        val clean = normalizeDomainUrl(url)
        val originalOrigin = extractOrigin(clean) ?: return null
        return try {
            val res = app.get(clean, timeout = timeoutSec)
            val finalOrigin = extractOrigin(res.url)
            if (finalOrigin != null && !finalOrigin.equals(originalOrigin, ignoreCase = true)) {
                return finalOrigin
            }
            val doc = Jsoup.parse(res.text)
            val canonical = doc.selectFirst("link[rel=canonical]")?.attr("href").orEmpty()
            val canonicalOrigin = extractOrigin(canonical)
            if (canonicalOrigin != null && !canonicalOrigin.equals(originalOrigin, ignoreCase = true)) {
                return canonicalOrigin
            }
            val metaRefresh = doc.selectFirst("meta[http-equiv=refresh]")?.attr("content").orEmpty()
            val refreshUrl = Regex("""(?i)url\s*=\s*['"]?([^'";\s]+)""").find(metaRefresh)?.groupValues?.get(1).orEmpty()
            val refreshOrigin = extractOrigin(refreshUrl)
            if (refreshOrigin != null && !refreshOrigin.equals(originalOrigin, ignoreCase = true)) {
                return refreshOrigin
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    fun getHomeSections(): List<HomeSectionItem> {
        val raw = sp()?.getString(KEY_HOME_SECTIONS, null)
        val defaults = defaultHomeSections()
        if (raw.isNullOrBlank()) return defaults
        return try {
            val arr = JSONArray(raw)
            val saved = mutableListOf<HomeSectionItem>()
            val seen = mutableSetOf<String>()
            val titleMap = defaults.associate { it.key to it.title }
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val key = obj.optString("key")
                if (key in titleMap && seen.add(key)) {
                    saved.add(HomeSectionItem(key, titleMap[key]!!, obj.optBoolean("enabled", true)))
                }
            }
            defaults.forEach { def ->
                if (seen.add(def.key)) saved.add(def)
            }
            saved
        } catch (_: Exception) {
            defaults
        }
    }

    fun saveHomeSections(items: List<HomeSectionItem>) {
        val arr = JSONArray()
        items.forEach {
            arr.put(JSONObject().apply {
                put("key", it.key)
                put("enabled", it.enabled)
            })
        }
        sp()?.edit()?.putString(KEY_HOME_SECTIONS, arr.toString())?.apply()
    }

    fun getEnabledMainPagePairs(): List<Pair<String, String>> {
        val base = gokuMainUrl
        val enabled = getHomeSections().filter { it.enabled }
        val active = if (enabled.isEmpty()) listOf(defaultHomeSections().first()) else enabled
        return active.map { item ->
            val resolved = if (item.key.startsWith("goku:")) {
                "$base${item.key.removePrefix("goku:")}"
            } else {
                item.key
            }
            resolved to item.title
        }
    }

    // --- Link Filter & Format Helpers ---
    private fun parseResValue(res: String): Int? = when (res.lowercase()) {
        "480p" -> 480
        "720p" -> 720
        "1080p" -> 1080
        "2160p", "4k" -> 2160
        else -> null
    }

    fun qualityLabelOf(quality: Int): String? {
        return if (quality > 0 && quality != Qualities.Unknown.value) "${quality}p" else null
    }

    fun shouldKeepLink(name: String, quality: Int): Boolean {
        val minQ = parseResValue(minResolution)
        val maxQ = parseResValue(maxResolution)
        if (quality > 0 && quality != Qualities.Unknown.value) {
            if (minQ != null && quality < minQ) return false
            if (maxQ != null && quality > maxQ) return false
        }
        if (hideOtherLanguages && preferredLanguage != "None") {
            val lower = name.lowercase()
            val isMulti = lower.contains("multi") || lower.contains("dual")
            if (!isMulti) {
                val otherLangs = languages.filter { it != "None" && !it.equals(preferredLanguage, true) }
                val mentionsPreferred = lower.contains(preferredLanguage.lowercase())
                val mentionsOther = otherLangs.any { lower.contains(it.lowercase()) }
                if (mentionsOther && !mentionsPreferred) return false
            }
        }
        return true
    }

    fun formatLinkName(
        source: String,
        server: String,
        lang: String? = null,
        qualityLabel: String? = null,
        formatOverride: String = linkFormat
    ): String {
        val cleanLang = lang?.takeIf { it.isNotBlank() }
        val cleanQual = qualityLabel?.takeIf { it.isNotBlank() }
        return when (formatOverride) {
            "Emoji" -> buildString {
                append("🎬 $source • ⚡ $server")
                if (cleanLang != null) append(" • 🌐 $cleanLang")
                if (cleanQual != null) append(" • 📺 $cleanQual")
            }
            "Clean" -> listOfNotNull(source, server, cleanLang, cleanQual).joinToString(" • ")
            "Brackets" -> listOfNotNull(source, server, cleanLang, cleanQual).joinToString(" ") { "[$it]" }
            "Compact" -> {
                val shortSrc = when {
                    source.equals("GokuHD", true) -> "GHD"
                    source.equals("ToonPlay", true) -> "TP"
                    else -> source.take(6)
                }
                listOfNotNull(shortSrc, cleanQual, cleanLang, server).joinToString(" · ")
            }
            else -> {
                if (cleanLang != null) "$source ($cleanLang - $server)"
                else "$source - $server"
            }
        }
    }

    fun exportJson(): String {
        return JSONObject().apply {
            put(KEY_DISABLED_SOURCES, JSONArray(disabledSources.toList()))
            put(KEY_MIN_RES, minResolution)
            put(KEY_MAX_RES, maxResolution)
            put(KEY_PREF_LANG, preferredLanguage)
            put(KEY_HIDE_OTHER_LANG, hideOtherLanguages)
            put(KEY_LINKS_PER_SOURCE, linksPerSource)
            put(KEY_LINK_FORMAT, linkFormat)
            put(KEY_PARALLEL_FETCH, parallelFetch)
            put(KEY_ANILIST_FALLBACK, anilistFallback)
            put(KEY_TIMEOUT_SEC, timeoutSeconds)
            put(KEY_RETRY_ATTEMPTS, retryAttempts)
            put(KEY_GOKU_URL, gokuMainUrl)
            put(KEY_TOON_URL, toonPlayMainUrl)
            put(KEY_INFO_API, infoApiBase)
            put(KEY_AUTO_FOLLOW_MOVED, autoFollowMovedDomain)
            put(KEY_AUTO_MATCH_EXTRA, autoMatchExtraDomains)
            put(KEY_GOKU_CLONE_DOMAINS, JSONArray(gokuCloneDomains))
            val customArr = JSONArray()
            customDomainSources.forEach { c ->
                customArr.put(JSONObject().apply {
                    put("id", c.id)
                    put("name", c.name)
                    put("baseUrl", c.baseUrl)
                    put("mode", c.mode)
                    put("enabled", c.enabled)
                })
            }
            put(KEY_CUSTOM_DOMAINS, customArr)
            val secArr = JSONArray()
            getHomeSections().forEach {
                secArr.put(JSONObject().put("key", it.key).put("enabled", it.enabled))
            }
            put(KEY_HOME_SECTIONS, secArr)
        }.toString(2)
    }

    fun importJson(raw: String): Boolean {
        return try {
            val obj = JSONObject(raw)
            obj.optJSONArray(KEY_DISABLED_SOURCES)?.let { arr ->
                val set = mutableSetOf<String>()
                for (i in 0 until arr.length()) set.add(arr.optString(i))
                disabledSources = set
            }
            if (obj.has(KEY_MIN_RES)) minResolution = obj.optString(KEY_MIN_RES, "Any")
            if (obj.has(KEY_MAX_RES)) maxResolution = obj.optString(KEY_MAX_RES, "Any")
            if (obj.has(KEY_PREF_LANG)) preferredLanguage = obj.optString(KEY_PREF_LANG, "None")
            if (obj.has(KEY_HIDE_OTHER_LANG)) hideOtherLanguages = obj.optBoolean(KEY_HIDE_OTHER_LANG, false)
            if (obj.has(KEY_LINKS_PER_SOURCE)) linksPerSource = obj.optString(KEY_LINKS_PER_SOURCE, "All")
            if (obj.has(KEY_LINK_FORMAT)) linkFormat = obj.optString(KEY_LINK_FORMAT, "Classic")
            if (obj.has(KEY_PARALLEL_FETCH)) parallelFetch = obj.optBoolean(KEY_PARALLEL_FETCH, true)
            if (obj.has(KEY_ANILIST_FALLBACK)) anilistFallback = obj.optBoolean(KEY_ANILIST_FALLBACK, true)
            if (obj.has(KEY_TIMEOUT_SEC)) timeoutSeconds = obj.optInt(KEY_TIMEOUT_SEC, 25)
            if (obj.has(KEY_RETRY_ATTEMPTS)) retryAttempts = obj.optInt(KEY_RETRY_ATTEMPTS, 3)
            if (obj.has(KEY_GOKU_URL)) gokuMainUrl = obj.optString(KEY_GOKU_URL, DEFAULT_GOKU_URL)
            if (obj.has(KEY_TOON_URL)) toonPlayMainUrl = obj.optString(KEY_TOON_URL, DEFAULT_TOON_URL)
            if (obj.has(KEY_INFO_API)) infoApiBase = obj.optString(KEY_INFO_API, DEFAULT_INFO_API)
            if (obj.has(KEY_AUTO_FOLLOW_MOVED)) autoFollowMovedDomain = obj.optBoolean(KEY_AUTO_FOLLOW_MOVED, true)
            if (obj.has(KEY_AUTO_MATCH_EXTRA)) autoMatchExtraDomains = obj.optBoolean(KEY_AUTO_MATCH_EXTRA, true)
            obj.optJSONArray(KEY_GOKU_CLONE_DOMAINS)?.let { arr ->
                val list = mutableListOf<String>()
                for (i in 0 until arr.length()) list.add(arr.optString(i))
                gokuCloneDomains = list
            }
            obj.optJSONArray(KEY_CUSTOM_DOMAINS)?.let { arr ->
                val list = mutableListOf<CustomDomainSource>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val u = normalizeDomainUrl(o.optString("baseUrl"))
                    if (u.isBlank()) continue
                    list.add(
                        CustomDomainSource(
                            id = o.optString("id").ifBlank { UUID.randomUUID().toString().take(8) },
                            name = o.optString("name").ifBlank { "Custom" },
                            baseUrl = u,
                            mode = o.optString("mode", "AUTO"),
                            enabled = o.optBoolean("enabled", true)
                        )
                    )
                }
                customDomainSources = list
            }
            obj.optJSONArray(KEY_HOME_SECTIONS)?.let { arr ->
                val defaults = defaultHomeSections().associateBy { it.key }
                val list = mutableListOf<HomeSectionItem>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val k = o.optString("key")
                    val def = defaults[k] ?: continue
                    list.add(def.copy(enabled = o.optBoolean("enabled", true)))
                }
                if (list.isNotEmpty()) saveHomeSections(list)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun resetAll() {
        sp()?.edit()?.clear()?.apply()
    }
}

/**
 * StreamPlay-inspired dark modal settings UI for GokuHD Cloudstream plugin.
 * Supports Clone / Moved Domain auto-failover + Custom Title-Matching Stream Sources.
 */
class GokuHdSettingsDialog : DialogFragment() {

    private enum class Page(val title: String) {
        MAIN("GokuHD Settings"),
        SOURCES("Sources"),
        CUSTOM_DOMAINS("Other Stream Domains"),
        FILTERS("Link Filters"),
        APPEARANCE("Link Appearance"),
        SECTIONS("Home Sections"),
        SPEED("Speed"),
        DOMAINS("Clone & Moved Domains"),
        BACKUP("Backup & Restore")
    }

    private enum class TestStatus { IDLE, TESTING, ONLINE, OFFLINE, MOVED }

    // Palette matching dark StreamPlay Settings design
    private val bgWindow = Color.parseColor("#0E0E12")
    private val bgCard = Color.parseColor("#18181F")
    private val bgCardStroke = Color.parseColor("#252530")
    private val bgInput = Color.parseColor("#131319")
    private val accent = Color.parseColor("#6C6CE5")
    private val saveBg = Color.parseColor("#1E2442")
    private val saveStroke = Color.parseColor("#323B6B")
    private val saveText = Color.parseColor("#C7D2FE")
    private val textPrimary = Color.parseColor("#F4F4F8")
    private val textMuted = Color.parseColor("#8E8E9E")
    private val greenColor = Color.parseColor("#22C55E")
    private val redColor = Color.parseColor("#EF4444")
    private val amberColor = Color.parseColor("#F59E0B")
    private val cyanColor = Color.parseColor("#38BDF8")

    private val uiScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var currentPage: Page = Page.MAIN

    // Draft state (committed on Save)
    private lateinit var draftDisabledSources: MutableSet<String>
    private lateinit var draftHomeSections: MutableList<GokuHdSettings.HomeSectionItem>
    private lateinit var draftCloneDomains: MutableList<String>
    private lateinit var draftCustomDomains: MutableList<GokuHdSettings.CustomDomainSource>
    private var draftMinRes = "Any"
    private var draftMaxRes = "Any"
    private var draftPrefLang = "None"
    private var draftHideOtherLang = false
    private var draftLinksPerSource = "All"
    private var draftLinkFormat = "Classic"
    private var draftParallelFetch = true
    private var draftAniListFallback = true
    private var draftAutoFollowMoved = true
    private var draftAutoMatchExtra = true
    private var draftTimeoutSec = 25
    private var draftRetryAttempts = 3
    private var draftGokuUrl = GokuHdSettings.DEFAULT_GOKU_URL
    private var draftToonUrl = GokuHdSettings.DEFAULT_TOON_URL
    private var draftInfoApi = GokuHdSettings.DEFAULT_INFO_API

    private val sourceTestStatus = mutableMapOf<String, TestStatus>()
    private val testDetailMessage = mutableMapOf<String, String>()
    private var sourceSearchQuery = ""
    private var newCustomMode = "AUTO"

    private lateinit var titleView: TextView
    private lateinit var backBtn: TextView
    private lateinit var contentContainer: FrameLayout

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun roundedBg(
        fill: Int,
        radiusDp: Int = 14,
        strokeColor: Int? = null,
        strokeWidthDp: Int = 1
    ): GradientDrawable = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radiusDp).toFloat()
        if (strokeColor != null) setStroke(dp(strokeWidthDp), strokeColor)
    }

    private fun loadDraftFromSettings() {
        draftDisabledSources = GokuHdSettings.disabledSources.toMutableSet()
        draftHomeSections = GokuHdSettings.getHomeSections().toMutableList()
        draftCloneDomains = GokuHdSettings.gokuCloneDomains.toMutableList()
        draftCustomDomains = GokuHdSettings.customDomainSources.toMutableList()
        draftMinRes = GokuHdSettings.minResolution
        draftMaxRes = GokuHdSettings.maxResolution
        draftPrefLang = GokuHdSettings.preferredLanguage
        draftHideOtherLang = GokuHdSettings.hideOtherLanguages
        draftLinksPerSource = GokuHdSettings.linksPerSource
        draftLinkFormat = GokuHdSettings.linkFormat
        draftParallelFetch = GokuHdSettings.parallelFetch
        draftAniListFallback = GokuHdSettings.anilistFallback
        draftAutoFollowMoved = GokuHdSettings.autoFollowMovedDomain
        draftAutoMatchExtra = GokuHdSettings.autoMatchExtraDomains
        draftTimeoutSec = GokuHdSettings.timeoutSeconds
        draftRetryAttempts = GokuHdSettings.retryAttempts
        draftGokuUrl = GokuHdSettings.gokuMainUrl
        draftToonUrl = GokuHdSettings.toonPlayMainUrl
        draftInfoApi = GokuHdSettings.infoApiBase
    }

    private fun commitDraftToSettings() {
        GokuHdSettings.disabledSources = draftDisabledSources
        GokuHdSettings.saveHomeSections(draftHomeSections)
        GokuHdSettings.gokuCloneDomains = draftCloneDomains
        GokuHdSettings.customDomainSources = draftCustomDomains
        GokuHdSettings.minResolution = draftMinRes
        GokuHdSettings.maxResolution = draftMaxRes
        GokuHdSettings.preferredLanguage = draftPrefLang
        GokuHdSettings.hideOtherLanguages = draftHideOtherLang
        GokuHdSettings.linksPerSource = draftLinksPerSource
        GokuHdSettings.linkFormat = draftLinkFormat
        GokuHdSettings.parallelFetch = draftParallelFetch
        GokuHdSettings.anilistFallback = draftAniListFallback
        GokuHdSettings.autoFollowMovedDomain = draftAutoFollowMoved
        GokuHdSettings.autoMatchExtraDomains = draftAutoMatchExtra
        GokuHdSettings.timeoutSeconds = draftTimeoutSec
        GokuHdSettings.retryAttempts = draftRetryAttempts
        GokuHdSettings.gokuMainUrl = draftGokuUrl
        GokuHdSettings.toonPlayMainUrl = draftToonUrl
        GokuHdSettings.infoApiBase = draftInfoApi
        Toast.makeText(requireContext(), "GokuHD settings saved", Toast.LENGTH_SHORT).show()
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val dialog = Dialog(requireContext())
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP && currentPage != Page.MAIN) {
                navigateTo(Page.MAIN)
                true
            } else {
                false
            }
        }
        return dialog
    }

    override fun onStart() {
        super.onStart()
        val dm = resources.displayMetrics
        val maxW = (dm.widthPixels * 0.94f).toInt().coerceAtMost(dp(460))
        val maxH = (dm.heightPixels * 0.88f).toInt()
        dialog?.window?.setLayout(maxW, maxH)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        GokuHdSettings.init(requireContext())
        loadDraftFromSettings()

        val root = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(bgWindow, 22, bgCardStroke, 1)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }

        val topBar = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(2), 0, dp(12))
        }

        backBtn = TextView(requireContext()).apply {
            text = "‹"
            textSize = 26f
            setTextColor(textPrimary)
            setPadding(dp(4), 0, dp(12), dp(2))
            visibility = View.GONE
            setOnClickListener { navigateTo(Page.MAIN) }
        }

        titleView = TextView(requireContext()).apply {
            text = Page.MAIN.title
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val saveBtn = TextView(requireContext()).apply {
            text = "✓  Save"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(saveText)
            background = roundedBg(saveBg, 20, saveStroke, 1)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setOnClickListener {
                commitDraftToSettings()
                dismiss()
            }
        }

        topBar.addView(backBtn)
        topBar.addView(titleView)
        topBar.addView(saveBtn)
        root.addView(topBar)

        contentContainer = FrameLayout(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        root.addView(contentContainer)

        navigateTo(Page.MAIN)
        return root
    }

    override fun onDestroyView() {
        super.onDestroyView()
        uiScope.cancel()
    }

    private fun navigateTo(page: Page) {
        currentPage = page
        titleView.text = page.title
        backBtn.visibility = if (page == Page.MAIN) View.GONE else View.VISIBLE
        contentContainer.removeAllViews()

        val pageView = when (page) {
            Page.MAIN -> buildMainPage()
            Page.SOURCES -> buildSourcesPage()
            Page.CUSTOM_DOMAINS -> buildCustomStreamDomainsPage()
            Page.FILTERS -> buildFiltersPage()
            Page.APPEARANCE -> buildAppearancePage()
            Page.SECTIONS -> buildHomeSectionsPage()
            Page.SPEED -> buildSpeedPage()
            Page.DOMAINS -> buildDomainsPage()
            Page.BACKUP -> buildBackupPage()
        }
        contentContainer.addView(pageView)
    }

    // =========================================================================
    // MAIN DASHBOARD
    // =========================================================================
    private fun buildMainPage(): View {
        val scroll = ScrollView(requireContext()).apply { isVerticalScrollBarEnabled = false }
        val col = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }

        val totalBuiltIn = GokuHdSettings.allSources.size
        val enabledBuiltIn = totalBuiltIn - draftDisabledSources.size
        val enabledCustom = draftCustomDomains.count { it.enabled }

        val heroCard = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#171E3B"), Color.parseColor("#12131C"))
            ).apply {
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.parseColor("#27305A"))
            }
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }

        val badgeRow = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val pillBadge = TextView(requireContext()).apply {
            text = "$enabledBuiltIn/$totalBuiltIn core on"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#6EE7B7"))
            background = roundedBg(Color.parseColor("#16302B"), 12, Color.parseColor("#245349"), 1)
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }

        val extraBadge = TextView(requireContext()).apply {
            text = "+$enabledCustom custom • ${draftCloneDomains.size} clones"
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#93C5FD"))
            background = roundedBg(Color.parseColor("#17253B"), 12, Color.parseColor("#25416B"), 1)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(8) }
        }

        badgeRow.addView(pillBadge)
        badgeRow.addView(extraBadge)

        val heroDesc = TextView(requireContext()).apply {
            text = "GokuHD + ToonPlay hybrid engine with Moved/Clone URL failover & automatic title-matching custom stream domains."
            textSize = 12.5f
            setTextColor(textMuted)
            setPadding(0, dp(8), 0, 0)
        }

        heroCard.addView(badgeRow)
        heroCard.addView(heroDesc)
        col.addView(heroCard)

        col.addView(sectionLabel("Links & Sources"))
        col.addView(
            navCard(
                icon = "📡",
                iconBg = Color.parseColor("#163329"),
                title = "Source Toggles",
                subtitle = "$enabledBuiltIn/$totalBuiltIn enabled • Test live availability"
            ) { navigateTo(Page.SOURCES) }
        )
        col.addView(
            navCard(
                icon = "🔗",
                iconBg = Color.parseColor("#172A40"),
                title = "Other Stream Domains",
                subtitle = "$enabledCustom/${draftCustomDomains.size} auto title-match stream sites"
            ) { navigateTo(Page.CUSTOM_DOMAINS) }
        )
        col.addView(
            navCard(
                icon = "🚫",
                iconBg = Color.parseColor("#351A22"),
                title = "Link Filters",
                subtitle = "$draftMinRes–$draftMaxRes • Lang: $draftPrefLang"
            ) { navigateTo(Page.FILTERS) }
        )
        col.addView(
            navCard(
                icon = "🎨",
                iconBg = Color.parseColor("#332319"),
                title = "Link Appearance",
                subtitle = "$draftLinkFormat • Live preview"
            ) { navigateTo(Page.APPEARANCE) }
        )

        col.addView(sectionLabel("Domains & Content"))
        col.addView(
            navCard(
                icon = "🌐",
                iconBg = Color.parseColor("#1D2E3B"),
                title = "Clone & Moved Domains",
                subtitle = "${draftGokuUrl.removePrefix("https://")} • ${draftCloneDomains.size} mirror(s)"
            ) { navigateTo(Page.DOMAINS) }
        )
        val enabledRows = draftHomeSections.count { it.enabled }
        col.addView(
            navCard(
                icon = "🏠",
                iconBg = Color.parseColor("#1E2840"),
                title = "Home Sections",
                subtitle = "$enabledRows/${draftHomeSections.size} rows active • Choose & reorder"
            ) { navigateTo(Page.SECTIONS) }
        )

        col.addView(sectionLabel("Smart Loading & Data"))
        col.addView(
            navCard(
                icon = "⚡",
                iconBg = Color.parseColor("#332B15"),
                title = "Speed",
                subtitle = "Timeout ${draftTimeoutSec}s • Retries: $draftRetryAttempts"
            ) { navigateTo(Page.SPEED) }
        )
        col.addView(
            navCard(
                icon = "💾",
                iconBg = Color.parseColor("#242236"),
                title = "Backup & Restore",
                subtitle = "Copy your settings JSON or restore them"
            ) { navigateTo(Page.BACKUP) }
        )

        scroll.addView(col)
        return scroll
    }

    // =========================================================================
    // SUBPAGE 1: SOURCES / PROVIDER TOGGLES + LIVE TEST
    // =========================================================================
    private fun buildSourcesPage(): View {
        val root = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }

        val counterView = TextView(requireContext()).apply {
            textSize = 12.5f
            setTextColor(textMuted)
            setPadding(dp(2), 0, 0, dp(8))
        }

        val searchBox = EditText(requireContext()).apply {
            hint = "Search sources..."
            setText(sourceSearchQuery)
            setHintTextColor(textMuted)
            setTextColor(textPrimary)
            textSize = 14f
            isSingleLine = true
            background = roundedBg(bgInput, 12, bgCardStroke, 1)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }

        val actionsRow = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10))
        }

        val listContainer = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(requireContext()).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        scroll.addView(listContainer)

        fun refreshSourcesList() {
            val total = GokuHdSettings.allSources.size
            val enabled = total - draftDisabledSources.size
            counterView.text = "$enabled / $total core sources enabled"
            listContainer.removeAllViews()

            val filtered = GokuHdSettings.allSources.filter {
                sourceSearchQuery.isBlank() || it.name.contains(sourceSearchQuery, ignoreCase = true)
            }

            filtered.forEach { spec ->
                val row = LinearLayout(requireContext()).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = roundedBg(bgCard, 12, bgCardStroke, 1)
                    setPadding(dp(10), dp(10), dp(12), dp(10))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(8) }
                }

                val cb = CheckBox(requireContext()).apply {
                    isChecked = !draftDisabledSources.contains(spec.id)
                    buttonTintList = ColorStateList.valueOf(accent)
                    setOnCheckedChangeListener { _, checked ->
                        if (checked) draftDisabledSources.remove(spec.id)
                        else draftDisabledSources.add(spec.id)
                        counterView.text = "${total - draftDisabledSources.size} / $total core sources enabled"
                    }
                }

                val textCol = LinearLayout(requireContext()).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        leftMargin = dp(6)
                    }
                }

                textCol.addView(TextView(requireContext()).apply {
                    text = spec.name
                    textSize = 14.5f
                    setTextColor(textPrimary)
                    setTypeface(null, Typeface.BOLD)
                })

                buildStatusBadgeView(spec.id)?.let { textCol.addView(it) }

                val testBtn = TextView(requireContext()).apply {
                    text = "TEST"
                    textSize = 12f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(textMuted)
                    setPadding(dp(10), dp(6), dp(6), dp(6))
                    setOnClickListener {
                        runUrlTest(spec.id, spec.testUrlProvider()) { refreshSourcesList() }
                    }
                }

                row.addView(cb)
                row.addView(textCol)
                row.addView(testBtn)
                listContainer.addView(row)
            }
        }

        actionsRow.addView(actionChip("• Select All", greenColor) {
            draftDisabledSources.clear()
            refreshSourcesList()
        })
        actionsRow.addView(actionChip("• Deselect All", redColor) {
            draftDisabledSources.addAll(GokuHdSettings.allSources.map { it.id })
            refreshSourcesList()
        })
        actionsRow.addView(actionChip("• Test All", Color.parseColor("#60A5FA")) {
            GokuHdSettings.allSources.forEach { spec ->
                runUrlTest(spec.id, spec.testUrlProvider()) { refreshSourcesList() }
            }
        })

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                sourceSearchQuery = s?.toString().orEmpty()
                refreshSourcesList()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        root.addView(counterView)
        root.addView(searchBox)
        root.addView(actionsRow)
        root.addView(scroll)
        refreshSourcesList()
        return root
    }

    // =========================================================================
    // SUBPAGE 2: OTHER STREAM DOMAINS (AUTO TITLE-MATCHING SERVERS)
    // =========================================================================
    private fun buildCustomStreamDomainsPage(): View {
        val scroll = ScrollView(requireContext()).apply { isVerticalScrollBarEnabled = false }
        val col = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }

        col.addView(TextView(requireContext()).apply {
            text = "Add any other anime/movie site domain here. When you play a title in GokuHD, it automatically searches these domains, matches the title + episode, and plays their servers."
            textSize = 12.5f
            setTextColor(textMuted)
            setPadding(dp(2), 0, dp(2), dp(10))
        })

        col.addView(
            toggleCard(
                title = "Auto fetch title-matching streams",
                subtitle = "Automatically query all enabled domains below during playback",
                checked = draftAutoMatchExtra
            ) { draftAutoMatchExtra = it }
        )

        col.addView(sectionLabel("Add Other Domain Source"))

        val addCard = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(bgCard, 14, bgCardStroke, 1)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }

        val nameInput = EditText(requireContext()).apply {
            hint = "Source Name (e.g. AnimeWorld, GokuMirror)"
            setHintTextColor(textMuted)
            setTextColor(textPrimary)
            textSize = 13.5f
            isSingleLine = true
            background = roundedBg(bgInput, 10, bgCardStroke, 1)
            setPadding(dp(10), dp(9), dp(10), dp(9))
        }

        val urlInput = EditText(requireContext()).apply {
            hint = "Domain URL (e.g. https://site.com)"
            setHintTextColor(textMuted)
            setTextColor(textPrimary)
            textSize = 13.5f
            isSingleLine = true
            background = roundedBg(bgInput, 10, bgCardStroke, 1)
            setPadding(dp(10), dp(9), dp(10), dp(9))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }

        val modePickerBtn = TextView(requireContext()).apply {
            text = "Parser Mode: $newCustomMode  ▾"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#A5B4FC"))
            background = roundedBg(bgInput, 10, bgCardStroke, 1)
            setPadding(dp(12), dp(9), dp(12), dp(9))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
            setOnClickListener {
                showPickerDialog("Parser Mode", GokuHdSettings.customDomainModes, newCustomMode) { picked ->
                    newCustomMode = picked
                    text = "Parser Mode: $newCustomMode  ▾"
                }
            }
        }

        val listHolder = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }

        fun renderCustomList() {
            listHolder.removeAllViews()
            if (draftCustomDomains.isEmpty()) {
                listHolder.addView(TextView(requireContext()).apply {
                    text = "No extra domains added yet. Add a domain above to auto-fetch matching servers."
                    textSize = 12.5f
                    setTextColor(textMuted)
                    background = roundedBg(bgCard, 12, bgCardStroke, 1)
                    setPadding(dp(14), dp(14), dp(14), dp(14))
                })
                return
            }

            draftCustomDomains.forEachIndexed { idx, item ->
                val testKey = "custom_${item.id}"
                val row = LinearLayout(requireContext()).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = roundedBg(bgCard, 12, bgCardStroke, 1)
                    setPadding(dp(8), dp(10), dp(10), dp(10))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(8) }
                }

                val cb = CheckBox(requireContext()).apply {
                    isChecked = item.enabled
                    buttonTintList = ColorStateList.valueOf(accent)
                    setOnCheckedChangeListener { _, checked ->
                        draftCustomDomains[idx] = item.copy(enabled = checked)
                    }
                }

                val infoCol = LinearLayout(requireContext()).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        leftMargin = dp(4)
                        rightMargin = dp(6)
                    }
                }

                infoCol.addView(TextView(requireContext()).apply {
                    text = "${item.name}  [${item.mode}]"
                    textSize = 14f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(textPrimary)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })

                infoCol.addView(TextView(requireContext()).apply {
                    text = item.baseUrl
                    textSize = 11.5f
                    setTextColor(textMuted)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })

                buildStatusBadgeView(testKey)?.let { infoCol.addView(it) }

                val testBtn = TextView(requireContext()).apply {
                    text = "TEST"
                    textSize = 11.5f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(cyanColor)
                    setPadding(dp(8), dp(6), dp(8), dp(6))
                    setOnClickListener {
                        runUrlTest(testKey, item.baseUrl) { renderCustomList() }
                    }
                }

                val delBtn = TextView(requireContext()).apply {
                    text = "✕"
                    textSize = 14f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(redColor)
                    setPadding(dp(8), dp(6), dp(6), dp(6))
                    setOnClickListener {
                        draftCustomDomains.removeAt(idx)
                        renderCustomList()
                    }
                }

                row.addView(cb)
                row.addView(infoCol)
                row.addView(testBtn)
                row.addView(delBtn)
                listHolder.addView(row)
            }
        }

        val addBtn = TextView(requireContext()).apply {
            text = "+  Add Stream Domain"
            textSize = 14f
            gravity = Gravity.CENTER
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = roundedBg(accent, 12)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
            setOnClickListener {
                val cleanUrl = GokuHdSettings.normalizeDomainUrl(urlInput.text.toString())
                if (cleanUrl.isBlank() || !cleanUrl.contains(".")) {
                    Toast.makeText(requireContext(), "Enter a valid domain URL", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val cleanName = nameInput.text.toString().trim().ifBlank {
                    GokuHdSettings.extractOrigin(cleanUrl)?.removePrefix("https://")?.removePrefix("http://") ?: "Custom"
                }
                if (draftCustomDomains.any { it.baseUrl.equals(cleanUrl, ignoreCase = true) }) {
                    Toast.makeText(requireContext(), "Domain already added", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                draftCustomDomains.add(
                    GokuHdSettings.CustomDomainSource(
                        name = cleanName,
                        baseUrl = cleanUrl,
                        mode = newCustomMode,
                        enabled = true
                    )
                )
                nameInput.setText("")
                urlInput.setText("")
                renderCustomList()
            }
        }

        addCard.addView(nameInput)
        addCard.addView(urlInput)
        addCard.addView(modePickerBtn)
        addCard.addView(addBtn)
        col.addView(addCard)

        col.addView(sectionLabel("Added Stream Domains (${draftCustomDomains.size})"))
        col.addView(listHolder)
        renderCustomList()

        scroll.addView(col)
        return scroll
    }

    // =========================================================================
    // SUBPAGE 3: CLONE & MOVED DOMAINS + ENDPOINTS
    // =========================================================================
    private fun buildDomainsPage(): View {
        val scroll = ScrollView(requireContext()).apply { isVerticalScrollBarEnabled = false }
        val col = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }

        col.addView(sectionLabel("Moved Domain Auto-Recovery"))
        col.addView(
            toggleCard(
                title = "Auto-detect moved / redirected URL",
                subtitle = "Automatically switches GokuHD URL if domain redirects or moves to a new host",
                checked = draftAutoFollowMoved
            ) { draftAutoFollowMoved = it }
        )

        val detectStatusTv = TextView(requireContext()).apply {
            textSize = 12f
            setTextColor(textMuted)
            visibility = View.GONE
            setPadding(dp(4), dp(4), dp(4), dp(6))
        }

        val checkMovedBtn = TextView(requireContext()).apply {
            text = "🔄  Check & Auto-Update Moved Domain"
            textSize = 13.5f
            gravity = Gravity.CENTER
            setTypeface(null, Typeface.BOLD)
            setTextColor(saveText)
            background = roundedBg(saveBg, 12, saveStroke, 1)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
            setOnClickListener {
                detectStatusTv.visibility = View.VISIBLE
                detectStatusTv.setTextColor(amberColor)
                detectStatusTv.text = "Checking redirects for $draftGokuUrl..."
                uiScope.launch {
                    val moved = withContext(Dispatchers.IO) {
                        GokuHdSettings.detectMovedDomain(draftGokuUrl, draftTimeoutSec.toLong())
                    }
                    if (!isAdded) return@launch
                    if (moved != null) {
                        val old = GokuHdSettings.normalizeDomainUrl(draftGokuUrl)
                        if (old.isNotBlank() && !draftCloneDomains.any { it.equals(old, true) }) {
                            draftCloneDomains.add(0, old)
                        }
                        draftCloneDomains.removeAll { it.equals(moved, true) }
                        draftGokuUrl = moved
                        Toast.makeText(requireContext(), "Moved domain detected: $moved", Toast.LENGTH_LONG).show()
                        navigateTo(Page.DOMAINS)
                    } else {
                        detectStatusTv.setTextColor(greenColor)
                        detectStatusTv.text = "No redirect detected — current domain is active."
                    }
                }
            }
        }
        col.addView(checkMovedBtn)
        col.addView(detectStatusTv)

        col.addView(sectionLabel("Primary Endpoints"))
        col.addView(inputCard("GokuHD Active Main URL", draftGokuUrl, GokuHdSettings.DEFAULT_GOKU_URL) { draftGokuUrl = it })
        col.addView(inputCard("ToonPlay Main URL", draftToonUrl, GokuHdSettings.DEFAULT_TOON_URL) { draftToonUrl = it })
        col.addView(inputCard("StreamIndia Info API", draftInfoApi, GokuHdSettings.DEFAULT_INFO_API) { draftInfoApi = it })

        col.addView(sectionLabel("GokuHD Clone / Mirror / Backup URLs"))
        col.addView(TextView(requireContext()).apply {
            text = "If GokuHD main domain goes down or moves, these clone URLs are tried automatically in order."
            textSize = 12f
            setTextColor(textMuted)
            setPadding(dp(2), 0, dp(2), dp(8))
        })

        val cloneInputRow = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }

        val cloneInput = EditText(requireContext()).apply {
            hint = "https://gokuhd-clone.com"
            setHintTextColor(textMuted)
            setTextColor(textPrimary)
            textSize = 13.5f
            isSingleLine = true
            background = roundedBg(bgInput, 12, bgCardStroke, 1)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = dp(8)
            }
        }

        val clonesListCol = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }

        fun renderClones() {
            clonesListCol.removeAllViews()
            if (draftCloneDomains.isEmpty()) {
                clonesListCol.addView(TextView(requireContext()).apply {
                    text = "No clone/mirror URLs added yet."
                    textSize = 12.5f
                    setTextColor(textMuted)
                    background = roundedBg(bgCard, 12, bgCardStroke, 1)
                    setPadding(dp(12), dp(12), dp(12), dp(12))
                })
                return
            }

            draftCloneDomains.forEachIndexed { idx, cloneUrl ->
                val testKey = "clone_$cloneUrl"
                val row = LinearLayout(requireContext()).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = roundedBg(bgCard, 12, bgCardStroke, 1)
                    setPadding(dp(12), dp(10), dp(10), dp(10))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(8) }
                }

                val leftCol = LinearLayout(requireContext()).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        rightMargin = dp(6)
                    }
                }
                leftCol.addView(TextView(requireContext()).apply {
                    text = cloneUrl
                    textSize = 13.5f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(textPrimary)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                buildStatusBadgeView(testKey)?.let { leftCol.addView(it) }

                val useBtn = TextView(requireContext()).apply {
                    text = "USE"
                    textSize = 11.5f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(greenColor)
                    setPadding(dp(8), dp(6), dp(8), dp(6))
                    setOnClickListener {
                        val oldMain = GokuHdSettings.normalizeDomainUrl(draftGokuUrl)
                        draftCloneDomains.removeAt(idx)
                        if (oldMain.isNotBlank() && !oldMain.equals(cloneUrl, true)) {
                            draftCloneDomains.add(0, oldMain)
                        }
                        draftGokuUrl = cloneUrl
                        Toast.makeText(requireContext(), "Active GokuHD URL set to $cloneUrl", Toast.LENGTH_SHORT).show()
                        navigateTo(Page.DOMAINS)
                    }
                }

                val testBtn = TextView(requireContext()).apply {
                    text = "TEST"
                    textSize = 11.5f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(cyanColor)
                    setPadding(dp(6), dp(6), dp(6), dp(6))
                    setOnClickListener {
                        runUrlTest(testKey, cloneUrl, checkRedirect = true) { renderClones() }
                    }
                }

                val delBtn = TextView(requireContext()).apply {
                    text = "✕"
                    textSize = 13.5f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(redColor)
                    setPadding(dp(8), dp(6), dp(4), dp(6))
                    setOnClickListener {
                        draftCloneDomains.removeAt(idx)
                        renderClones()
                    }
                }

                row.addView(leftCol)
                row.addView(useBtn)
                row.addView(testBtn)
                row.addView(delBtn)
                clonesListCol.addView(row)
            }
        }

        val addCloneBtn = TextView(requireContext()).apply {
            text = "+ Add"
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = roundedBg(accent, 12)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setOnClickListener {
                val clean = GokuHdSettings.normalizeDomainUrl(cloneInput.text.toString())
                if (clean.isBlank() || !clean.contains(".")) {
                    Toast.makeText(requireContext(), "Enter a valid clone URL", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (!draftCloneDomains.any { it.equals(clean, true) } && !draftGokuUrl.equals(clean, true)) {
                    draftCloneDomains.add(clean)
                    cloneInput.setText("")
                    renderClones()
                } else {
                    Toast.makeText(requireContext(), "URL already exists", Toast.LENGTH_SHORT).show()
                }
            }
        }

        cloneInputRow.addView(cloneInput)
        cloneInputRow.addView(addCloneBtn)
        col.addView(cloneInputRow)
        col.addView(clonesListCol)
        renderClones()

        val resetBtn = TextView(requireContext()).apply {
            text = "Reset Default URLs"
            textSize = 14f
            gravity = Gravity.CENTER
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#FCA5A5"))
            background = roundedBg(Color.parseColor("#2A161A"), 12, Color.parseColor("#54242C"), 1)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
            setOnClickListener {
                draftGokuUrl = GokuHdSettings.DEFAULT_GOKU_URL
                draftToonUrl = GokuHdSettings.DEFAULT_TOON_URL
                draftInfoApi = GokuHdSettings.DEFAULT_INFO_API
                navigateTo(Page.DOMAINS)
            }
        }
        col.addView(resetBtn)

        scroll.addView(col)
        return scroll
    }

    // =========================================================================
    // SUBPAGE 4: LINK FILTERS
    // =========================================================================
    private fun buildFiltersPage(): View {
        val scroll = ScrollView(requireContext()).apply { isVerticalScrollBarEnabled = false }
        val col = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }

        col.addView(TextView(requireContext()).apply {
            text = "A link is hidden only when it says so. Links without that tag or resolution stay visible."
            textSize = 12.5f
            setTextColor(textMuted)
            setPadding(dp(2), 0, dp(2), dp(8))
        })

        col.addView(sectionLabel("Quality"))
        col.addView(pickerCard("Lowest resolution", draftMinRes) {
            showPickerDialog("Lowest resolution", GokuHdSettings.resolutions, draftMinRes) { picked ->
                draftMinRes = picked
                navigateTo(Page.FILTERS)
            }
        })
        col.addView(pickerCard("Highest resolution", draftMaxRes) {
            showPickerDialog("Highest resolution", GokuHdSettings.resolutions, draftMaxRes) { picked ->
                draftMaxRes = picked
                navigateTo(Page.FILTERS)
            }
        })

        col.addView(sectionLabel("Language"))
        col.addView(pickerCard("Preferred language", draftPrefLang) {
            showPickerDialog("Preferred language", GokuHdSettings.languages, draftPrefLang) { picked ->
                draftPrefLang = picked
                navigateTo(Page.FILTERS)
            }
        })
        col.addView(
            toggleCard(
                title = "Hide other languages",
                subtitle = "Hides links naming only other languages; Dual and Multi Audio stay",
                checked = draftHideOtherLang
            ) { draftHideOtherLang = it }
        )

        col.addView(sectionLabel("Amount"))
        col.addView(pickerCard("Links per source", draftLinksPerSource) {
            showPickerDialog("Links per source", GokuHdSettings.linksPerSourceOptions, draftLinksPerSource) { picked ->
                draftLinksPerSource = picked
                navigateTo(Page.FILTERS)
            }
        })

        scroll.addView(col)
        return scroll
    }

    // =========================================================================
    // SUBPAGE 5: LINK APPEARANCE (WITH LIVE PREVIEW)
    // =========================================================================
    private fun buildAppearancePage(): View {
        val scroll = ScrollView(requireContext()).apply { isVerticalScrollBarEnabled = false }
        val col = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }

        val previewBox = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(Color.parseColor("#141724"), 14, Color.parseColor("#293052"), 1)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        val previewHeader = TextView(requireContext()).apply {
            text = "Preview"
            textSize = 11.5f
            setTextColor(textMuted)
        }
        val previewLine1 = TextView(requireContext()).apply {
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary)
            setPadding(0, dp(6), 0, dp(2))
        }
        val previewLine2 = TextView(requireContext()).apply {
            textSize = 13.5f
            setTextColor(Color.parseColor("#C7D2FE"))
        }
        previewBox.addView(previewHeader)
        previewBox.addView(previewLine1)
        previewBox.addView(previewLine2)
        col.addView(previewBox)

        fun updatePreview() {
            previewLine1.text = GokuHdSettings.formatLinkName(
                source = "GokuHD",
                server = "NexDrive",
                lang = "Hindi",
                qualityLabel = "1080p",
                formatOverride = draftLinkFormat
            )
            previewLine2.text = GokuHdSettings.formatLinkName(
                source = "ToonPlay",
                server = "Server 1",
                lang = "Multi",
                qualityLabel = "720p",
                formatOverride = draftLinkFormat
            )
        }
        updatePreview()

        col.addView(sectionLabel("Format"))

        val descriptions = mapOf(
            "Classic" to "Original GokuHD & ToonPlay names (default)",
            "Emoji" to "Each tag paired with a clean icon",
            "Clean" to "Tags separated by dots, no icons",
            "Brackets" to "Each tag inside its own [box]",
            "Compact" to "Short tags built for smaller screens"
        )

        val radioMap = mutableMapOf<String, RadioButton>()
        GokuHdSettings.linkFormats.forEach { fmt ->
            val card = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = roundedBg(bgCard, 14, bgCardStroke, 1)
                setPadding(dp(14), dp(12), dp(12), dp(12))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            }

            val textCol = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            textCol.addView(TextView(requireContext()).apply {
                text = fmt
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(textPrimary)
            })
            textCol.addView(TextView(requireContext()).apply {
                text = descriptions[fmt].orEmpty()
                textSize = 12f
                setTextColor(textMuted)
                setPadding(0, dp(2), 0, dp(4))
            })
            textCol.addView(TextView(requireContext()).apply {
                text = GokuHdSettings.formatLinkName("GokuHD", "NexDrive", "Hindi", "1080p", fmt)
                textSize = 12f
                setTextColor(Color.parseColor("#A5B4FC"))
            })

            val rb = RadioButton(requireContext()).apply {
                isChecked = draftLinkFormat == fmt
                buttonTintList = ColorStateList.valueOf(accent)
                isClickable = false
            }
            radioMap[fmt] = rb

            card.setOnClickListener {
                draftLinkFormat = fmt
                radioMap.forEach { (k, btn) -> btn.isChecked = (k == fmt) }
                updatePreview()
            }

            card.addView(textCol)
            card.addView(rb)
            col.addView(card)
        }

        scroll.addView(col)
        return scroll
    }

    // =========================================================================
    // SUBPAGE 6: HOME SECTIONS (CHECKBOX + ▲ / ▼ REORDER)
    // =========================================================================
    private fun buildHomeSectionsPage(): View {
        val scroll = ScrollView(requireContext()).apply { isVerticalScrollBarEnabled = false }
        val col = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }

        fun renderRows() {
            col.removeAllViews()
            draftHomeSections.forEachIndexed { idx, item ->
                val row = LinearLayout(requireContext()).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = roundedBg(bgCard, 12, bgCardStroke, 1)
                    setPadding(dp(8), dp(8), dp(10), dp(8))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(6) }
                }

                val cb = CheckBox(requireContext()).apply {
                    isChecked = item.enabled
                    buttonTintList = ColorStateList.valueOf(accent)
                    setOnCheckedChangeListener { _, checked ->
                        draftHomeSections[idx] = item.copy(enabled = checked)
                    }
                }

                val label = TextView(requireContext()).apply {
                    text = item.title
                    textSize = 14f
                    setTextColor(textPrimary)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        leftMargin = dp(4)
                    }
                }

                val upBtn = TextView(requireContext()).apply {
                    text = "▲"
                    textSize = 14f
                    setTextColor(if (idx > 0) accent else Color.parseColor("#353545"))
                    setPadding(dp(10), dp(6), dp(8), dp(6))
                    setOnClickListener {
                        if (idx > 0) {
                            val moved = draftHomeSections.removeAt(idx)
                            draftHomeSections.add(idx - 1, moved)
                            renderRows()
                        }
                    }
                }

                val downBtn = TextView(requireContext()).apply {
                    text = "▼"
                    textSize = 14f
                    setTextColor(if (idx < draftHomeSections.lastIndex) accent else Color.parseColor("#353545"))
                    setPadding(dp(8), dp(6), dp(8), dp(6))
                    setOnClickListener {
                        if (idx < draftHomeSections.lastIndex) {
                            val moved = draftHomeSections.removeAt(idx)
                            draftHomeSections.add(idx + 1, moved)
                            renderRows()
                        }
                    }
                }

                row.addView(cb)
                row.addView(label)
                row.addView(upBtn)
                row.addView(downBtn)
                col.addView(row)
            }
        }

        renderRows()
        scroll.addView(col)
        return scroll
    }

    // =========================================================================
    // SUBPAGE 7: SPEED & NETWORK
    // =========================================================================
    private fun buildSpeedPage(): View {
        val scroll = ScrollView(requireContext()).apply { isVerticalScrollBarEnabled = false }
        val col = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }

        col.addView(sectionLabel("Execution"))
        col.addView(
            toggleCard(
                title = "Parallel multi-source loading",
                subtitle = "Queries GokuHD, ToonPlay, and all custom domains simultaneously",
                checked = draftParallelFetch
            ) { draftParallelFetch = it }
        )
        col.addView(
            toggleCard(
                title = "AniList catalog fallback",
                subtitle = "Falls back to AniList GraphQL if ToonPlay API returns empty pages",
                checked = draftAniListFallback
            ) { draftAniListFallback = it }
        )

        col.addView(sectionLabel("Time limits & retries"))
        col.addView(
            sliderCard(
                title = "Per source timeout (seconds)",
                subtitle = "How long a source may search before timing out",
                min = 5,
                max = 60,
                initial = draftTimeoutSec
            ) { draftTimeoutSec = it }
        )
        col.addView(
            sliderCard(
                title = "GokuHD retry attempts",
                subtitle = "Number of VegaNet retry passes on slow Cloudflare responses",
                min = 1,
                max = 5,
                initial = draftRetryAttempts
            ) { draftRetryAttempts = it }
        )

        scroll.addView(col)
        return scroll
    }

    // =========================================================================
    // SUBPAGE 8: BACKUP & RESTORE
    // =========================================================================
    private fun buildBackupPage(): View {
        val scroll = ScrollView(requireContext()).apply { isVerticalScrollBarEnabled = false }
        val col = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }

        val exportBtn = TextView(requireContext()).apply {
            text = "Copy Settings JSON to Clipboard"
            textSize = 14f
            gravity = Gravity.CENTER
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = roundedBg(accent, 12)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setOnClickListener {
                commitDraftToSettings()
                val cm = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("GokuHD Settings", GokuHdSettings.exportJson()))
                Toast.makeText(requireContext(), "Settings copied to clipboard", Toast.LENGTH_SHORT).show()
            }
        }
        col.addView(exportBtn)

        col.addView(sectionLabel("Restore from JSON"))
        val pasteBox = EditText(requireContext()).apply {
            hint = "Paste exported settings JSON here..."
            setHintTextColor(textMuted)
            setTextColor(textPrimary)
            textSize = 12.5f
            minLines = 5
            gravity = Gravity.TOP or Gravity.START
            background = roundedBg(bgInput, 12, bgCardStroke, 1)
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        col.addView(pasteBox)

        val importBtn = TextView(requireContext()).apply {
            text = "Import & Apply JSON"
            textSize = 14f
            gravity = Gravity.CENTER
            setTypeface(null, Typeface.BOLD)
            setTextColor(saveText)
            background = roundedBg(saveBg, 12, saveStroke, 1)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
            setOnClickListener {
                val ok = GokuHdSettings.importJson(pasteBox.text.toString())
                if (ok) {
                    loadDraftFromSettings()
                    Toast.makeText(requireContext(), "Settings restored!", Toast.LENGTH_SHORT).show()
                    navigateTo(Page.MAIN)
                } else {
                    Toast.makeText(requireContext(), "Invalid JSON format", Toast.LENGTH_SHORT).show()
                }
            }
        }
        col.addView(importBtn)

        val wipeBtn = TextView(requireContext()).apply {
            text = "Reset All Settings to Default"
            textSize = 13.5f
            gravity = Gravity.CENTER
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#FCA5A5"))
            background = roundedBg(Color.parseColor("#2A161A"), 12, Color.parseColor("#54242C"), 1)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
            setOnClickListener {
                GokuHdSettings.resetAll()
                loadDraftFromSettings()
                Toast.makeText(requireContext(), "All settings reset", Toast.LENGTH_SHORT).show()
                navigateTo(Page.MAIN)
            }
        }
        col.addView(wipeBtn)

        scroll.addView(col)
        return scroll
    }

    // =========================================================================
    // LIVE TEST HELPER & REUSABLE UI BUILDING BLOCKS
    // =========================================================================
    private fun runUrlTest(
        key: String,
        url: String,
        checkRedirect: Boolean = false,
        onUpdate: () -> Unit
    ) {
        sourceTestStatus[key] = TestStatus.TESTING
        testDetailMessage.remove(key)
        onUpdate()
        uiScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val clean = GokuHdSettings.normalizeDomainUrl(url)
                    val res = app.get(clean, timeout = draftTimeoutSec.toLong())
                    val ok = res.code in 200..499
                    if (ok && checkRedirect) {
                        val orig = GokuHdSettings.extractOrigin(clean)
                        val fin = GokuHdSettings.extractOrigin(res.url)
                        if (orig != null && fin != null && !orig.equals(fin, true)) {
                            TestStatus.MOVED to "MOVED → $fin"
                        } else {
                            TestStatus.ONLINE to null
                        }
                    } else if (ok) {
                        TestStatus.ONLINE to null
                    } else {
                        TestStatus.OFFLINE to null
                    }
                } catch (_: Exception) {
                    TestStatus.OFFLINE to null
                }
            }
            sourceTestStatus[key] = result.first
            if (result.second != null) testDetailMessage[key] = result.second!!
            if (isAdded) onUpdate()
        }
    }

    private fun buildStatusBadgeView(key: String): TextView? {
        val st = sourceTestStatus[key] ?: TestStatus.IDLE
        if (st == TestStatus.IDLE) return null
        return TextView(requireContext()).apply {
            textSize = 10.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(8), dp(2), dp(8), dp(2))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
            when (st) {
                TestStatus.TESTING -> {
                    text = "TESTING..."
                    setTextColor(Color.WHITE)
                    background = roundedBg(amberColor, 10)
                }
                TestStatus.ONLINE -> {
                    text = "• ONLINE"
                    setTextColor(greenColor)
                    background = roundedBg(Color.parseColor("#132E1E"), 10, Color.parseColor("#1F5A38"), 1)
                }
                TestStatus.MOVED -> {
                    text = testDetailMessage[key] ?: "• MOVED"
                    setTextColor(cyanColor)
                    background = roundedBg(Color.parseColor("#132838"), 10, Color.parseColor("#214B6B"), 1)
                }
                TestStatus.OFFLINE -> {
                    text = "• OFFLINE"
                    setTextColor(redColor)
                    background = roundedBg(Color.parseColor("#331518"), 10, Color.parseColor("#6B2228"), 1)
                }
                else -> Unit
            }
        }
    }

    private fun sectionLabel(text: String): TextView = TextView(requireContext()).apply {
        this.text = text
        textSize = 12.5f
        setTypeface(null, Typeface.BOLD)
        setTextColor(textMuted)
        setPadding(dp(4), dp(14), 0, dp(8))
    }

    private fun navCard(
        icon: String,
        iconBg: Int,
        title: String,
        subtitle: String,
        onClick: () -> Unit
    ): View {
        val card = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBg(bgCard, 14, bgCardStroke, 1)
            setPadding(dp(12), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
            setOnClickListener { onClick() }
        }

        val iconTv = TextView(requireContext()).apply {
            text = icon
            textSize = 16f
            gravity = Gravity.CENTER
            background = roundedBg(iconBg, 10)
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
        }

        val textCol = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = dp(12)
                rightMargin = dp(8)
            }
        }
        textCol.addView(TextView(requireContext()).apply {
            text = title
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary)
        })
        textCol.addView(TextView(requireContext()).apply {
            text = subtitle
            textSize = 12f
            setTextColor(textMuted)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })

        val chevron = TextView(requireContext()).apply {
            text = "›"
            textSize = 20f
            setTextColor(textMuted)
        }

        card.addView(iconTv)
        card.addView(textCol)
        card.addView(chevron)
        return card
    }

    private fun pickerCard(title: String, value: String, onClick: () -> Unit): View {
        val card = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBg(bgCard, 14, bgCardStroke, 1)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
            setOnClickListener { onClick() }
        }

        val textCol = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        textCol.addView(TextView(requireContext()).apply {
            text = title
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary)
        })
        textCol.addView(TextView(requireContext()).apply {
            text = value
            textSize = 12.5f
            setTextColor(textMuted)
            setPadding(0, dp(2), 0, 0)
        })

        val chevron = TextView(requireContext()).apply {
            text = "›"
            textSize = 20f
            setTextColor(textMuted)
        }

        card.addView(textCol)
        card.addView(chevron)
        return card
    }

    private fun toggleCard(
        title: String,
        subtitle: String,
        checked: Boolean,
        onToggle: (Boolean) -> Unit
    ): View {
        val card = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBg(bgCard, 14, bgCardStroke, 1)
            setPadding(dp(14), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }

        val textCol = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = dp(10)
            }
        }
        textCol.addView(TextView(requireContext()).apply {
            text = title
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary)
        })
        textCol.addView(TextView(requireContext()).apply {
            text = subtitle
            textSize = 12f
            setTextColor(textMuted)
            setPadding(0, dp(2), 0, 0)
        })

        val sw = Switch(requireContext()).apply {
            isChecked = checked
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(accent, Color.parseColor("#323240"))
            )
            setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }
        }

        card.addView(textCol)
        card.addView(sw)
        return card
    }

    private fun sliderCard(
        title: String,
        subtitle: String,
        min: Int,
        max: Int,
        initial: Int,
        onChange: (Int) -> Unit
    ): View {
        val card = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(bgCard, 14, bgCardStroke, 1)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }

        val headerRow = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleTv = TextView(requireContext()).apply {
            text = title
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val valTv = TextView(requireContext()).apply {
            text = initial.toString()
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#818CF8"))
        }
        headerRow.addView(titleTv)
        headerRow.addView(valTv)

        val subTv = TextView(requireContext()).apply {
            text = subtitle
            textSize = 12f
            setTextColor(textMuted)
            setPadding(0, dp(3), 0, dp(10))
        }

        val bar = SeekBar(requireContext()).apply {
            this.max = max - min
            progress = (initial - min).coerceIn(0, max - min)
            thumbTintList = ColorStateList.valueOf(accent)
            progressTintList = ColorStateList.valueOf(accent)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val actual = min + progress
                    valTv.text = actual.toString()
                    onChange(actual)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }

        card.addView(headerRow)
        card.addView(subTv)
        card.addView(bar)
        return card
    }

    private fun inputCard(
        label: String,
        currentValue: String,
        hintText: String,
        onChanged: (String) -> Unit
    ): View {
        val card = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(bgCard, 14, bgCardStroke, 1)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        card.addView(TextView(requireContext()).apply {
            text = label
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary)
            setPadding(0, 0, 0, dp(6))
        })
        val et = EditText(requireContext()).apply {
            setText(currentValue)
            hint = hintText
            setHintTextColor(textMuted)
            setTextColor(textPrimary)
            textSize = 13.5f
            isSingleLine = true
            background = roundedBg(bgInput, 10, bgCardStroke, 1)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    onChanged(s?.toString().orEmpty())
                }

                override fun afterTextChanged(s: Editable?) {}
            })
        }
        card.addView(et)
        return card
    }

    private fun actionChip(label: String, dotColor: Int, onClick: () -> Unit): TextView =
        TextView(requireContext()).apply {
            text = label
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(dotColor)
            background = roundedBg(bgCard, 12, bgCardStroke, 1)
            setPadding(dp(10), dp(7), dp(10), dp(7))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(8) }
            setOnClickListener { onClick() }
        }

    private fun showPickerDialog(
        title: String,
        options: List<String>,
        current: String,
        onConfirm: (String) -> Unit
    ) {
        var selected = current
        val dlg = Dialog(requireContext())
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dlg.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val box = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(Color.parseColor("#13131A"), 20, bgCardStroke, 1)
            setPadding(dp(18), dp(16), dp(18), dp(16))
        }

        box.addView(TextView(requireContext()).apply {
            text = title
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textPrimary)
            setPadding(0, 0, 0, dp(10))
        })

        val scroll = ScrollView(requireContext()).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                if (options.size > 6) height = dp(280)
            }
        }
        val listCol = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
        val rowViews = mutableListOf<Pair<String, TextView>>()

        fun refreshMarks() {
            rowViews.forEach { (opt, tv) ->
                val isSel = opt == selected
                tv.text = if (isSel) "✓   $opt" else "     $opt"
                tv.setTextColor(if (isSel) textPrimary else textMuted)
                tv.setTypeface(null, if (isSel) Typeface.BOLD else Typeface.NORMAL)
            }
        }

        options.forEach { opt ->
            val tv = TextView(requireContext()).apply {
                textSize = 15f
                setPadding(dp(6), dp(11), dp(6), dp(11))
                setOnClickListener {
                    selected = opt
                    refreshMarks()
                }
            }
            rowViews.add(opt to tv)
            listCol.addView(tv)
        }
        refreshMarks()
        scroll.addView(listCol)
        box.addView(scroll)

        val footer = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(0, dp(14), 0, 0)
        }
        val cancelBtn = TextView(requireContext()).apply {
            text = "Cancel"
            textSize = 14f
            setTextColor(textMuted)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setOnClickListener { dlg.dismiss() }
        }
        val okBtn = TextView(requireContext()).apply {
            text = "Ok"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#0F0F14"))
            background = roundedBg(Color.WHITE, 20)
            setPadding(dp(22), dp(9), dp(22), dp(9))
            setOnClickListener {
                onConfirm(selected)
                dlg.dismiss()
            }
        }
        footer.addView(cancelBtn)
        footer.addView(okBtn)
        box.addView(footer)

        dlg.setContentView(box)
        dlg.show()
        dlg.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.84f).toInt().coerceAtMost(dp(380)),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }
}
