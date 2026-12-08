package com.hungrysturdy

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

object MovieFoxSettingsDialog {

    const val LOG_TAG = "MovieFoxDiag"
    private const val PREFS_NAME = "moviefox_ultra_max_v36"
    private const val CF_VERIFIED_MARKER = "__CF_VERIFIED__"
    private const val KEY_SRV_PREFIX = "mf_srv_"
    private const val KEY_EXT_PREFIX = "mf_ext_"
    private const val KEY_SRV_ORDER = "mf_srv_order_csv"
    private const val KEY_CS3_REPOS = "mf_cs3_repos_json"
    private const val KEY_CS3_SERVERS = "mf_cs3_servers_json"
    private const val KEY_DOMAIN_OVERRIDES = "mf_domain_overrides_json"
    private const val KEY_PURGED_GH_V2 = "mf_purged_github_repos_v2"
    private const val KEY_PURGED_DEAD_V3 = "mf_purged_dead_domains_v3"
    private const val KEY_CF_COOKIES = "mf_cf_cookies_json"
    private const val KEY_USE_WEBVIEW_CF = "mf_use_webview_cf"
    private const val KEY_SFLIX_HOST = "mf_sflix_host"
    private const val KEY_THEME = "mf_ui_theme"
    private const val KEY_PLAYER = "mf_preferred_player"
    private const val KEY_LINK_STYLE = "mf_link_appearance_style"
    private const val KEY_POSTER_PROVIDER = "mf_poster_provider"
    private const val KEY_POSTER_QUALITY = "mf_poster_quality"
    private const val KEY_SKIP_SDH = "mf_skip_sdh_subs"
    private const val KEY_SUB_CACHE = "mf_sub_session_cache"
    private const val KEY_Q_4K = "mf_q_4k_1440p"
    private const val KEY_Q_1080 = "mf_q_1080p"
    private const val KEY_Q_720 = "mf_q_720p"
    private const val KEY_Q_480 = "mf_q_480p"
    private const val KEY_HINDI_ONLY = "mf_hindi_providers_only"
    private const val KEY_LOW_BUFFER = "mf_low_buffer_mode"
    private const val KEY_DOWNLOAD_ONLY = "mf_download_only_mode"
    private const val KEY_AUTO_OFF_DEAD = "mf_auto_off_dead_servers"
    private const val KEY_BANNER_THUMB_URL = "mf_custom_banner_thumb_url"
    private const val KEY_UI_POSTER_TITLE = "mf_ui_poster_title"
    private const val KEY_UI_POSTER_SUBTITLE = "mf_ui_poster_subtitle"
    private const val KEY_UI_POSTER_BADGE = "mf_ui_poster_badge"
    private const val KEY_CONCURRENCY = "mf_concurrency"
    private const val KEY_TIMEOUT_SEC = "mf_timeout_sec"
    private const val KEY_SHUFFLE_HOME = "mf_shuffle_home_categories"
    private const val KEY_HOME_ORDER = "mf_home_order"
    private const val KEY_HOME_DISABLED = "mf_home_disabled"

    const val DEFAULT_POSTER_BADGE = "★ HUNGRYSTURDY SIGNATURE"
    const val DEFAULT_POSTER_TITLE = "MOVIEFOX ULTRA CORE"
    const val DEFAULT_POSTER_SUBTITLE = "Live Moved Domains • Smart CF Shield • Instant 4K/HD"

    const val CF_BYPASS_UA =
        "Mozilla/5.0 (Linux; Android 15; Infinix X6851) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36"

    val PLAYER_OPTIONS = listOf(
        "Default (ExoPlayer)",
        "MX Player",
        "MX Player Pro",
        "VLC Player"
    )

    val LINK_STYLE_OPTIONS = listOf(
        "Standard",
        "Enhanced",
        "Multi-Line",
        "Boxed",
        "Sleek"
    )

    val POSTER_PROVIDERS = listOf(
        "TMDB",
        "Cinemeta",
        "Stremio"
    )

    val POSTER_QUALITIES = listOf(
        "Low (w342)",
        "Medium (w500)",
        "High (w780)",
        "Original"
    )

    val SFLIX_HOSTS = listOf(
        "https://sflix.film",
        "https://h5-api.aoneroom.com"
    )

    data class ThemePalette(
        val id: String,
        val name: String,
        val primaryHex: String,
        val gradStart: String,
        val gradMid: String,
        val gradEnd: String
    )

    val UI_THEMES = listOf(
        ThemePalette("purple", "Indigo Neon", "#625BFF", "#12102B", "#23194F", "#0D1A2B"),
        ThemePalette("blue", "Cyber Blue", "#2563EB", "#09182D", "#0E294B", "#082538"),
        ThemePalette("emerald", "Emerald", "#059669", "#071F1B", "#0C2D24", "#08242B"),
        ThemePalette("crimson", "Crimson", "#E11D48", "#230B14", "#33101F", "#1B0E24"),
        ThemePalette("amber", "Gold Amber", "#D97706", "#211608", "#2E1C0A", "#1A1423")
    )

    data class ServerItem(
        val key: String,
        val name: String,
        val tag: String,
        val probeUrl: String,
        val accentHex: String,
        val isCustom: Boolean = false,
        val isHindi: Boolean = true,
        val category: String = "Movies",
        val runtimeBadge: String = "⚡ MF",
        val thumbnailUrl: String = "",
        val requiresCf: Boolean = false,
        val mirrorUrls: List<String> = emptyList()
    )

    data class ExtractorItem(
        val key: String,
        val name: String,
        val hosts: String,
        val tag: String
    )

    data class ServerHealthInfo(
        val key: String,
        val status: String,
        val isHealthy: Boolean,
        val httpCode: Int = 0,
        val latencyMs: Long = -1L,
        val detail: String = "",
        val updatedAt: String = ""
    )

    data class Cs3RepoConfig(
        val id: String,
        val name: String,
        val repoUrl: String,
        val repoType: String = "NUVIO", // NUVIO / STREMIO manifest addons only
        var enabled: Boolean = true,
        var serverCount: Int = 0
    )

    data class DiagLogEntry(
        val timestamp: String,
        val category: String,
        val source: String,
        val message: String,
        val latencyMs: Long = -1L
    ) {
        fun formatLine(): String {
            val msPart = if (latencyMs >= 0L) " [${latencyMs}ms]" else ""
            return "[$timestamp] [$category] [$source]$msPart $message"
        }
    }

    @Volatile
    private var appContext: Context? = null
    @Volatile
    private var cachedPrefs: SharedPreferences? = null
    @Volatile
    private var cachedCs3Repos: MutableList<Cs3RepoConfig>? = null
    private val cachedCs3Servers = CopyOnWriteArrayList<ServerItem>()
    private val diagLogs = CopyOnWriteArrayList<DiagLogEntry>()
    private val serverHealthMap = ConcurrentHashMap<String, ServerHealthInfo>()
    private val domainOverrideCache = ConcurrentHashMap<String, String>()
    private val bitmapCache = ConcurrentHashMap<String, Bitmap>()
    @Volatile
    private var cs3Loaded = false

    fun bindContext(ctx: Context?) {
        if (ctx != null) {
            appContext = ctx.applicationContext
            prefs(ctx.applicationContext)
        }
    }

    fun currentContext(): Context? = appContext

    val EXTRACTORS = listOf(
        ExtractorItem("xcloud", "XCloud HLS & Direct", "xcloud.tattoo • stream.xcloud1.lol • workers.dev", "HLS"),
        ExtractorItem("hubcloud", "HubCloud & VCloud & GamerXYT", "hubcloud.pw/dad/club/one • vcloud.* • gamerxyt.com", "10Gbps"),
        ExtractorItem("gdflix", "GDFlix & GDLink & FastDL", "gdflix.* • gdlink.* • fastdlserver.*", "R2/DL"),
        ExtractorItem("pixeldrain", "Pixeldrain (.com / .dev)", "pixeldrain.com • pixeldrain.dev", "FAST"),
        ExtractorItem("gdrive", "Google Drive Direct", "drive.google.com • usercontent.google.com", "GDRIVE"),
        ExtractorItem("streamtape", "StreamTape Mirrors", "streamtape.com/to/net/xyz • shavetape • strcloud", "MP4"),
        ExtractorItem("voe", "Voe Mirrors", "voe.sx • voe.to • voe.co", "HLS/MP4"),
        ExtractorItem("buzz_hb_go", "BuzzServer / HBPlay / GoFlix", "fuckingfast.net • hbplay.pages.dev • goflix.sbs", "MIRROR"),
        ExtractorItem("basejwp", "BaseJWP / Nitrox / NxStream", "itsnitrox.tech • nxstreamhub • vibuxer • vidprime", "WORKER"),
        ExtractorItem("jwp_embeds", "Lulu / Vidara / MegaCloud / Wish / Moon", "luluvid • vidara • megacloud • streamwish • filemoon", "EMBED")
    )

    // All 30 real, working servers with live moved/clone fallback domains & accurate Cloudflare flags.
    val BASE_SERVERS = listOf(
        // Fast Manifest Addon Streams (Direct JSON API — No Cloudflare WebView needed)
        ServerItem("mf_1", "MovieFox 1", "MANIFEST", "https://cncverse.dpdns.org/u/p_ij06hqyj40r4/manifest.json", "#38BDF8", false, true, "Movies", "⚡ MF", requiresCf = false),
        ServerItem("mf_2", "MovieFox 2", "MANIFEST", "https://pengu.uk/%7B%22auth_token%22%3A%22LIuypj1fVzaEnmUrpUmn7_RyN-Vad4fzSP3p5NRukRs%22%7D/manifest.json", "#A855F7", false, true, "Movies", "⚡ MF", requiresCf = false),
        ServerItem("mf_3", "MovieFox 3", "MANIFEST", "https://hdhub.thevolecitor.qzz.io/eyJ0b3Jib3giOiJ1bnNldCIsInF1YWxpdGllcyI6IjIxNjBwLDEwODBwLDcyMHAsNDgwcCIsInNvcnQiOiJkZXNjIiwiY29udGVudCI6ImxhdGluLGdlcm1hbixwb3J0dWd1ZXNlLGZyZW5jaCxpdGFsaWFuLGFzaWFuIiwiY2F0YWxvZ3MiOiJmZWF0dXJlZCxwb3B1bGFyIn0/manifest.json", "#10B981", false, true, "Movies", "⚡ MF", requiresCf = false),
        ServerItem("mf_4", "MovieFox 4", "MANIFEST", "https://free.flixnest.app/eNqNUctuwjAQ_BefQXKcQKX8SoVWJt40W9Z25EciqPrvNa9CgUNPlnd2RrMzXwIwRnSJNAPThIBT-UXQzH4GwzEF1DaCwzT7sBNtChkXAvqACLEb0GrRCiXVWq6VWp7Zy544YViOPh6fqRYLcZPqdMIPHwijaN83f5BBO4cMZ_oTTK7jbBC0yZxE22uOxQo6vWWEZjeYIW-vBi9To4n31ify7hG5yj7MX8bxn527sAwF7NID6WSvyb_TFxoQRx_S5W5yMZUWgEwJuCeQrN7qdaMkKSWd_FxV9dzEapa-3le1rGqWq5LznVoii9D7YHU6dtQMz_DBOyzYGPxEBgOw7zSXtTGgpWzP3tIEts4QfQ7dqbRbJ2Lz_QPhgdTs/manifest.json", "#F59E0B", false, true, "Movies", "⚡ MF", requiresCf = false),

        // Indian & Multi-Audio Movie/Series Sites (Verified Live Domains + Clone Mirrors + CF Flag)
        ServerItem(
            "hdhub4u", "HDHub4u", "4K/HI/DUAL", "https://new17.hdhub4u.cl/", "#10B981",
            false, true, "Movies", "⚡ MF", requiresCf = true,
            mirrorUrls = listOf("https://new16.hdhub4u.cl/", "https://hdhub4u.gs/", "https://hdhub4u.mx/", "https://hdhub4u.re/")
        ),
        ServerItem(
            "4khdhub", "4KHDHub", "4K/HDR", "https://4khdhub.dad/", "#38BDF8",
            false, true, "Movies", "⚡ MF", requiresCf = true,
            mirrorUrls = listOf("https://4khdhub.fans/", "https://4khdhub.store/")
        ),
        ServerItem(
            "castle", "Castle", "HI/MULTI/HD", "https://h5-api.aoneroom.com/", "#A855F7",
            false, true, "Movies", "⚡ MF", requiresCf = false,
            mirrorUrls = listOf("https://castleapp.me/", "https://castlemovies.org/")
        ),
        ServerItem(
            "vegamovies", "VegaMovies", "FSL/PXL", "https://vegamovies11.in/", "#FACC15",
            false, true, "Movies", "⚡ MF", requiresCf = true,
            mirrorUrls = listOf("https://vegamoviessi.ink/", "https://vegamovies.rs/", "https://vegamovies.ms/", "https://vegamoviece.biz/")
        ),
        ServerItem(
            "bollyflix", "BollyFlix", "GDFlix/HI", "https://new1.bollyflix.tours/", "#F43F5E",
            false, true, "Movies", "⚡ MF", requiresCf = true,
            mirrorUrls = listOf("https://bollyflix.frl/", "https://bollyflix.yoga/", "https://bollyflix.cam/")
        ),
        ServerItem(
            "themoviesflix", "TheMoviesFlix", "4K/1080p", "https://themoviesflix.eat/", "#22D3EE",
            false, true, "Movies", "⚡ MF", requiresCf = true,
            mirrorUrls = listOf("https://themoviesflix.xin/", "https://themoviesflixhq.com/")
        ),
        ServerItem(
            "prmovies", "Prmovies", "HI/M3U8", "https://prmovies.coupons/", "#F59E0B",
            false, true, "Movies", "⚡ MF", requiresCf = true,
            mirrorUrls = listOf("https://prmovies.kids/", "https://prmovies.beer/", "https://prmovies.skin/")
        ),
        ServerItem(
            "moviesdrive", "MoviesDrive", "DRIVE/HI", "https://new5.moviesdrive.cyou/", "#34D399",
            false, true, "Movies", "⚡ MF", requiresCf = true,
            mirrorUrls = listOf("https://moviesdrive.club/", "https://moviesdrive.cv/", "https://moviesdrive.ma/")
        ),
        ServerItem(
            "movies4u", "Movies4u", "DUAL/HD", "https://movies4u.foo/", "#FB923C",
            false, true, "Movies", "⚡ MF", requiresCf = true,
            mirrorUrls = listOf("https://movies4u.bid/", "https://movies4u.rip/")
        ),
        ServerItem(
            "uhdmovies", "UHDMovies", "4K/REMUX", "https://uhdmovies.email/", "#818CF8",
            false, true, "Movies", "⚡ MF", requiresCf = true,
            mirrorUrls = listOf("https://uhdmovies.zip/", "https://uhdmovies.fyi/")
        ),
        ServerItem(
            "moviesmod", "MoviesMod", "1080p/HI", "https://moviesmod.free/", "#EC4899",
            false, true, "Movies", "⚡ MF", requiresCf = true,
            mirrorUrls = listOf("https://moviesmod.build/", "https://moviesmod.org/", "https://moviesmod.bot/")
        ),

        // Fast Direct / API Streaming Servers (No Cloudflare WebView needed)
        ServerItem(
            "play4u", "Play4u", "HI/M3U8", "https://play4u.org/", "#FB923C",
            false, true, "Movies", "⚡ MF", requiresCf = false,
            mirrorUrls = listOf("https://play4u.live/", "https://play4u.cc/")
        ),
        ServerItem(
            "sflix", "Sflix", "HLS/MP4", "https://sflix.film/", "#34D399",
            false, false, "Series", "⚡ MF", requiresCf = false,
            mirrorUrls = listOf("https://h5-api.aoneroom.com/")
        ),
        ServerItem(
            "moviebox", "MovieBox", "MULTI/HD", "https://moviebox01.com/", "#FB7185",
            false, true, "Series", "⚡ MF", requiresCf = false,
            mirrorUrls = listOf("https://h5-api.aoneroom.com/")
        ),
        ServerItem(
            "videasy", "Videasy", "HLS/MP4", "https://player.videasy.net/", "#38BDF8",
            false, true, "Movies", "⚡ MF", requiresCf = false,
            mirrorUrls = listOf("https://videasy.net/")
        ),
        ServerItem("vidzee", "VidZee", "MULTI/HLS", "https://player.vidzee.wtf/", "#C084FC", false, true, "Movies", "⚡ MF", requiresCf = false),
        ServerItem("hexa", "Hexa", "HLS/1080p", "https://hexa.su/", "#22D3EE", false, true, "Movies", "⚡ MF", requiresCf = false),
        ServerItem(
            "vidfast", "VidFast", "4K/HLS", "https://vidfast.vc/", "#38BDF8",
            false, false, "Movies", "⚡ MF", requiresCf = false,
            mirrorUrls = listOf("https://vidfast.pro/")
        ),
        ServerItem("cinejoy", "CineJoy", "HLS/HD", "https://cinejoy.to/", "#10B981", false, false, "Movies", "⚡ MF", requiresCf = false),

        // Asian Drama & Anime Servers
        ServerItem(
            "hindidrama", "HindiDrama", "K-DRA/HI", "https://hindidrama.net/", "#EC4899",
            false, true, "AsianDrama", "⚡ MF", requiresCf = false,
            mirrorUrls = listOf("https://hindidrama.org/")
        ),
        ServerItem(
            "dramaverse", "DramaVerse", "K-DRAMA", "https://mydverse.com/", "#A855F7",
            false, true, "AsianDrama", "⚡ MF", requiresCf = true,
            mirrorUrls = listOf("https://dramaverse.net/")
        ),
        ServerItem(
            "katdrama", "KatDrama", "ASIAN", "https://katdrama.org/", "#38BDF8",
            false, true, "AsianDrama", "⚡ MF", requiresCf = true,
            mirrorUrls = listOf("https://katdrama.net/")
        ),
        ServerItem(
            "kisskh", "KissKH", "K/C-DRAMA", "https://kisskh.nl/", "#F43F5E",
            false, false, "AsianDrama", "⚡ MF", requiresCf = false,
            mirrorUrls = listOf("https://kisskh.co/")
        ),
        ServerItem(
            "animeworld", "AnimeWorld", "ANIME/HI", "https://watchanimeworld.top/", "#818CF8",
            false, true, "AsianDrama", "⚡ MF", requiresCf = true,
            mirrorUrls = listOf("https://watchanimeworld.in/")
        ),
        ServerItem(
            "animesalt", "AnimeSalt", "ANIME/HI", "https://animesalt.cx/", "#22D3EE",
            false, true, "AsianDrama", "⚡ MF", requiresCf = false,
            mirrorUrls = listOf("https://animesalt.cc/")
        ),
        ServerItem(
            "toonstream", "ToonStream", "TOON/HI", "https://toonstream.one/", "#FACC15",
            false, true, "AsianDrama", "⚡ MF", requiresCf = true,
            mirrorUrls = listOf("https://toonstream.co/")
        )
    )

    private val AVATAR_PALETTE = listOf(
        "#38BDF8", "#A855F7", "#F43F5E", "#34D399",
        "#FB923C", "#818CF8", "#22D3EE", "#EC4899", "#FACC15"
    )

    fun isBlockedRepoUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return true
        val low = url.trim().lowercase(Locale.getDefault())
        return low.contains("github.com/") ||
            low.contains("raw.githubusercontent.com") ||
            low.contains("gist.githubusercontent.com") ||
            low.endsWith(".cs3") ||
            low.contains(".cs3?") ||
            low.endsWith("/repo.json") ||
            low.endsWith("/plugins.json")
    }

    val SERVERS: List<ServerItem>
        get() {
            appContext?.let { ctx ->
                if (!cs3Loaded) prefs(ctx)
            }
            return BASE_SERVERS + cachedCs3Servers.filter { !isBlockedRepoUrl(it.probeUrl) }
        }

    fun getNuvioManifestServers(ctx: Context?): List<ServerItem> {
        val c = ctx ?: appContext
        if (c != null && !cs3Loaded) prefs(c)
        val builtInManifests = BASE_SERVERS.filter { it.tag.equals("MANIFEST", true) }
        val customManifests = cachedCs3Servers.filter {
            !isBlockedRepoUrl(it.probeUrl) &&
                (it.tag.equals("NUVIO", true) || it.tag.equals("MANIFEST", true))
        }
        return builtInManifests + customManifests
    }

    fun getEffectiveDomain(ctx: Context?, srv: ServerItem): String {
        val c = ctx ?: appContext
        if (c != null && !cs3Loaded) prefs(c)
        val override = domainOverrideCache[srv.key.lowercase()]?.takeIf { it.startsWith("http") && !isBlockedRepoUrl(it) }
        return override ?: srv.probeUrl
    }

    fun getEffectiveDomainByKey(ctx: Context?, key: String, fallback: String): String {
        val c = ctx ?: appContext
        if (c != null && !cs3Loaded) prefs(c)
        val override = domainOverrideCache[key.lowercase()]?.takeIf { it.startsWith("http") && !isBlockedRepoUrl(it) }
        if (!override.isNullOrBlank()) return override.trimEnd('/')
        val srv = SERVERS.firstOrNull { it.key.equals(key, true) }
        return (srv?.probeUrl ?: fallback).trimEnd('/')
    }

    fun getAllCandidateDomains(ctx: Context?, key: String, extraMirrors: List<String> = emptyList()): List<String> {
        val c = ctx ?: appContext
        if (c != null && !cs3Loaded) prefs(c)
        val srv = SERVERS.firstOrNull { it.key.equals(key, true) }
        val out = linkedSetOf<String>()
        domainOverrideCache[key.lowercase()]?.takeIf { it.startsWith("http") && !isBlockedRepoUrl(it) }
            ?.let { out.add(it.trimEnd('/')) }
        srv?.probeUrl?.takeIf { it.startsWith("http") && !isBlockedRepoUrl(it) }
            ?.let { out.add(it.trimEnd('/')) }
        srv?.mirrorUrls.orEmpty().forEach { u ->
            if (u.startsWith("http") && !isBlockedRepoUrl(u)) out.add(u.trimEnd('/'))
        }
        extraMirrors.forEach { u ->
            if (u.startsWith("http") && !isBlockedRepoUrl(u)) out.add(u.trimEnd('/'))
        }
        return out.toList()
    }

    fun updateActiveDomain(ctx: Context?, key: String, newUrl: String) {
        val clean = newUrl.trim().trimEnd('/')
        if (!clean.startsWith("http") || isBlockedRepoUrl(clean)) return
        val k = key.lowercase()
        val finalUrl = if (clean.endsWith(".json", true)) clean else "$clean/"
        if (domainOverrideCache[k] == finalUrl) return
        domainOverrideCache[k] = finalUrl
        val c = ctx ?: appContext ?: return
        runCatching {
            val obj = JSONObject()
            domainOverrideCache.forEach { (dk, dv) -> obj.put(dk, dv) }
            prefs(c).edit().putString(KEY_DOMAIN_OVERRIDES, obj.toString()).apply()
        }
    }

    fun getCfProtectedServers(ctx: Context?): List<ServerItem> {
        val c = ctx ?: appContext
        return SERVERS.filter { srv ->
            val dom = getEffectiveDomain(c, srv)
            val isRealWeb = dom.startsWith("http") &&
                !isBlockedRepoUrl(dom) &&
                !dom.contains("manifest.json", true) &&
                !srv.tag.equals("MANIFEST", true) &&
                !srv.tag.equals("NUVIO", true)
            if (!isRealWeb) return@filter false
            val h = getServerHealth(srv.key)
            val runtimeCf = h?.status?.startsWith("CF", true) == true
            srv.requiresCf || runtimeCf
        }
    }

    fun copyToClipboard(ctx: Context?, label: String, text: String) {
        if (ctx == null || text.isBlank()) return
        runCatching {
            val cb = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cb?.setPrimaryClip(ClipData.newPlainText(label, text))
            safeToast(ctx, "Copied: $label")
        }
    }

    private fun nowTs(): String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())

    private fun appendDiagLog(category: String, source: String, message: String, latencyMs: Long = -1L) {
        val entry = DiagLogEntry(nowTs(), category.uppercase(), source, message.trim(), latencyMs)
        diagLogs.add(entry)
        while (diagLogs.size > 250) diagLogs.removeAt(0)
        Log.d(LOG_TAG, entry.formatLine())
    }

    fun logSearch(source: String, query: String, resultCount: Int, latencyMs: Long = -1L, detail: String = "") {
        val extra = if (detail.isNotBlank()) " | $detail" else ""
        appendDiagLog("SEARCH", source, "title=\"$query\" -> hits=$resultCount$extra", latencyMs)
    }

    fun logLoadLink(source: String, title: String, linksFound: Int, latencyMs: Long = -1L, detail: String = "") {
        val extra = if (detail.isNotBlank()) " | $detail" else ""
        appendDiagLog("LOADLINK", source, "title=\"$title\" -> links=$linksFound$extra", latencyMs)
    }

    fun logParsing(source: String, url: String, stage: String, error: Throwable? = null, detail: String = "") {
        val err = error?.let { " -> ${it.javaClass.simpleName}: ${it.message.orEmpty()}" }.orEmpty()
        val extra = if (detail.isNotBlank()) " | $detail" else ""
        appendDiagLog("PARSING", source, "[$stage] $url$extra$err")
    }

    fun logTimeout(source: String, url: String, timeoutSec: Long, stage: String = "HTTP") {
        appendDiagLog("TIMEOUT", source, "[$stage] timeout(${timeoutSec}s) | $url", timeoutSec * 1000L)
        reportServerStatus(source, "TIMEOUT", false, 0, timeoutSec * 1000L, "Timeout ${timeoutSec}s • $url")
    }

    fun reportServerStatus(
        key: String,
        status: String,
        isHealthy: Boolean,
        httpCode: Int = 0,
        latencyMs: Long = -1L,
        detail: String = ""
    ) {
        serverHealthMap[key.lowercase()] = ServerHealthInfo(
            key = key.lowercase(),
            status = status,
            isHealthy = isHealthy,
            httpCode = httpCode,
            latencyMs = latencyMs,
            detail = detail,
            updatedAt = nowTs()
        )
        val ctx = appContext
        if (!isHealthy && ctx != null && isAutoOffDeadServers(ctx)) {
            setServerEnabled(ctx, key, false)
        }
    }

    fun getServerHealth(key: String): ServerHealthInfo? = serverHealthMap[key.lowercase()]

    fun isServerDead(info: ServerHealthInfo?): Boolean {
        if (info == null) return false
        if (info.isHealthy) return false
        val st = info.status.uppercase(Locale.getDefault())
        return st == "DOWN" ||
            st == "TIMEOUT" ||
            st == "ERROR" ||
            st.startsWith("HTTP ") ||
            st.startsWith("CF ")
    }

    fun disableDeadServers(ctx: Context): Int {
        var disabledCount = 0
        val ed = prefs(ctx).edit()
        SERVERS.forEach { srv ->
            val info = getServerHealth(srv.key)
            val currentlyOn = prefs(ctx).getBoolean("$KEY_SRV_PREFIX${srv.key.lowercase()}", true)
            if (isServerDead(info) && currentlyOn) {
                ed.putBoolean("$KEY_SRV_PREFIX${srv.key.lowercase()}", false)
                disabledCount++
            }
        }
        ed.apply()
        if (disabledCount > 0) {
            appendDiagLog("INFO", "AutoOff", "Turned OFF $disabledCount non-working servers")
        }
        return disabledCount
    }

    fun logSiteError(source: String, url: String, error: Throwable?, extra: String = "") {
        val errClass = error?.javaClass?.simpleName.orEmpty()
        val errText = error?.message.orEmpty()
        val combined = "$source $extra $errClass $errText $url".lowercase()
        val category = when {
            combined.contains("timeout") || combined.contains("interruptedio") || combined.contains("sockettimeout") -> "TIMEOUT"
            combined.contains("json") || combined.contains("parse") || combined.contains("jsoup") || combined.contains("jackson") -> "PARSING"
            combined.contains("?s=") || combined.contains("search") -> "SEARCH"
            combined.contains("loadlinks") || combined.contains("extract") || combined.contains("play") -> "LOADLINK"
            else -> "ERROR"
        }
        val errMsg = error?.let { "$errClass: $errText" }.orEmpty()
        val msg = "${if (extra.isNotBlank()) "$extra | " else ""}$url${if (errMsg.isNotBlank()) " -> $errMsg" else ""}"
        Log.e(LOG_TAG, "[$category] [$source] $msg", error)
        appendDiagLog(category, source, msg)
        val statusLabel = if (category == "TIMEOUT") "TIMEOUT" else "ERROR"
        reportServerStatus(source, statusLabel, false, 0, -1L, extra.ifBlank { errMsg })
    }

    fun getDiagnosticLogs(categoryFilter: String = "ALL"): List<String> {
        val list = if (categoryFilter.equals("ALL", true)) {
            diagLogs.toList()
        } else {
            diagLogs.filter { it.category.equals(categoryFilter, true) }
        }
        return list.map { it.formatLine() }
    }

    fun clearDiagnosticLogs() = diagLogs.clear()

    private fun probeSingleUrl(targetUrl: String, tMs: Int): Triple<Int, Long, String?> {
        val start = System.currentTimeMillis()
        return try {
            val conn = (URL(targetUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = tMs
                readTimeout = tMs
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", CF_BYPASS_UA)
                getCookieForDomain(appContext, targetUrl)?.let { setRequestProperty("Cookie", it) }
            }
            val code = conn.responseCode
            val ms = System.currentTimeMillis() - start
            val finalUrl = conn.url?.toString()
            runCatching { conn.inputStream?.close() }
            runCatching { conn.errorStream?.close() }
            conn.disconnect()
            Triple(code, ms, finalUrl)
        } catch (e: Exception) {
            val ms = System.currentTimeMillis() - start
            val isTimeout = e.message?.contains("timeout", true) == true ||
                e.javaClass.simpleName.contains("Timeout", true) ||
                e.javaClass.simpleName.contains("InterruptedIO", true)
            Triple(if (isTimeout) -2 else -1, ms, e.message ?: "Network error")
        }
    }

    // Tests primary domain AND automatically falls back to moved/clone mirror domains!
    private suspend fun probeServerLive(srv: ServerItem): ServerHealthInfo = withContext(Dispatchers.IO) {
        val tMs = (appContext?.let { getTimeoutSeconds(it) } ?: 25).coerceIn(8, 15) * 1000
        val candidates = getAllCandidateDomains(appContext, srv.key).ifEmpty { listOf(srv.probeUrl) }

        var lastInfo: ServerHealthInfo? = null
        for ((idx, cand) in candidates.withIndex()) {
            val testUrl = if (cand.endsWith(".json", true)) cand else "$cand/"
            val (code, ms, detailStr) = probeSingleUrl(testUrl, tMs)
            val ok = code in 200..399 || code == 405
            val status = when {
                ok -> if (idx > 0) "MOVED LIVE" else "LIVE"
                code == 403 || code == 503 -> "CF $code"
                code == -2 -> "TIMEOUT"
                code < 0 -> "DOWN"
                else -> "HTTP $code"
            }
            val info = ServerHealthInfo(
                key = srv.key,
                status = status,
                isHealthy = ok,
                httpCode = code.coerceAtLeast(0),
                latencyMs = ms,
                detail = if (ok) testUrl else "${detailStr ?: status} • $testUrl",
                updatedAt = nowTs()
            )
            lastInfo = info
            if (ok) {
                if (idx > 0) {
                    updateActiveDomain(appContext, srv.key, testUrl)
                    appendDiagLog("INFO", srv.key, "Switched to live moved domain: $testUrl", ms)
                }
                serverHealthMap[srv.key.lowercase()] = info
                return@withContext info
            }
            if (code == 403 || code == 503) {
                // CF challenge means domain is alive but needs CF cookie; keep checking mirrors in case one isn't CF-blocked
                lastInfo = info
            }
        }

        val finalInfo = lastInfo ?: ServerHealthInfo(srv.key, "DOWN", false, 0, -1L, srv.probeUrl, nowTs())
        serverHealthMap[srv.key.lowercase()] = finalInfo
        appendDiagLog(
            if (finalInfo.status == "TIMEOUT") "TIMEOUT" else "ERROR",
            srv.key,
            "Probe ${finalInfo.status} | ${finalInfo.detail}",
            finalInfo.latencyMs
        )
        appContext?.let { if (isAutoOffDeadServers(it)) setServerEnabled(it, srv.key, false) }
        finalInfo
    }

    private suspend fun loadBitmapFromUrl(urlStr: String): Bitmap? = withContext(Dispatchers.IO) {
        if (urlStr.isBlank()) return@withContext null
        bitmapCache[urlStr]?.let { return@withContext it }
        runCatching {
            val conn = (URL(toRawGithubUrl(urlStr)).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", CF_BYPASS_UA)
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.use { inp ->
                    val bmp = BitmapFactory.decodeStream(inp)
                    if (bmp != null) bitmapCache[urlStr] = bmp
                    bmp
                }
            } else null
        }.getOrNull()
    }

    // Generates a bespoke cinematic neon poster graphic for the Settings UI (works instantly offline)
    private fun createUniquePosterBitmap(
        widthPx: Int,
        heightPx: Int,
        theme: ThemePalette,
        monogram: String = "MF"
    ): Bitmap {
        val w = widthPx.coerceIn(220, 1080)
        val h = heightPx.coerceIn(140, 640)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Deep cinematic diagonal backdrop
        paint.shader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            intArrayOf(safeColor(theme.gradStart), safeColor(theme.gradMid), safeColor("#0A0D16")),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)

        // Glowing neon ambient orb on right
        paint.shader = RadialGradient(
            w * 0.84f, h * 0.30f, h * 0.88f,
            intArrayOf(alphaColor(theme.primaryHex, 155), alphaColor(theme.primaryHex, 40), Color.TRANSPARENT),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(w * 0.84f, h * 0.30f, h * 0.88f, paint)

        // Subtle cyan secondary glow bottom-left
        paint.shader = RadialGradient(
            w * 0.14f, h * 0.90f, h * 0.65f,
            intArrayOf(alphaColor("#38BDF8", 75), Color.TRANSPARENT),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(w * 0.14f, h * 0.90f, h * 0.65f, paint)
        paint.shader = null

        // Cinema filmstrip accent perforations on far right edge
        paint.color = alphaColor("#FFFFFF", 24)
        val notchW = w * 0.022f
        val notchH = h * 0.095f
        val gap = h * 0.065f
        var ny = gap
        while (ny + notchH < h) {
            canvas.drawRoundRect(RectF(w - notchW * 1.9f, ny, w - notchW * 0.7f, ny + notchH), 4f, 4f, paint)
            ny += notchH + gap
        }

        // Subtle geometric accent lines
        paint.color = alphaColor(theme.primaryHex, 70)
        paint.strokeWidth = 2f
        paint.style = Paint.Style.STROKE
        canvas.drawCircle(w * 0.84f, h * 0.48f, h * 0.36f, paint)
        paint.color = alphaColor("#FFFFFF", 22)
        canvas.drawCircle(w * 0.84f, h * 0.48f, h * 0.25f, paint)

        // Glowing emblem monogram on right
        paint.style = Paint.Style.FILL
        paint.color = alphaColor("#FFFFFF", 30)
        paint.textSize = h * 0.24f
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        paint.textAlign = Paint.Align.CENTER
        val textY = h * 0.48f - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText(monogram, w * 0.84f, textY, paint)

        return bmp
    }

    private fun resolveActivityContext(rawCtx: Context): Context {
        if (rawCtx is Activity) return rawCtx
        var base = (rawCtx as? ContextWrapper)?.baseContext
        while (base != null) {
            if (base is Activity) return base
            base = (base as? ContextWrapper)?.baseContext
        }
        val fgActivity = runCatching {
            val atClass = Class.forName("android.app.ActivityThread")
            val thread = atClass.getMethod("currentActivityThread").invoke(null)
            val field = atClass.getDeclaredField("mActivities").apply { isAccessible = true }
            val activities = field.get(thread) as? Map<*, *>
            activities?.values?.firstNotNullOfOrNull { record ->
                val rClass = record?.javaClass
                val paused = rClass?.getDeclaredField("paused")?.apply { isAccessible = true }
                    ?.getBoolean(record) ?: true
                if (!paused) {
                    rClass?.getDeclaredField("activity")?.apply { isAccessible = true }
                        ?.get(record) as? Activity
                } else null
            }
        }.getOrNull()
        return fgActivity ?: rawCtx
    }

    private fun isContextAlive(ctx: Context?): Boolean {
        if (ctx == null) return false
        if (ctx is Activity && (ctx.isFinishing || ctx.isDestroyed)) return false
        return true
    }

    private fun safeColor(hex: String, fallback: String = "#94A3B8"): Int =
        runCatching { Color.parseColor(hex) }.getOrElse { Color.parseColor(fallback) }

    private fun alphaColor(hex: String, alpha: Int): Int {
        val base = safeColor(hex)
        return Color.argb(alpha.coerceIn(0, 255), Color.red(base), Color.green(base), Color.blue(base))
    }

    private fun lightenColor(hex: String, factor: Float = 0.22f): Int {
        val c = safeColor(hex)
        val r = (Color.red(c) + (255 - Color.red(c)) * factor).toInt().coerceIn(0, 255)
        val g = (Color.green(c) + (255 - Color.green(c)) * factor).toInt().coerceIn(0, 255)
        val b = (Color.blue(c) + (255 - Color.blue(c)) * factor).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private fun darkenColor(hex: String, factor: Float = 0.22f): Int {
        val c = safeColor(hex)
        val r = (Color.red(c) * (1f - factor)).toInt().coerceIn(0, 255)
        val g = (Color.green(c) * (1f - factor)).toInt().coerceIn(0, 255)
        val b = (Color.blue(c) * (1f - factor)).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private fun safeToast(ctx: Context?, msg: String) {
        if (!isContextAlive(ctx)) return
        runCatching { Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show() }
    }

    private fun dp(ctx: Context, px: Int): Int =
        (px * ctx.resources.displayMetrics.density).toInt()

    private fun dpf(ctx: Context, px: Float): Float =
        px * ctx.resources.displayMetrics.density

    private fun cardBg(
        bgHex: String = "#111624",
        strokeHex: String = "#232D45",
        radius: Float = 20f,
        strokeWidth: Int = 2
    ): GradientDrawable = GradientDrawable().apply {
        setColor(safeColor(bgHex, "#111624"))
        cornerRadius = radius
        setStroke(strokeWidth, safeColor(strokeHex, "#232D45"))
    }

    private fun glassCardBg(
        topHex: String = "#151C2E",
        bottomHex: String = "#0E1320",
        strokeColor: Int = safeColor("#26334D"),
        radius: Float = 20f,
        strokeWidth: Int = 2
    ): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(safeColor(topHex), safeColor(bottomHex))
    ).apply {
        cornerRadius = radius
        setStroke(strokeWidth, strokeColor)
    }

    private fun tintBadgeBg(accentHex: String, radius: Float = 10f, bgAlpha: Int = 36, strokeAlpha: Int = 95): GradientDrawable =
        GradientDrawable().apply {
            setColor(alphaColor(accentHex, bgAlpha))
            cornerRadius = radius
            setStroke(2, alphaColor(accentHex, strokeAlpha))
        }

    private fun neonGradBtn(primaryHex: String, radius: Float = 16f): GradientDrawable =
        GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(lightenColor(primaryHex, 0.14f), safeColor(primaryHex), darkenColor(primaryHex, 0.14f))
        ).apply {
            cornerRadius = radius
            setStroke(2, alphaColor("#FFFFFF", 42))
        }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachPressAnim(view: View) {
        view.setOnTouchListener { v, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(85).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
            }
            false
        }
    }

    private fun prefs(ctx: Context): SharedPreferences {
        if (appContext == null) appContext = ctx.applicationContext
        return cachedPrefs ?: ctx.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .also { p ->
                cachedPrefs = p
                if (!cs3Loaded) {
                    cs3Loaded = true
                    // Auto-purge old GitHub / .cs3 entries so only real working servers & manifests remain!
                    if (!p.getBoolean(KEY_PURGED_GH_V2, false)) {
                        purgeGithubPollutedEntries(p)
                        p.edit().putBoolean(KEY_PURGED_GH_V2, true).apply()
                    }
                    if (!p.getBoolean(KEY_PURGED_DEAD_V3, false)) {
                        p.edit().remove(KEY_DOMAIN_OVERRIDES).putBoolean(KEY_PURGED_DEAD_V3, true).apply()
                    }
                    loadDomainOverridesInternal(p)
                    cachedCs3Servers.clear()
                    cachedCs3Servers.addAll(loadCs3ServersInternal(p))
                }
            }
    }

    private fun purgeGithubPollutedEntries(p: SharedPreferences) {
        runCatching {
            val cleanServers = loadCs3ServersInternal(p).filter { !isBlockedRepoUrl(it.probeUrl) }
            val sArr = JSONArray()
            cleanServers.forEach { srv ->
                sArr.put(
                    JSONObject()
                        .put("key", srv.key)
                        .put("name", srv.name)
                        .put("tag", srv.tag)
                        .put("probeUrl", srv.probeUrl)
                        .put("accentHex", srv.accentHex)
                        .put("runtimeBadge", "⚡ MF")
                        .put("thumbnailUrl", srv.thumbnailUrl)
                )
            }
            val rawRepos = p.getString(KEY_CS3_REPOS, "[]") ?: "[]"
            val cleanRepos = JSONArray()
            val oldRepos = JSONArray(rawRepos)
            for (i in 0 until oldRepos.length()) {
                val obj = oldRepos.optJSONObject(i) ?: continue
                val rUrl = obj.optString("repoUrl").trim()
                if (rUrl.isNotBlank() && !isBlockedRepoUrl(rUrl)) {
                    cleanRepos.put(obj)
                }
            }
            p.edit()
                .putString(KEY_CS3_SERVERS, sArr.toString())
                .putString(KEY_CS3_REPOS, cleanRepos.toString())
                .apply()
        }
    }

    private fun loadDomainOverridesInternal(p: SharedPreferences) {
        domainOverrideCache.clear()
        val raw = p.getString(KEY_DOMAIN_OVERRIDES, "{}") ?: "{}"
        runCatching {
            val obj = JSONObject(raw)
            obj.keys().forEach { k ->
                val v = obj.optString(k).trim()
                if (v.startsWith("http") && !isBlockedRepoUrl(v)) {
                    domainOverrideCache[k.lowercase()] = v
                }
            }
        }
    }

    fun getSelectedTheme(ctx: Context): ThemePalette {
        val id = prefs(ctx).getString(KEY_THEME, "purple") ?: "purple"
        return UI_THEMES.firstOrNull { it.id == id } ?: UI_THEMES.first()
    }
    fun setSelectedTheme(ctx: Context, id: String) = prefs(ctx).edit().putString(KEY_THEME, id).apply()

    fun getLinkAppearanceStyle(ctx: Context): String =
        prefs(ctx).getString(KEY_LINK_STYLE, LINK_STYLE_OPTIONS.first()) ?: LINK_STYLE_OPTIONS.first()
    fun setLinkAppearanceStyle(ctx: Context, style: String) =
        prefs(ctx).edit().putString(KEY_LINK_STYLE, style).apply()

    fun getPosterProvider(ctx: Context): String =
        prefs(ctx).getString(KEY_POSTER_PROVIDER, POSTER_PROVIDERS.first()) ?: POSTER_PROVIDERS.first()
    fun setPosterProvider(ctx: Context, prov: String) =
        prefs(ctx).edit().putString(KEY_POSTER_PROVIDER, prov).apply()

    fun getPosterQuality(ctx: Context): String =
        prefs(ctx).getString(KEY_POSTER_QUALITY, POSTER_QUALITIES[2]) ?: POSTER_QUALITIES[2]
    fun setPosterQuality(ctx: Context, qual: String) =
        prefs(ctx).edit().putString(KEY_POSTER_QUALITY, qual).apply()

    fun getUiPosterBadge(ctx: Context): String =
        prefs(ctx).getString(KEY_UI_POSTER_BADGE, DEFAULT_POSTER_BADGE).orEmpty().ifBlank { DEFAULT_POSTER_BADGE }
    fun setUiPosterBadge(ctx: Context, value: String) =
        prefs(ctx).edit().putString(KEY_UI_POSTER_BADGE, value.trim()).apply()

    fun getUiPosterTitle(ctx: Context): String =
        prefs(ctx).getString(KEY_UI_POSTER_TITLE, DEFAULT_POSTER_TITLE).orEmpty().ifBlank { DEFAULT_POSTER_TITLE }
    fun setUiPosterTitle(ctx: Context, value: String) =
        prefs(ctx).edit().putString(KEY_UI_POSTER_TITLE, value.trim()).apply()

    fun getUiPosterSubtitle(ctx: Context): String =
        prefs(ctx).getString(KEY_UI_POSTER_SUBTITLE, DEFAULT_POSTER_SUBTITLE).orEmpty().ifBlank { DEFAULT_POSTER_SUBTITLE }
    fun setUiPosterSubtitle(ctx: Context, value: String) =
        prefs(ctx).edit().putString(KEY_UI_POSTER_SUBTITLE, value.trim()).apply()

    fun isSkipSdhSubs(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_SKIP_SDH, false)
    fun setSkipSdhSubs(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_SKIP_SDH, enabled).apply()

    fun isSubSessionCache(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_SUB_CACHE, true)
    fun setSubSessionCache(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_SUB_CACHE, enabled).apply()

    fun isUseWebViewCf(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_USE_WEBVIEW_CF, true)
    fun setUseWebViewCf(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_USE_WEBVIEW_CF, enabled).apply()

    fun isAutoOffDeadServers(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_AUTO_OFF_DEAD, false)
    fun setAutoOffDeadServers(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_AUTO_OFF_DEAD, enabled).apply()

    fun getCustomBannerThumbnailUrl(ctx: Context): String = prefs(ctx).getString(KEY_BANNER_THUMB_URL, "") ?: ""
    fun setCustomBannerThumbnailUrl(ctx: Context, url: String) = prefs(ctx).edit().putString(KEY_BANNER_THUMB_URL, url.trim()).apply()

    private fun extractHostKey(domainOrUrl: String): String = runCatching {
        val raw = if (domainOrUrl.startsWith("http")) domainOrUrl else "https://$domainOrUrl"
        URL(raw).host.lowercase().removePrefix("www.")
    }.getOrDefault(domainOrUrl.lowercase())

    fun saveCookieForDomain(ctx: Context, domainOrUrl: String, cookie: String) {
        if (isBlockedRepoUrl(domainOrUrl)) return
        val host = extractHostKey(domainOrUrl)
        val map = getSavedCookiesMap(ctx).toMutableMap()
        if (cookie.isBlank()) map.remove(host) else map[host] = cookie
        prefs(ctx).edit().putString(KEY_CF_COOKIES, JSONObject(map as Map<*, *>).toString()).apply()
    }

    fun getSavedCookiesMap(ctx: Context?): Map<String, String> {
        val c = ctx ?: appContext ?: return emptyMap()
        val raw = prefs(c).getString(KEY_CF_COOKIES, "{}") ?: "{}"
        val out = linkedMapOf<String, String>()
        runCatching {
            val obj = JSONObject(raw)
            obj.keys().forEach { k ->
                val v = obj.optString(k)
                if (v.isNotBlank() && !k.contains("github", true)) out[k] = v
            }
        }
        return out
    }

    fun isDomainCfVerified(ctx: Context?, urlOrDomain: String): Boolean {
        if (isBlockedRepoUrl(urlOrDomain)) return false
        val map = getSavedCookiesMap(ctx)
        if (map.isEmpty()) return false
        val host = extractHostKey(urlOrDomain)
        return map.containsKey(host) || map.keys.any { host.endsWith(it) || it.endsWith(host) }
    }

    fun syncCookiesFromWebView(ctx: Context): Int {
        var count = 0
        runCatching {
            val cm = CookieManager.getInstance()
            cm.flush()
            getCfProtectedServers(ctx).forEach { srv ->
                val dom = getEffectiveDomain(ctx, srv)
                val cookie = cm.getCookie(dom)
                if (!cookie.isNullOrBlank()) {
                    saveCookieForDomain(ctx, dom, cookie)
                    count++
                }
            }
        }
        return count
    }

    fun clearAllCfCookies(ctx: Context) {
        prefs(ctx).edit().remove(KEY_CF_COOKIES).apply()
        runCatching {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
        }
    }

    fun getCookieForDomain(ctx: Context?, urlOrDomain: String): String? {
        if (isBlockedRepoUrl(urlOrDomain)) return null
        val map = getSavedCookiesMap(ctx)
        if (map.isEmpty()) return null
        val host = extractHostKey(urlOrDomain)
        val raw = map[host] ?: map.entries.firstOrNull { host.endsWith(it.key) || it.key.endsWith(host) }?.value
        return raw?.takeIf { it.isNotBlank() && it != CF_VERIFIED_MARKER }
    }

    fun openCfBypassWindow(
        rawCtx: Context,
        targetName: String,
        targetUrl: String,
        onCompleted: (() -> Unit)? = null
    ) {
        if (isBlockedRepoUrl(targetUrl)) {
            safeToast(rawCtx, "Cannot run Cloudflare check on a GitHub repo link")
            return
        }
        val single = ServerItem(
            key = targetName.lowercase(),
            name = targetName,
            tag = "CF",
            probeUrl = targetUrl,
            accentHex = "#38BDF8",
            requiresCf = true
        )
        openCfBypassQueue(rawCtx, listOf(single), onCompleted)
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun openCfBypassQueue(
        rawCtx: Context,
        rawTargets: List<ServerItem>,
        onCompleted: (() -> Unit)? = null
    ) {
        val ctx = resolveActivityContext(rawCtx)
        if (!isContextAlive(ctx)) return
        bindContext(ctx)

        val targets = rawTargets
            .map { srv -> srv.copy(probeUrl = getEffectiveDomain(ctx, srv)) }
            .filter { it.probeUrl.startsWith("http") && !isBlockedRepoUrl(it.probeUrl) }
        if (targets.isEmpty()) {
            safeToast(ctx, "No Cloudflare-protected website domains to verify")
            return
        }

        val handler = Handler(Looper.getMainLooper())
        val closed = AtomicBoolean(false)
        val stepToken = AtomicInteger(0)
        var dialogRef: Dialog? = null
        var webViewRef: WebView? = null
        var idx = 0
        var savedCount = 0
        var challengeDetected = false

        val titleTv = TextView(ctx).apply {
            textSize = 14f
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
        }
        val statusTv = TextView(ctx).apply {
            textSize = 10.5f
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(safeColor("#93C5FD"))
            setPadding(0, dp(ctx, 2), 0, dp(ctx, 6))
        }
        val progressBar = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 10
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 4)).apply {
                bottomMargin = dp(ctx, 8)
            }
        }

        fun currentTarget(): ServerItem = targets[idx.coerceIn(0, targets.lastIndex)]

        fun saveDomainState(url: String, requireClearance: Boolean): Boolean {
            return runCatching {
                val cm = CookieManager.getInstance()
                cm.flush()
                val srv = currentTarget()
                val cookie = cm.getCookie(url).orEmpty().ifBlank { cm.getCookie(srv.probeUrl).orEmpty() }
                val hasClearance = cookie.contains("cf_clearance", true) || cookie.contains("__cf_bm", true)
                when {
                    hasClearance -> {
                        saveCookieForDomain(ctx, srv.probeUrl, cookie)
                        if (url.startsWith("http") && !isBlockedRepoUrl(url) && extractHostKey(url) != extractHostKey(srv.probeUrl)) {
                            saveCookieForDomain(ctx, url, cookie)
                            // If site redirected to a moved domain, remember it!
                            val redirectOrigin = runCatching { URL(url).let { "${it.protocol}://${it.host}/" } }.getOrNull()
                            if (!redirectOrigin.isNullOrBlank()) updateActiveDomain(ctx, srv.key, redirectOrigin)
                        }
                        appendDiagLog("INFO", srv.key, "CF clearance saved (${cookie.length} chars)")
                        true
                    }
                    !requireClearance -> {
                        val toStore = cookie.ifBlank { CF_VERIFIED_MARKER }
                        saveCookieForDomain(ctx, srv.probeUrl, toStore)
                        appendDiagLog("INFO", srv.key, if (cookie.isNotBlank()) "Cookie saved (${cookie.length} chars)" else "Verified (no CF challenge)")
                        true
                    }
                    else -> false
                }
            }.getOrDefault(false)
        }

        fun closeAll() {
            if (!closed.compareAndSet(false, true)) return
            stepToken.incrementAndGet()
            handler.removeCallbacksAndMessages(null)
            runCatching { webViewRef?.stopLoading(); webViewRef?.destroy() }
            webViewRef = null
            runCatching { dialogRef?.dismiss() }
            dialogRef = null
            syncCookiesFromWebView(ctx)
            if (savedCount > 0) safeToast(ctx, "Verified & Saved ($savedCount/${targets.size})")
            onCompleted?.invoke()
        }

        fun loadCurrentTarget() {
            if (closed.get()) return
            if (idx >= targets.size) {
                closeAll()
                return
            }
            val token = stepToken.incrementAndGet()
            challengeDetected = false
            val srv = currentTarget()
            titleTv.text = "🛡️ CF Solver (${idx + 1}/${targets.size}) • ${srv.name}"
            statusTv.text = "Loading ${srv.probeUrl}..."
            statusTv.setTextColor(safeColor("#93C5FD"))
            progressBar.visibility = View.VISIBLE
            progressBar.progress = 15
            webViewRef?.stopLoading()
            webViewRef?.loadUrl(srv.probeUrl)

            handler.postDelayed({
                if (!closed.get() && stepToken.get() == token) {
                    statusTv.text = "Slow load • Solve challenge or tap Skip / Save"
                    statusTv.setTextColor(safeColor("#FDE68A"))
                }
            }, 10_000L)
        }

        fun advanceNext(expectedToken: Int, markSaved: Boolean) {
            if (closed.get()) return
            if (!stepToken.compareAndSet(expectedToken, expectedToken + 1)) return
            if (markSaved) savedCount++
            idx++
            if (idx >= targets.size) {
                closeAll()
            } else {
                loadCurrentTarget()
            }
        }

        fun inspectPageState(view: WebView?, url: String?, expectedToken: Int) {
            if (closed.get() || stepToken.get() != expectedToken || view == null) return
            val srv = currentTarget()
            if (saveDomainState(url ?: srv.probeUrl, requireClearance = true)) {
                statusTv.text = "✓ CF Cleared for ${srv.name}!"
                statusTv.setTextColor(safeColor("#6EE7B7"))
                handler.postDelayed({ advanceNext(expectedToken, true) }, 400L)
                return
            }

            view.evaluateJavascript(
                """
                (function(){
                    var t = (document.title || '').toLowerCase();
                    var b = (document.body ? document.body.innerText : '').toLowerCase().slice(0, 800);
                    var hasTurnstile = !!document.querySelector('iframe[src*="challenges.cloudflare.com"], #challenge-stage, #cf-challenge-running, .cf-turnstile, #turnstile-wrapper');
                    var isCfText = t.indexOf('just a moment') !== -1 || t.indexOf('attention required') !== -1 ||
                        t.indexOf('security check') !== -1 || b.indexOf('verify you are human') !== -1 ||
                        b.indexOf('checking your browser') !== -1 || (b.indexOf('cloudflare') !== -1 && b.indexOf('ray id') !== -1);
                    if (hasTurnstile || isCfText) return 'CF';
                    if (b.trim().length > 25 || document.images.length > 0) return 'OK';
                    return 'WAIT';
                })();
                """.trimIndent()
            ) { rawRes ->
                if (closed.get() || stepToken.get() != expectedToken) return@evaluateJavascript
                val state = rawRes?.replace("\"", "")?.trim().orEmpty()
                when (state) {
                    "CF" -> {
                        challengeDetected = true
                        statusTv.text = "🛡️ CF Challenge active — tap Verify box or ⚡ CF Click"
                        statusTv.setTextColor(safeColor("#FBBF24"))
                    }
                    "OK" -> {
                        challengeDetected = false
                        saveDomainState(url ?: srv.probeUrl, requireClearance = false)
                        statusTv.text = "✓ ${srv.name} ready! Moving next..."
                        statusTv.setTextColor(safeColor("#6EE7B7"))
                        handler.postDelayed({ advanceNext(expectedToken, true) }, 450L)
                    }
                    else -> {
                        statusTv.text = "Waiting for ${srv.name}..."
                    }
                }
            }
        }

        fun clickCfChallengeOnly() {
            val wv = webViewRef ?: return
            val token = stepToken.get()
            runCatching {
                wv.evaluateJavascript(
                    """
                    (function(){
                        var cf = document.querySelector('#challenge-stage input[type=checkbox], .cf-turnstile input, .cb-i, #turnstile-wrapper input');
                        if (cf) { cf.click(); return 'CLICKED'; }
                        var ifr = document.querySelector('iframe[src*="challenges.cloudflare.com"]');
                        if (ifr) {
                            var r = ifr.getBoundingClientRect();
                            return 'IFRAME:' + Math.round(r.left + 32) + ':' + Math.round(r.top + r.height / 2);
                        }
                        return 'NONE';
                    })();
                    """.trimIndent()
                ) { res ->
                    if (closed.get() || stepToken.get() != token) return@evaluateJavascript
                    val clean = res?.replace("\"", "")?.trim().orEmpty()
                    if (clean.startsWith("IFRAME:")) {
                        val parts = clean.split(":")
                        val density = ctx.resources.displayMetrics.density
                        val x = (parts.getOrNull(1)?.toFloatOrNull() ?: 80f) * density
                        val y = (parts.getOrNull(2)?.toFloatOrNull() ?: 160f) * density
                        val now = SystemClock.uptimeMillis()
                        val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
                        val up = MotionEvent.obtain(now, now + 80L, MotionEvent.ACTION_UP, x, y, 0)
                        wv.dispatchTouchEvent(down)
                        wv.dispatchTouchEvent(up)
                        down.recycle()
                        up.recycle()
                        statusTv.text = "Tapped CF Turnstile • Waiting for clearance..."
                    } else if (clean == "CLICKED") {
                        statusTv.text = "Clicked CF checkbox • Waiting..."
                    } else if (!challengeDetected) {
                        val srv = currentTarget()
                        saveDomainState(wv.url ?: srv.probeUrl, requireClearance = false)
                        statusTv.text = "✓ No CF challenge on ${srv.name} — Saved!"
                        handler.postDelayed({ advanceNext(token, true) }, 350L)
                    } else {
                        statusTv.text = "Tap the Cloudflare box manually, then wait"
                    }
                }
            }
        }

        val pollRunnable = object : Runnable {
            override fun run() {
                if (closed.get()) return
                val token = stepToken.get()
                val srv = currentTarget()
                if (saveDomainState(webViewRef?.url ?: srv.probeUrl, requireClearance = true)) {
                    statusTv.text = "✓ CF Cleared for ${srv.name}!"
                    statusTv.setTextColor(safeColor("#6EE7B7"))
                    handler.postDelayed({ advanceNext(token, true) }, 350L)
                }
                handler.postDelayed(this, 1600L)
            }
        }

        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = glassCardBg("#0B1120", "#070B14", alphaColor("#38BDF8", 110), dpf(ctx, 20f), 2)
            setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12))
        }
        container.addView(titleTv)
        container.addView(statusTv)
        container.addView(progressBar)

        val wvHeight = (ctx.resources.displayMetrics.heightPixels * 0.56f).toInt().coerceAtLeast(dp(ctx, 300))
        val wv = WebView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, wvHeight).apply {
                bottomMargin = dp(ctx, 10)
            }
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                userAgentString = CF_BYPASS_UA
                mediaPlaybackRequiresUserGesture = false
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    progressBar.progress = newProgress
                    if (newProgress >= 100) progressBar.visibility = View.INVISIBLE
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = false
                override fun onPageFinished(view: WebView?, url: String?) {
                    val token = stepToken.get()
                    handler.postDelayed({ inspectPageState(view, url, token) }, 700L)
                }
            }
        }
        webViewRef = wv
        container.addView(wv)

        val btnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        btnRow.addView(Button(ctx).apply {
            text = "⚡ CF Click"
            textSize = 10f; isAllCaps = false; isSingleLine = true; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.WHITE)
            background = neonGradBtn("#059669", dpf(ctx, 10f))
            layoutParams = LinearLayout.LayoutParams(0, dp(ctx, 38), 1f).apply { marginEnd = dp(ctx, 5) }
            attachPressAnim(this)
            setOnClickListener { clickCfChallengeOnly() }
        })
        btnRow.addView(Button(ctx).apply {
            text = if (targets.size > 1) "✓ Save & Next" else "✓ Save"
            textSize = 10f; isAllCaps = false; isSingleLine = true; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.WHITE)
            background = neonGradBtn("#2563EB", dpf(ctx, 10f))
            layoutParams = LinearLayout.LayoutParams(0, dp(ctx, 38), 1.15f).apply { marginEnd = dp(ctx, 5) }
            attachPressAnim(this)
            setOnClickListener {
                val token = stepToken.get()
                val srv = currentTarget()
                val ok = saveDomainState(wv.url ?: srv.probeUrl, requireClearance = false)
                advanceNext(token, ok)
            }
        })
        if (targets.size > 1) {
            btnRow.addView(Button(ctx).apply {
                text = "Skip"
                textSize = 10f; isAllCaps = false; isSingleLine = true; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.WHITE)
                background = cardBg("#1E293B", "#334155", dpf(ctx, 10f), 1)
                layoutParams = LinearLayout.LayoutParams(0, dp(ctx, 38), 0.7f).apply { marginEnd = dp(ctx, 5) }
                attachPressAnim(this)
                setOnClickListener { advanceNext(stepToken.get(), false) }
            })
        }
        btnRow.addView(Button(ctx).apply {
            text = "Close"
            textSize = 10f; isAllCaps = false; isSingleLine = true; setTypeface(typeface, Typeface.BOLD); setTextColor(safeColor("#CBD5E1"))
            background = cardBg("#141C2B", "#2A3650", dpf(ctx, 10f), 1)
            layoutParams = LinearLayout.LayoutParams(0, dp(ctx, 38), 0.7f)
            attachPressAnim(this)
            setOnClickListener { closeAll() }
        })
        container.addView(btnRow)

        val dlg = AlertDialog.Builder(ctx).setView(container).setCancelable(false).create()
        dialogRef = dlg
        dlg.setOnDismissListener { if (!closed.get()) closeAll() }

        runCatching {
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
            dlg.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            dlg.show()
            val width = (ctx.resources.displayMetrics.widthPixels * 0.95).toInt()
            dlg.window?.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
            loadCurrentTarget()
            handler.postDelayed(pollRunnable, 1600L)
        }
    }

    fun getSflixHost(ctx: Context): String =
        prefs(ctx).getString(KEY_SFLIX_HOST, SFLIX_HOSTS.first()) ?: SFLIX_HOSTS.first()
    fun setSflixHost(ctx: Context, host: String) =
        prefs(ctx).edit().putString(KEY_SFLIX_HOST, host).apply()

    fun getPreferredPlayer(ctx: Context): String =
        prefs(ctx).getString(KEY_PLAYER, PLAYER_OPTIONS.first()) ?: PLAYER_OPTIONS.first()
    fun setPreferredPlayer(ctx: Context, player: String) = prefs(ctx).edit().putString(KEY_PLAYER, player).apply()

    fun isExtractorEnabled(ctx: Context, key: String): Boolean =
        prefs(ctx).getBoolean("$KEY_EXT_PREFIX${key.lowercase()}", true)
    fun setExtractorEnabled(ctx: Context, key: String, enabled: Boolean) =
        prefs(ctx).edit().putBoolean("$KEY_EXT_PREFIX${key.lowercase()}", enabled).apply()

    fun isHindiOnly(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_HINDI_ONLY, false)
    fun setHindiOnly(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_HINDI_ONLY, enabled).apply()

    fun isQuality4kEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_Q_4K, true)
    fun setQuality4kEnabled(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_Q_4K, enabled).apply()

    fun isQuality1080Enabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_Q_1080, true)
    fun setQuality1080Enabled(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_Q_1080, enabled).apply()

    fun isQuality720Enabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_Q_720, true)
    fun setQuality720Enabled(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_Q_720, enabled).apply()

    fun isQuality480Enabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_Q_480, true)
    fun setQuality480Enabled(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_Q_480, enabled).apply()

    fun getPreferredQuality(ctx: Context): String = when {
        isQuality4kEnabled(ctx) -> "4K"
        isQuality1080Enabled(ctx) -> "1080p"
        isQuality720Enabled(ctx) -> "720p"
        isQuality480Enabled(ctx) -> "480p"
        else -> "AUTO"
    }

    fun isLowBufferMode(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_LOW_BUFFER, true)
    fun setLowBufferMode(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_LOW_BUFFER, enabled).apply()

    fun isDownloadOnly(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_DOWNLOAD_ONLY, false)
    fun setDownloadOnly(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_DOWNLOAD_ONLY, enabled).apply()

    fun getConcurrency(ctx: Context): Int = prefs(ctx).getInt(KEY_CONCURRENCY, 24)
    fun setConcurrency(ctx: Context, value: Int) = prefs(ctx).edit().putInt(KEY_CONCURRENCY, value.coerceIn(2, 50)).apply()

    fun getTimeoutSeconds(ctx: Context): Int = prefs(ctx).getInt(KEY_TIMEOUT_SEC, 25)
    fun setTimeoutSeconds(ctx: Context, sec: Int) = prefs(ctx).edit().putInt(KEY_TIMEOUT_SEC, sec.coerceIn(10, 60)).apply()

    fun isShuffleHomeCategories(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_SHUFFLE_HOME, false)
    fun setShuffleHomeCategories(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_SHUFFLE_HOME, enabled).apply()

    fun isServerEnabled(ctx: Context, key: String): Boolean {
        val enabled = prefs(ctx).getBoolean("$KEY_SRV_PREFIX${key.lowercase()}", true)
        if (!enabled) return false
        val langPref = MovieFoxProvider.getPreferredLanguage(ctx)
        if (langPref == "HI" || isHindiOnly(ctx)) {
            val item = SERVERS.firstOrNull { it.key.equals(key, true) }
            if (item != null && !item.isCustom && !item.isHindi) return false
        }
        return true
    }

    fun setServerEnabled(ctx: Context, key: String, enabled: Boolean) {
        prefs(ctx).edit().putBoolean("$KEY_SRV_PREFIX${key.lowercase()}", enabled).apply()
    }

    fun getServerOrder(ctx: Context): List<String> {
        prefs(ctx)
        val allKeys = SERVERS.map { it.key }
        val saved = prefs(ctx).getString(KEY_SRV_ORDER, null)?.split(",")?.filter { it.isNotBlank() } ?: return allKeys
        val valid = saved.filter { it in allKeys }
        return valid + (allKeys - valid.toSet())
    }

    fun saveServerOrder(ctx: Context, orderedKeys: List<String>) {
        prefs(ctx).edit().putString(KEY_SRV_ORDER, orderedKeys.joinToString(",")).apply()
    }

    fun getOrderedEnabledKeys(ctx: Context): List<String> =
        getServerOrder(ctx).filter { isServerEnabled(ctx, it) }

    private fun toRawGithubUrl(raw: String): String {
        val trimmed = raw.trim()
        val fixed = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed else "https://$trimmed"
        return when {
            fixed.contains("github.com/") && fixed.contains("/blob/") ->
                fixed.replace("https://github.com/", "https://raw.githubusercontent.com/").replace("/blob/", "/")
            fixed.contains("github.com/") && fixed.contains("/raw/") ->
                fixed.replace("https://github.com/", "https://raw.githubusercontent.com/").replace("/raw/", "/")
            else -> fixed
        }
    }

    private fun loadCs3ServersInternal(p: SharedPreferences): List<ServerItem> {
        val out = mutableListOf<ServerItem>()
        val raw = p.getString(KEY_CS3_SERVERS, "[]") ?: "[]"
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val key = obj.optString("key").trim()
                val name = obj.optString("name").trim()
                val probeUrl = obj.optString("probeUrl").trim()
                if (key.isNotBlank() && name.isNotBlank() && probeUrl.startsWith("http") && !isBlockedRepoUrl(probeUrl)) {
                    val tag = obj.optString("tag", "NUVIO").ifBlank { "NUVIO" }
                    out.add(
                        ServerItem(
                            key = key,
                            name = name,
                            tag = tag,
                            probeUrl = probeUrl,
                            accentHex = obj.optString("accentHex", "#10B981"),
                            isCustom = true,
                            isHindi = true,
                            category = "Movies",
                            runtimeBadge = "⚡ MF",
                            thumbnailUrl = obj.optString("thumbnailUrl", ""),
                            requiresCf = false
                        )
                    )
                }
            }
        }
        return out.distinctBy { "${it.name.lowercase()}|${it.probeUrl.lowercase()}" }
    }

    private fun saveCs3Servers(ctx: Context, list: List<ServerItem>) {
        val deduped = list
            .filter { it.probeUrl.startsWith("http") && !isBlockedRepoUrl(it.probeUrl) }
            .distinctBy { "${it.name.lowercase()}|${it.probeUrl.lowercase()}" }
        cachedCs3Servers.clear()
        cachedCs3Servers.addAll(deduped)
        val arr = JSONArray()
        deduped.forEach { srv ->
            arr.put(
                JSONObject()
                    .put("key", srv.key)
                    .put("name", srv.name)
                    .put("tag", srv.tag)
                    .put("probeUrl", srv.probeUrl)
                    .put("accentHex", srv.accentHex)
                    .put("runtimeBadge", "⚡ MF")
                    .put("thumbnailUrl", srv.thumbnailUrl)
            )
        }
        prefs(ctx).edit().putString(KEY_CS3_SERVERS, arr.toString()).apply()
    }

    fun getCs3Repos(ctx: Context): MutableList<Cs3RepoConfig> {
        val p = prefs(ctx)
        cachedCs3Repos?.let { return it }
        val loaded = mutableListOf<Cs3RepoConfig>()
        val raw = p.getString(KEY_CS3_REPOS, null)
        if (!raw.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id").trim()
                    val name = obj.optString("name").trim()
                    val url = obj.optString("repoUrl").trim()
                    if (id.isNotBlank() && url.startsWith("http") && !isBlockedRepoUrl(url)) {
                        loaded.add(
                            Cs3RepoConfig(
                                id = id,
                                name = name.ifBlank { url.substringAfter("://").substringBefore("/") },
                                repoUrl = url,
                                repoType = "NUVIO",
                                enabled = obj.optBoolean("enabled", true),
                                serverCount = obj.optInt("serverCount", 0)
                            )
                        )
                    }
                }
            }
        }
        cachedCs3Repos = loaded
        return loaded
    }

    fun saveCs3Repos(ctx: Context, list: List<Cs3RepoConfig>) {
        val clean = list.filter { it.repoUrl.startsWith("http") && !isBlockedRepoUrl(it.repoUrl) }
        cachedCs3Repos = clean.toMutableList()
        val arr = JSONArray()
        clean.forEach { r ->
            arr.put(
                JSONObject()
                    .put("id", r.id)
                    .put("name", r.name)
                    .put("repoUrl", r.repoUrl)
                    .put("repoType", r.repoType)
                    .put("enabled", r.enabled)
                    .put("serverCount", r.serverCount)
            )
        }
        prefs(ctx).edit().putString(KEY_CS3_REPOS, arr.toString()).apply()
    }

    private fun readHttpBytes(urlStr: String, timeoutMs: Int = 15000): ByteArray? = try {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", CF_BYPASS_UA)
        }
        val bytes = if (conn.responseCode in 200..299) conn.inputStream.use { it.readBytes() } else null
        runCatching { conn.errorStream?.close() }
        conn.disconnect()
        bytes
    } catch (e: Exception) {
        logParsing("AddonFetch", urlStr, "HTTP", e)
        null
    }

    // Only accepts real working Stremio / Nuvio manifest.json addons (never GitHub .cs3 repo links!)
    private suspend fun fetchManifestAddon(repo: Cs3RepoConfig): List<ServerItem> = withContext(Dispatchers.IO) {
        if (isBlockedRepoUrl(repo.repoUrl)) return@withContext emptyList()
        val bytes = readHttpBytes(repo.repoUrl) ?: return@withContext emptyList()
        val body = runCatching { String(bytes, Charsets.UTF_8).trim() }.getOrDefault("")
        if (!body.startsWith("{")) return@withContext emptyList()
        val out = mutableListOf<ServerItem>()
        runCatching {
            val root = JSONObject(body)
            if (root.has("resources") || root.has("catalogs") || (root.has("id") && root.has("version") && root.has("name"))) {
                val mName = root.optString("name").trim().ifBlank { repo.name }
                val baseAddonUrl = repo.repoUrl.substringBefore("/manifest.json").trimEnd('/')
                val slug = mName.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
                val thumb = root.optString("logo").ifBlank { root.optString("background") }.trim()
                if (!isBlockedRepoUrl(baseAddonUrl)) {
                    out.add(
                        ServerItem(
                            key = "nuv_${repo.id.takeLast(6)}_${slug.ifBlank { "addon" }}",
                            name = mName,
                            tag = "NUVIO",
                            probeUrl = "$baseAddonUrl/manifest.json",
                            accentHex = "#10B981",
                            isCustom = true,
                            isHindi = true,
                            category = "Movies",
                            runtimeBadge = "⚡ MF",
                            thumbnailUrl = thumb,
                            requiresCf = false
                        )
                    )
                }
            }
        }.onFailure { logParsing("ManifestParser", repo.repoUrl, "JSON", it) }
        out
    }

    private val HOME_SECTIONS = listOf(
        "/trending" to "Trending Now",
        "/movies?list=popular" to "Popular Movies",
        "/movies?list=top_rated" to "Top Rated Movies",
        "/movies?list=now_playing" to "Now Playing",
        "/movies?list=upcoming" to "Upcoming Movies",
        "/tv?list=popular" to "Popular TV Shows",
        "/tv?list=top_rated" to "Top Rated TV Shows",
        "/tv?list=airing_today" to "Airing Today TV",
        "/movies?lang=hi" to "Indian Movies (Hindi)",
        "/movies?region=IN" to "Bollywood",
        "/movies?lang=ta,te,ml,kn" to "South Indian",
        "/movies?lang=en" to "Hollywood",
        "/anime" to "Anime",
        "/dramas/korean" to "K-Drama",
        "/dramas/chinese" to "C-Drama",
        "/movies?genre=action" to "Action & Thriller",
        "/movies?genre=horror" to "Horror & Mystery",
        "/movies?genre=romance" to "Romance"
    )

    fun getOrderedHomeSections(ctx: Context): List<Pair<String, String>> {
        val saved = prefs(ctx).getString(KEY_HOME_ORDER, "").orEmpty().split('|')
        val rank = saved.withIndex().associate { it.value to it.index }
        return HOME_SECTIONS.sortedBy { rank[it.first] ?: Int.MAX_VALUE }
    }

    fun isHomeSectionEnabled(ctx: Context, key: String): Boolean =
        key !in prefs(ctx).getStringSet(KEY_HOME_DISABLED, emptySet()).orEmpty()

    fun setHomeSectionEnabled(ctx: Context, key: String, enabled: Boolean) {
        if (HOME_SECTIONS.none { it.first == key }) return
        val disabled = prefs(ctx).getStringSet(KEY_HOME_DISABLED, emptySet()).orEmpty().toMutableSet()
        if (enabled) disabled.remove(key) else disabled.add(key)
        if (HOME_SECTIONS.all { it.first in disabled }) return
        prefs(ctx).edit().putStringSet(KEY_HOME_DISABLED, disabled).apply()
    }

    fun saveHomeSectionOrder(ctx: Context, keys: List<String>) {
        val known = HOME_SECTIONS.map { it.first }
        val complete = (keys.filter { it in known } + known).distinct()
        prefs(ctx).edit().putString(KEY_HOME_ORDER, complete.joinToString("|")).apply()
    }

    fun getHomeSections(ctx: Context?): List<Pair<String, String>> {
        if (ctx == null) return HOME_SECTIONS
        return getOrderedHomeSections(ctx).filter { isHomeSectionEnabled(ctx, it.first) }
            .ifEmpty { HOME_SECTIONS.take(1) }
    }

    fun show(rawCtx: Context) {
        val ctx = resolveActivityContext(rawCtx)
        if (!isContextAlive(ctx)) return
        bindContext(ctx)
        prefs(ctx)
        SettingsUi(ctx).show()
    }

    private class SettingsUi(private val ctx: Context) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        private val popups = mutableListOf<Dialog>()
        private val busyProviders = mutableSetOf<String>()
        private val probeSlots = kotlinx.coroutines.sync.Semaphore(6)
        private var screen = "home"
        private var providerQuery = ""
        private var logFilter = "ALL"
        private var healthSort = "Name"
        private var syncing = false
        private var testingAll = false
        private var providerAdapter: BaseAdapter? = null
        private var providerItems: List<ServerItem> = emptyList()
        private var enabledCount: TextView? = null
        private var testAllButton: TextView? = null
        private var providerEmpty: TextView? = null
        private val accent: Int get() = safeColor(getSelectedTheme(ctx).primaryHex)
        private val fg = safeColor("#F3F3F5")
        private val muted = safeColor("#A3A3AA")
        private val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = bg("#121212", 20)
            clipToOutline = true
            isFocusableInTouchMode = true
        }
        private val title = label("MovieFox Settings", 20f, bold = true)
        private val back = action("‹", "Back to settings") { navigate("home") }.apply {
            textSize = 32f
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 40), dp(ctx, 48))
        }
        private val save = action("✓  Save", "Save settings and close") {
            safeToast(ctx, "Settings saved")
            dialog.dismiss()
        }
        private val content = FrameLayout(ctx)
        private val dialog: AlertDialog = AlertDialog.Builder(ctx).create().apply { setView(root, 0, 0, 0, 0) }

        private fun bg(hex: String = "#202020", radius: Int = 12) = GradientDrawable().apply {
            setColor(safeColor(hex))
            cornerRadius = dpf(ctx, radius.toFloat())
        }

        private fun label(value: String, size: Float = 14f, color: Int = fg, bold: Boolean = false) = TextView(ctx).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setLineSpacing(dpf(ctx, 1f), 1f)
        }

        private fun interactive(view: View) {
            view.isFocusable = true
            if (android.os.Build.VERSION.SDK_INT >= 23) {
                view.foreground = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x22625BFF), null,
                    GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dpf(ctx, 12f) }
                )
            }
        }

        private fun action(text: String, description: String = text, onClick: () -> Unit): TextView =
            label(text, 12f, safeColor("#B6B2FF"), true).apply {
                gravity = Gravity.CENTER
                contentDescription = description
                minHeight = dp(ctx, 44)
                setPadding(dp(ctx, 12), dp(ctx, 6), dp(ctx, 12), dp(ctx, 6))
                background = bg("#252336", 24)
                interactive(this)
                setOnClickListener { onClick() }
            }

        private fun column(): LinearLayout = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        private fun card(): LinearLayout = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(ctx, 58)
            background = bg()
            setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(ctx, 6)
            }
        }

        private fun copyColumn(row: LinearLayout, heading: String, detail: String = ""): LinearLayout {
            val col = column().apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(ctx, 8)
                }
                addView(label(heading))
                if (detail.isNotBlank()) addView(label(detail, 11.5f, muted).apply { setPadding(0, dp(ctx, 3), 0, 0) })
            }
            row.addView(col)
            return col
        }

        private fun section(parent: LinearLayout, text: String) {
            parent.addView(label(text, 12f, muted).apply {
                setPadding(dp(ctx, 2), dp(ctx, 16), 0, dp(ctx, 8))
            })
        }

        private fun note(parent: LinearLayout, text: String) {
            parent.addView(label(text, 11.5f, muted).apply {
                setPadding(dp(ctx, 2), dp(ctx, 8), dp(ctx, 2), dp(ctx, 10))
            })
        }

        // Unique Branded Poster Card with Unique Custom Text & Live Engine Pills
        private fun buildUniquePosterHeroCard(): FrameLayout {
            val theme = getSelectedTheme(ctx)
            val badgeTxt = getUiPosterBadge(ctx)
            val titleTxt = getUiPosterTitle(ctx)
            val subTxt = getUiPosterSubtitle(ctx)
            val customUrl = getCustomBannerThumbnailUrl(ctx)
            val enabledSrvs = SERVERS.count { isServerEnabled(ctx, it.key) }
            val cfServers = getCfProtectedServers(ctx)
            val cfVerified = cfServers.count { isDomainCfVerified(ctx, getEffectiveDomain(ctx, it)) }
            val langCode = MovieFoxProvider.getPreferredLanguage(ctx)

            val heroCard = FrameLayout(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 146)).apply {
                    topMargin = dp(ctx, 10)
                    bottomMargin = dp(ctx, 6)
                }
                background = GradientDrawable().apply {
                    setColor(safeColor("#141322"))
                    cornerRadius = dpf(ctx, 18f)
                    setStroke(dp(ctx, 1), alphaColor(theme.primaryHex, 150))
                }
                clipToOutline = true
            }

            val backdropIv = ImageView(ctx).apply {
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(createUniquePosterBitmap(720, 320, theme, "MF"))
            }
            heroCard.addView(backdropIv)

            // Dark readability scrim
            heroCard.addView(View(ctx).apply {
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                background = GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(alphaColor("#0B0C14", 220), alphaColor("#0B0C14", 155), alphaColor("#0B0C14", 85))
                )
            })

            val overlay = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                setPadding(dp(ctx, 13), dp(ctx, 12), dp(ctx, 13), dp(ctx, 12))
            }

            // Left vertical mini poster thumbnail frame
            val posterFrame = FrameLayout(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(dp(ctx, 76), dp(ctx, 114)).apply { marginEnd = dp(ctx, 13) }
                background = GradientDrawable().apply {
                    cornerRadius = dpf(ctx, 12f)
                    setStroke(dp(ctx, 1), alphaColor(theme.primaryHex, 190))
                    setColor(safeColor("#171929"))
                }
                clipToOutline = true
            }
            val miniPosterIv = ImageView(ctx).apply {
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(createUniquePosterBitmap(240, 360, theme, "MF"))
            }
            val posterTag = label("4K • HD", 8.5f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(alphaColor(theme.primaryHex, 210))
                    cornerRadius = dpf(ctx, 6f)
                }
                setPadding(dp(ctx, 5), dp(ctx, 2), dp(ctx, 5), dp(ctx, 2))
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                    bottomMargin = dp(ctx, 6)
                }
            }
            posterFrame.addView(miniPosterIv)
            posterFrame.addView(posterTag)

            if (customUrl.startsWith("http")) {
                scope.launch {
                    val bmp = loadBitmapFromUrl(customUrl)
                    if (bmp != null && dialog.isShowing) {
                        backdropIv.setImageBitmap(bmp)
                        miniPosterIv.setImageBitmap(bmp)
                    }
                }
            }

            val textCol = column().apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            textCol.addView(label(badgeTxt, 8.8f, safeColor("#C7C4FF"), true).apply {
                letterSpacing = 0.08f
                background = tintBadgeBg(theme.primaryHex, dpf(ctx, 7f), 55, 130)
                setPadding(dp(ctx, 7), dp(ctx, 2), dp(ctx, 7), dp(ctx, 2))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(ctx, 5)
                }
            })
            textCol.addView(label(titleTxt, 16f, Color.WHITE, true).apply {
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            })
            textCol.addView(label(subTxt, 10.5f, safeColor("#CBD5E1")).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(ctx, 3), 0, dp(ctx, 8))
            })

            val pillRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            fun miniPill(txt: String, hex: String) = label(txt, 8.8f, safeColor(hex), true).apply {
                background = tintBadgeBg(hex, dpf(ctx, 7f), 42, 105)
                setPadding(dp(ctx, 6), dp(ctx, 2), dp(ctx, 6), dp(ctx, 2))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(ctx, 5)
                }
            }
            pillRow.addView(miniPill("$enabledSrvs/${SERVERS.size} ON", "#38BDF8"))
            pillRow.addView(miniPill("CF $cfVerified/${cfServers.size}", "#34D399"))
            pillRow.addView(miniPill(langCode, "#FBBF24"))
            textCol.addView(pillRow)

            overlay.addView(posterFrame)
            overlay.addView(textCol)
            heroCard.addView(overlay)
            interactive(heroCard)
            heroCard.setOnClickListener { navigate("posters") }
            return heroCard
        }

        private fun nav(parent: LinearLayout, text: String, detail: String, symbol: String = "", onClick: () -> Unit) {
            val row = card()
            if (symbol.isNotEmpty()) row.addView(label(symbol, 18f, safeColor("#B6B2FF")).apply {
                gravity = Gravity.CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                layoutParams = LinearLayout.LayoutParams(dp(ctx, 34), dp(ctx, 34)).apply { marginEnd = dp(ctx, 8) }
            })
            copyColumn(row, text, detail)
            row.addView(label("›", 22f, muted).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO })
            interactive(row)
            row.setOnClickListener { onClick() }
            parent.addView(row)
        }

        private fun toggle(parent: LinearLayout, text: String, detail: String, checked: Boolean, change: (Boolean) -> Unit) {
            val row = card()
            copyColumn(row, text, detail)
            val control = Switch(ctx).apply {
                isChecked = checked
                contentDescription = text
                minWidth = dp(ctx, 48)
                minHeight = dp(ctx, 48)
                thumbTintList = android.content.res.ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(accent, safeColor("#B7B7C0"))
                )
                trackTintList = android.content.res.ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(safeColor("#504B85"), safeColor("#424249"))
                )
                setOnCheckedChangeListener { _, value -> change(value) }
            }
            row.addView(control)
            row.setOnClickListener { control.isChecked = !control.isChecked }
            parent.addView(row)
        }

        private fun check(checked: Boolean, description: String, change: (Boolean) -> Unit) = CheckBox(ctx).apply {
            isChecked = checked
            contentDescription = description
            buttonTintList = android.content.res.ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(accent, muted)
            )
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 42), dp(ctx, 48))
            setOnCheckedChangeListener { _, value -> change(value) }
        }

        private fun input(hintText: String, value: String = ""): EditText = EditText(ctx).apply {
            hint = hintText
            setText(value)
            textSize = 14f
            setTextColor(fg)
            setHintTextColor(muted)
            isSingleLine = true
            minHeight = dp(ctx, 48)
            background = GradientDrawable().apply {
                setColor(safeColor("#171717")); cornerRadius = dpf(ctx, 8f); setStroke(dp(ctx, 1), safeColor("#333333"))
            }
            setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(ctx, 10)
            }
        }

        private fun onText(input: EditText, changed: (String) -> Unit) {
            input.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { changed(s?.toString().orEmpty()) }
                override fun afterTextChanged(s: Editable?) {}
            })
        }

        private fun scrollPage(): LinearLayout {
            val body = column().apply { setPadding(dp(ctx, 14), 0, dp(ctx, 14), dp(ctx, 16)) }
            content.addView(ScrollView(ctx).apply {
                isFillViewport = true
                isVerticalScrollBarEnabled = false
                addView(body)
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            return body
        }

        private fun presentPopup(box: LinearLayout): AlertDialog {
            val popup: AlertDialog = AlertDialog.Builder(ctx).create().apply { setView(box, 0, 0, 0, 0) }
            popups.add(popup)
            popup.setOnDismissListener { popups.remove(popup) }
            popup.show()
            popup.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            popup.window?.setLayout(minOf((ctx.resources.displayMetrics.widthPixels * 0.88f).toInt(), dp(ctx, 440)), ViewGroup.LayoutParams.WRAP_CONTENT)
            return popup
        }

        private fun popupBox(text: String): LinearLayout = column().apply {
            background = bg("#242424", 22)
            setPadding(dp(ctx, 20), dp(ctx, 20), dp(ctx, 20), dp(ctx, 16))
            addView(label(text, 20f, bold = true).apply { setPadding(0, 0, 0, dp(ctx, 16)) })
        }

        private fun choose(title: String, values: List<String>, selected: String, change: (String) -> Unit) {
            val box = popupBox(title)
            val options = column()
            lateinit var popup: AlertDialog
            values.forEach { value ->
                options.addView(RadioButton(ctx).apply {
                    text = value; textSize = 14f; setTextColor(fg); minHeight = dp(ctx, 48)
                    isChecked = value == selected
                    buttonTintList = android.content.res.ColorStateList.valueOf(accent)
                    setOnClickListener { change(value); popup.dismiss(); navigate(screen) }
                })
            }
            box.addView(ScrollView(ctx).apply { addView(options) }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                minOf(dp(ctx, values.size * 48), (ctx.resources.displayMetrics.heightPixels * 0.5f).toInt())
            ))
            box.addView(action("Cancel") { popup.dismiss() })
            popup = presentPopup(box)
        }

        private fun confirm(title: String, message: String, button: String, action: () -> Unit) {
            val box = popupBox(title)
            note(box, message)
            lateinit var popup: AlertDialog
            box.addView(this.action(button) { action(); popup.dismiss() })
            box.addView(this.action("Cancel") { popup.dismiss() })
            popup = presentPopup(box)
        }

        private fun editMovedDomainDialog(srv: ServerItem) {
            val box = popupBox("${srv.name} Domain")
            note(box, "Edit domain if site moved to a new mirror. Available clones: ${srv.mirrorUrls.size}")
            val domInput = input("https://new-domain.com/", getEffectiveDomain(ctx, srv))
            domInput.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            box.addView(domInput)
            if (srv.mirrorUrls.isNotEmpty()) {
                val mirrorRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                srv.mirrorUrls.forEach { mUrl ->
                    val host = runCatching { URL(mUrl).host }.getOrDefault(mUrl)
                    mirrorRow.addView(action(host) { domInput.setText(mUrl) }.apply {
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 36)).apply { marginEnd = dp(ctx, 6) }
                    })
                }
                box.addView(HorizontalScrollView(ctx).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(mirrorRow)
                    setPadding(0, 0, 0, dp(ctx, 10))
                })
            }
            lateinit var popup: AlertDialog
            box.addView(action("Save domain") {
                val raw = domInput.text.toString().trim()
                val fixed = if (raw.startsWith("http")) raw else "https://$raw"
                if (isBlockedRepoUrl(fixed) || runCatching { URL(fixed).host }.getOrNull().isNullOrBlank()) {
                    domInput.error = "Enter a valid website domain (not GitHub)"
                } else {
                    updateActiveDomain(ctx, srv.key, fixed)
                    safeToast(ctx, "${srv.name} domain updated")
                    popup.dismiss()
                    navigate(screen)
                }
            })
            box.addView(action("Cancel") { popup.dismiss() })
            popup = presentPopup(box)
            popup.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }

        fun show() {
            val toolbar = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(ctx, 10), dp(ctx, 8), dp(ctx, 12), dp(ctx, 8))
                addView(back)
                addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(save, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 48)))
            }
            root.addView(toolbar)
            root.addView(View(ctx).apply { setBackgroundColor(safeColor("#2A2A2A")) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1)))
            root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            dialog.setOnDismissListener {
                scope.cancel()
                popups.toList().forEach { it.dismiss() }
            }
            dialog.setOnKeyListener { _, key, event ->
                if (key == android.view.KeyEvent.KEYCODE_BACK && screen != "home") {
                    if (event.action == android.view.KeyEvent.ACTION_UP) navigate("home")
                    true
                } else false
            }
            dialog.setCanceledOnTouchOutside(false)
            dialog.show()
            dialog.window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                val metrics = ctx.resources.displayMetrics
                setLayout(minOf((metrics.widthPixels * 0.93f).toInt(), dp(ctx, 560)), (metrics.heightPixels * 0.85f).toInt())
                setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                setDimAmount(0.64f)
            }
            navigate("home")
        }

        private fun navigate(destination: String) {
            val previousScroll = if (screen == destination) (content.getChildAt(0) as? ScrollView)?.scrollY ?: 0 else 0
            screen = destination
            content.removeAllViews()
            providerAdapter = null
            enabledCount = null
            testAllButton = null
            providerEmpty = null
            title.text = when (destination) {
                "providers" -> "Working Providers"
                "order" -> "Provider Order"
                "extractors" -> "Extractors"
                "filters" -> "Link Filters"
                "links" -> "Link Appearance"
                "player" -> "Player"
                "repos" -> "Nuvio / Stremio Addons"
                "cloudflare" -> "Cloudflare Checks"
                "posters" -> "Unique Poster & Artwork"
                "sections" -> "Home Sections"
                "language" -> "Content Language"
                "subtitles" -> "Subtitles"
                "speed" -> "Speed & Mirrors"
                "health" -> "Provider Health"
                "logs" -> "Recent Activity"
                "theme" -> "Color Theme"
                else -> "MovieFox Settings"
            }
            back.visibility = if (destination == "home") View.GONE else View.VISIBLE
            save.setTextColor(safeColor("#C7C4FF"))
            root.requestFocus()
            (ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)
                ?.hideSoftInputFromWindow(root.windowToken, 0)
            when (destination) {
                "providers" -> providers()
                "order" -> providerOrder()
                "extractors" -> extractors()
                "filters" -> filters()
                "links" -> linkAppearance()
                "player" -> player()
                "repos" -> repositories()
                "cloudflare" -> cloudflare()
                "posters" -> posters()
                "sections" -> homeSections()
                "language" -> languages()
                "subtitles" -> subtitles()
                "speed" -> speed()
                "health" -> health()
                "logs" -> logs()
                "theme" -> themes()
                else -> home()
            }
            if (previousScroll > 0) (content.getChildAt(0) as? ScrollView)?.let { scroll ->
                scroll.post { scroll.scrollTo(0, previousScroll) }
            }
        }

        private fun home() {
            val p = scrollPage()
            p.addView(buildUniquePosterHeroCard())
            val cfList = getCfProtectedServers(ctx)
            val cfDone = cfList.count { isDomainCfVerified(ctx, getEffectiveDomain(ctx, it)) }

            section(p, "Streaming")
            nav(p, "Providers", "${SERVERS.count { isServerEnabled(ctx, it.key) }} / ${SERVERS.size} working servers • clone mirrors & moved domains", "▦") { navigate("providers") }
            nav(p, "Extractors", "HubCloud, GDFlix, Pixeldrain, XCloud & embeds", "↗") { navigate("extractors") }
            nav(p, "Link Filters", "Quality, language & auto-off dead servers", "≡") { navigate("filters") }
            nav(p, "Link Appearance", "${getLinkAppearanceStyle(ctx)} • stream label style", "Aa") { navigate("links") }
            nav(p, "Player", getPreferredPlayer(ctx), "▷") { navigate("player") }

            section(p, "Cloudflare Shield (CF Sites Only)")
            nav(p, "Cloudflare Checks", "$cfDone / ${cfList.size} CF-protected websites verified", "◇") { navigate("cloudflare") }

            section(p, "Content & Unique UI Poster")
            nav(p, "Unique Poster & Artwork", "${getPosterProvider(ctx)} • ${getPosterQuality(ctx)} • Custom UI Poster", "▣") { navigate("posters") }
            nav(p, "Home Sections", "Choose and reorder category & genre rows", "⌂") { navigate("sections") }
            nav(p, "Content Language", languageName(MovieFoxProvider.getPreferredLanguage(ctx)), "◎") { navigate("language") }
            nav(p, "Subtitles", "Language, SDH filtering and session cache", "CC") { navigate("subtitles") }

            section(p, "Addons & Smart Loading")
            nav(p, "Nuvio / Stremio Manifests", "Add manifest.json stream addons (no GitHub clutter)", "⊞") { navigate("repos") }
            nav(p, "Speed & Mirrors", "Parallel requests, timeout & auto-mirror failover", "ϟ") { navigate("speed") }
            nav(p, "Provider Health", "Live probe, auto-switch moved domains & disable dead", "▥") { navigate("health") }
            nav(p, "Recent Activity", "Search, link and error logs for this session", "◷") { navigate("logs") }

            section(p, "Appearance")
            nav(p, "Color Theme", getSelectedTheme(ctx).name, "◐") { navigate("theme") }
        }

        private fun refreshProviderRows() {
            providerItems = visibleProviders()
            providerAdapter?.notifyDataSetChanged()
            enabledCount?.text = "${SERVERS.count { isServerEnabled(ctx, it.key) }} / ${SERVERS.size} enabled • tap Domain to change moved URL"
            providerEmpty?.visibility = if (providerItems.isEmpty()) View.VISIBLE else View.GONE
        }

        private fun visibleProviders(): List<ServerItem> {
            val order = getServerOrder(ctx).withIndex().associate { it.value to it.index }
            return SERVERS.sortedBy { order[it.key] ?: Int.MAX_VALUE }.filter {
                val dom = getEffectiveDomain(ctx, it)
                providerQuery.isBlank() || "${it.name} ${it.tag} ${it.category} $dom".contains(providerQuery, true)
            }
        }

        private fun providers() {
            val list = ListView(ctx).apply {
                divider = ColorDrawable(Color.TRANSPARENT); dividerHeight = dp(ctx, 6)
                isVerticalScrollBarEnabled = false
                setPadding(dp(ctx, 14), 0, dp(ctx, 14), dp(ctx, 14)); clipToPadding = false
            }
            val header = column()
            enabledCount = label("", 11.5f, muted).apply { setPadding(0, dp(ctx, 10), 0, dp(ctx, 10)) }
            header.addView(enabledCount)
            val search = input("Search providers or domains (e.g. hdhub4u, castle)", providerQuery)
            header.addView(search)
            val actions = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            actions.addView(action("All ON") {
                visibleProviders().forEach { setServerEnabled(ctx, it.key, true) }; refreshProviderRows()
            }.apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 40)).apply { marginEnd = dp(ctx, 6) } })
            actions.addView(action("All OFF") {
                visibleProviders().forEach { setServerEnabled(ctx, it.key, false) }; refreshProviderRows()
            }.apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 40)).apply { marginEnd = dp(ctx, 6) } })
            actions.addView(action("Disable dead") {
                val count = disableDeadServers(ctx)
                refreshProviderRows()
                safeToast(ctx, if (count > 0) "Disabled $count dead servers" else "Tap Test all first to scan dead servers")
            }.apply {
                setTextColor(safeColor("#FCA5A5"))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 40)).apply { marginEnd = dp(ctx, 6) }
            })
            testAllButton = action(if (testingAll) "Testing…" else "Test all") { testAll() }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 40)).apply { marginEnd = dp(ctx, 6) }
            }
            actions.addView(testAllButton)
            actions.addView(action("Order") { navigate("order") }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 40))
            })
            header.addView(HorizontalScrollView(ctx).apply {
                isHorizontalScrollBarEnabled = false; addView(actions)
                setPadding(0, 0, 0, dp(ctx, 8))
            })
            providerEmpty = label("No providers match your search.", 13f, muted).apply { setPadding(0, dp(ctx, 24), 0, dp(ctx, 24)) }
            header.addView(providerEmpty)
            list.addHeaderView(header, null, false)
            providerAdapter = object : BaseAdapter() {
                override fun getCount() = providerItems.size
                override fun getItem(position: Int) = providerItems[position]
                override fun getItemId(position: Int) = position.toLong()
                override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                    val srv = getItem(position)
                    val holder = (convertView?.tag as? ProviderRow) ?: run {
                        val row = card().apply {
                            setPadding(dp(ctx, 8), dp(ctx, 6), dp(ctx, 8), dp(ctx, 6))
                            layoutParams = AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        }
                        val cb = check(false, "") {}
                        val name = label("", 13.5f, fg, true)
                        val hostTv = label("", 10.2f, muted)
                        val status = label("", 10f)
                        val col = column().apply {
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                            addView(name); addView(hostTv); addView(status)
                        }
                        val domainBtn = action("URL") {}.apply {
                            textSize = 10f
                            setPadding(dp(ctx, 8), dp(ctx, 4), dp(ctx, 8), dp(ctx, 4))
                            background = bg("#1A1F30", 10)
                            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 34)).apply { marginEnd = dp(ctx, 4) }
                        }
                        val test = action("TEST") {}.apply {
                            textSize = 10.5f
                            setTextColor(safeColor("#65C6BE")); background = ColorDrawable(Color.TRANSPARENT)
                            setPadding(dp(ctx, 8), dp(ctx, 4), dp(ctx, 8), dp(ctx, 4))
                        }
                        row.addView(cb); row.addView(col); row.addView(domainBtn); row.addView(test)
                        ProviderRow(row, cb, name, hostTv, status, domainBtn, test).also { row.tag = it }
                    }
                    holder.checked.setOnCheckedChangeListener(null)
                    holder.checked.isChecked = isServerEnabled(ctx, srv.key)
                    holder.checked.contentDescription = "Enable ${srv.name}"
                    holder.checked.setOnCheckedChangeListener { _, it ->
                        setServerEnabled(ctx, srv.key, it); refreshProviderRows()
                    }
                    val activeDom = getEffectiveDomain(ctx, srv)
                    val hostName = runCatching { URL(activeDom).host }.getOrDefault(activeDom)
                    val cfTag = if (srv.requiresCf) " • CF" else ""
                    val mirrorTag = if (srv.mirrorUrls.isNotEmpty()) " • +${srv.mirrorUrls.size} clones" else ""
                    holder.name.text = "${srv.name}  [${srv.tag}]$cfTag"
                    holder.host.text = "$hostName$mirrorTag"

                    val h = getServerHealth(srv.key)
                    val busy = srv.key in busyProviders
                    holder.status.visibility = if (busy || h != null) View.VISIBLE else View.GONE
                    holder.status.text = if (busy) "PROBING MIRRORS…" else h?.let { "${it.status} · ${it.latencyMs} ms" }.orEmpty()
                    holder.status.setTextColor(safeColor(if (busy) "#F2B76B" else if (h?.isHealthy == true) "#8AD6AB" else "#F87171"))

                    holder.domainBtn.visibility = if (srv.tag.equals("MANIFEST", true)) View.GONE else View.VISIBLE
                    holder.domainBtn.setOnClickListener { editMovedDomainDialog(srv) }

                    holder.test.contentDescription = "Test ${srv.name}"
                    holder.test.isEnabled = !busy
                    holder.test.setOnClickListener { testOne(srv) }
                    holder.root.setOnClickListener { holder.checked.isChecked = !holder.checked.isChecked }
                    return holder.root
                }
            }
            list.adapter = providerAdapter
            onText(search) { providerQuery = it.trim(); refreshProviderRows() }
            content.addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            refreshProviderRows()
        }

        private class ProviderRow(
            val root: LinearLayout,
            val checked: CheckBox,
            val name: TextView,
            val host: TextView,
            val status: TextView,
            val domainBtn: TextView,
            val test: TextView
        )

        private suspend fun runProbe(srv: ServerItem) {
            if (!busyProviders.add(srv.key)) return
            refreshProviderRows()
            try {
                probeSlots.acquire()
                try { probeServerLive(srv) } finally { probeSlots.release() }
            } finally {
                busyProviders.remove(srv.key)
                if (dialog.isShowing) refreshProviderRows()
            }
        }

        private fun testOne(srv: ServerItem) {
            scope.launch { runProbe(srv) }
        }

        private fun testAll() {
            if (testingAll) return
            testingAll = true
            testAllButton?.text = "Testing…"
            val targets = if (screen == "providers") visibleProviders() else SERVERS.toList()
            scope.launch {
                try { supervisorScope { targets.map { async { runProbe(it) } }.awaitAll() } }
                finally {
                    testingAll = false
                    if (dialog.isShowing) {
                        testAllButton?.text = "Test all"
                        if (screen == "health") navigate("health")
                    }
                }
            }
        }

        private fun providerOrder() {
            val p = scrollPage()
            note(p, "Use the arrows to set the order in which providers are requested.")
            val byKey = SERVERS.associateBy { it.key }
            val keys = getServerOrder(ctx)
            keys.forEachIndexed { index, key ->
                val srv = byKey[key] ?: return@forEachIndexed
                val row = card()
                copyColumn(row, srv.name, runCatching { URL(getEffectiveDomain(ctx, srv)).host }.getOrDefault(""))
                listOf(-1 to "↑", 1 to "↓").forEach { (delta, glyph) ->
                    row.addView(action(glyph, "Move ${srv.name} ${if (delta < 0) "up" else "down"}") {
                        val order = getServerOrder(ctx).toMutableList()
                        val from = order.indexOf(key); val to = from + delta
                        if (from >= 0 && to in order.indices) {
                            java.util.Collections.swap(order, from, to); saveServerOrder(ctx, order); navigate("order")
                        }
                    }.apply { isEnabled = index + delta in keys.indices; alpha = if (isEnabled) 1f else 0.25f })
                }
                p.addView(row)
            }
        }

        private fun extractors() {
            val p = scrollPage()
            note(p, "Choose which link resolvers MovieFox can use.")
            EXTRACTORS.forEach { ext ->
                val row = card()
                val cb = check(isExtractorEnabled(ctx, ext.key), "Enable ${ext.name}") { setExtractorEnabled(ctx, ext.key, it) }
                row.addView(cb); copyColumn(row, ext.name, ext.hosts)
                row.setOnClickListener { cb.isChecked = !cb.isChecked }; p.addView(row)
            }
        }

        private fun filters() {
            val p = scrollPage()
            section(p, "Resolution")
            toggle(p, "4K & 1440p", "Ultra HD and QHD links", isQuality4kEnabled(ctx)) { setQuality4kEnabled(ctx, it) }
            toggle(p, "1080p", "Full HD links", isQuality1080Enabled(ctx)) { setQuality1080Enabled(ctx, it) }
            toggle(p, "720p", "HD links", isQuality720Enabled(ctx)) { setQuality720Enabled(ctx, it) }
            toggle(p, "480p & below", "Lower resolution links", isQuality480Enabled(ctx)) { setQuality480Enabled(ctx, it) }
            note(p, "Adaptive streams and links with unknown quality may still appear.")
            section(p, "Language")
            nav(p, "Preferred language", languageName(MovieFoxProvider.getPreferredLanguage(ctx))) { navigate("language") }
            toggle(p, "Hindi providers only", "Limit requests to Hindi-compatible providers", isHindiOnly(ctx)) { setHindiOnly(ctx, it) }
            section(p, "Link type")
            toggle(p, "Download links only", "Prefer direct files and exclude HLS / DASH streams", isDownloadOnly(ctx)) { setDownloadOnly(ctx, it) }
            section(p, "Provider health")
            toggle(p, "Disable failing providers", "Automatically turn off providers that fail or time out", isAutoOffDeadServers(ctx)) { setAutoOffDeadServers(ctx, it) }
        }

        private fun radioCard(parent: LinearLayout, title: String, description: String, selected: Boolean, select: () -> Unit) {
            val row = card()
            copyColumn(row, title, description)
            row.addView(RadioButton(ctx).apply {
                isChecked = selected
                contentDescription = title
                buttonTintList = android.content.res.ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(accent, muted)
                )
                minHeight = dp(ctx, 48); minWidth = dp(ctx, 40)
                setOnClickListener { select() }
            })
            interactive(row); row.setOnClickListener { select() }; parent.addView(row)
        }

        private fun linkAppearance() {
            val p = scrollPage()
            note(p, "Choose how MovieFox names links in the source picker.")
            section(p, "Format")
            val descriptions = mapOf(
                "Standard" to "Keep the original link name.\nHDHub4u [1080p HLS]",
                "Enhanced" to "Add clear quality and language tags.\nHDHub4u • HLS ⚡ 1080p • HI",
                "Multi-Line" to "Separate the source and technical details.\nHDHub4u >> HLS\n1080p • HLS • HI",
                "Boxed" to "Put each detail in its own brackets.\n[HDHub4u] [HLS] [1080p] [HI]",
                "Sleek" to "A compact line separated by dots.\nHDHub4u • HLS • 1080p • HI"
            )
            LINK_STYLE_OPTIONS.forEach { style ->
                radioCard(p, style, descriptions[style].orEmpty(), getLinkAppearanceStyle(ctx) == style) {
                    setLinkAppearanceStyle(ctx, style); navigate("links")
                }
            }
        }

        private fun player() {
            val p = scrollPage()
            section(p, "Preferred player")
            PLAYER_OPTIONS.forEach { option ->
                radioCard(p, option, "", getPreferredPlayer(ctx) == option) { setPreferredPlayer(ctx, option); navigate("player") }
            }
            note(p, "Player launch behavior is managed by the host app.")
        }

        private fun languageName(code: String): String = when (code) {
            "HI" -> "Hindi"; "EN" -> "English"; "SOUTH" -> "South Indian"; "ASIAN" -> "Asian"; else -> "All languages"
        }

        private fun languages() {
            val p = scrollPage()
            note(p, "Applies to home rows, search priority and link filtering.")
            MovieFoxProvider.SUPPORTED_LANGUAGE_FILTERS.forEach { code ->
                radioCard(p, languageName(code), "", MovieFoxProvider.getPreferredLanguage(ctx) == code) {
                    MovieFoxProvider.setPreferredLanguage(ctx, code)
                    setHindiOnly(ctx, code == "HI")
                    navigate("language")
                }
            }
        }

        private fun subtitles() {
            val p = scrollPage()
            section(p, "Language")
            nav(p, "Content language", languageName(MovieFoxProvider.getPreferredLanguage(ctx))) { navigate("language") }
            section(p, "Subtitle preferences")
            toggle(p, "Skip SDH subtitles", "Filter tracks tagged for hearing-impaired viewers", isSkipSdhSubs(ctx)) { setSkipSdhSubs(ctx, it) }
            toggle(p, "Session subtitle cache", "Reuse fetched subtitles while switching sources", isSubSessionCache(ctx)) { setSubSessionCache(ctx, it) }
        }

        private fun posters() {
            val p = scrollPage()
            p.addView(buildUniquePosterHeroCard())

            section(p, "Unique UI Poster & Custom Text")
            val badgeIn = input("Top badge text", getUiPosterBadge(ctx))
            val titleIn = input("Unique poster headline", getUiPosterTitle(ctx))
            val subIn = input("Unique poster tagline", getUiPosterSubtitle(ctx))
            val urlIn = input("Custom poster image URL (optional, leave blank for neon artwork)", getCustomBannerThumbnailUrl(ctx))
            p.addView(badgeIn)
            p.addView(titleIn)
            p.addView(subIn)
            p.addView(urlIn)
            val btnRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            btnRow.addView(action("Apply Unique Poster") {
                setUiPosterBadge(ctx, badgeIn.text.toString())
                setUiPosterTitle(ctx, titleIn.text.toString())
                setUiPosterSubtitle(ctx, subIn.text.toString())
                setCustomBannerThumbnailUrl(ctx, urlIn.text.toString())
                safeToast(ctx, "Unique poster updated")
                navigate("posters")
            }.apply { layoutParams = LinearLayout.LayoutParams(0, dp(ctx, 44), 1.3f).apply { marginEnd = dp(ctx, 8) } })
            btnRow.addView(action("Reset") {
                setUiPosterBadge(ctx, DEFAULT_POSTER_BADGE)
                setUiPosterTitle(ctx, DEFAULT_POSTER_TITLE)
                setUiPosterSubtitle(ctx, DEFAULT_POSTER_SUBTITLE)
                setCustomBannerThumbnailUrl(ctx, "")
                navigate("posters")
            }.apply { layoutParams = LinearLayout.LayoutParams(0, dp(ctx, 44), 0.7f) })
            p.addView(btnRow)

            section(p, "Catalog Artwork Source")
            nav(p, "Poster provider", getPosterProvider(ctx)) {
                choose("Poster provider", POSTER_PROVIDERS, getPosterProvider(ctx)) { setPosterProvider(ctx, it) }
            }
            section(p, "Poster Image Quality")
            POSTER_QUALITIES.forEach { quality ->
                val detail = when (quality) {
                    "Low (w342)" -> "Smaller posters for slower connections."
                    "Medium (w500)" -> "Balanced detail and loading time."
                    "High (w780)" -> "Crisp posters for phones & tablets."
                    else -> "Highest resolution poster available."
                }
                radioCard(p, quality, detail, getPosterQuality(ctx) == quality) { setPosterQuality(ctx, quality); navigate("posters") }
            }
            note(p, "Refresh the home page to load updated artwork.")
        }

        private fun homeSections() {
            val p = scrollPage()
            note(p, "Uncheck to hide. Use the arrows to reorder. Refresh the home page after making changes.")
            val sections = getOrderedHomeSections(ctx)
            sections.forEachIndexed { index, entry ->
                val row = card().apply { setPadding(dp(ctx, 6), dp(ctx, 2), dp(ctx, 6), dp(ctx, 2)) }
                val cb = check(isHomeSectionEnabled(ctx, entry.first), "Show ${entry.second}") { checked ->
                    if (!checked && getHomeSections(ctx).size <= 1) {
                        safeToast(ctx, "Keep at least one home section enabled"); navigate("sections")
                    } else setHomeSectionEnabled(ctx, entry.first, checked)
                }
                row.addView(cb); copyColumn(row, entry.second)
                listOf(-1 to "↑", 1 to "↓").forEach { (delta, symbol) ->
                    row.addView(action(symbol, "Move ${entry.second} ${if (delta < 0) "up" else "down"}") {
                        val ordered = getOrderedHomeSections(ctx).map { it.first }.toMutableList()
                        val from = ordered.indexOf(entry.first); val to = from + delta
                        if (from >= 0 && to in ordered.indices) {
                            java.util.Collections.swap(ordered, from, to); saveHomeSectionOrder(ctx, ordered)
                            navigate("sections")
                        }
                    }.apply {
                        background = ColorDrawable(Color.TRANSPARENT)
                        setPadding(dp(ctx, 8), 0, dp(ctx, 8), 0)
                        minWidth = dp(ctx, 40)
                        isEnabled = index + delta in sections.indices
                        alpha = if (isEnabled) 1f else 0.25f
                    })
                }
                row.setOnClickListener { cb.isChecked = !cb.isChecked }; p.addView(row)
            }
            section(p, "Order within rows")
            toggle(p, "Shuffle titles", "Randomize the titles returned inside each home row", isShuffleHomeCategories(ctx)) { setShuffleHomeCategories(ctx, it) }
            p.addView(action("Reset to Default") {
                prefs(ctx).edit().remove(KEY_HOME_ORDER).remove(KEY_HOME_DISABLED).apply(); navigate("sections")
            })
        }

        private fun speed() {
            val p = scrollPage()
            section(p, "Requests")
            nav(p, "Parallel requests", "${getConcurrency(ctx)} providers at once") {
                choose("Parallel requests", (6..50 step 2).map { it.toString() }, getConcurrency(ctx).toString()) { setConcurrency(ctx, it.toInt()) }
            }
            nav(p, "Request timeout", "${getTimeoutSeconds(ctx)} seconds") {
                choose("Request timeout", (10..60 step 5).map { "$it seconds" }, "${getTimeoutSeconds(ctx)} seconds") {
                    setTimeoutSeconds(ctx, it.substringBefore(' ').toInt())
                }
            }
            toggle(p, "Prioritize fast sources", "Try fast direct/HLS servers before mirror sites", isLowBufferMode(ctx)) { setLowBufferMode(ctx, it) }
            toggle(p, "Disable failing providers", "Automatically turn off sources that fail", isAutoOffDeadServers(ctx)) { setAutoOffDeadServers(ctx, it) }
            section(p, "Sflix Mirror")
            nav(p, "Sflix host", getSflixHost(ctx)) { choose("Sflix host", SFLIX_HOSTS, getSflixHost(ctx)) { setSflixHost(ctx, it) } }
        }

        private fun themes() {
            val p = scrollPage()
            section(p, "Accent color")
            UI_THEMES.forEach { theme ->
                radioCard(p, theme.name, "", getSelectedTheme(ctx).id == theme.id) { setSelectedTheme(ctx, theme.id); navigate("theme") }
            }
        }

        private fun repositories() {
            val p = scrollPage()
            note(p, "Add working Nuvio or Stremio manifest.json stream addons. GitHub .cs3 repo links are blocked so only playable stream sources load.")
            p.addView(action(if (syncing) "Syncing…" else "Sync manifest addons") { syncRepos() }.apply {
                isEnabled = !syncing
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 44)).apply { bottomMargin = dp(ctx, 8) }
            })
            p.addView(action("+ Add manifest.json addon") { addRepository() }.apply {
                isEnabled = !syncing
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 44))
            })
            section(p, "Saved manifest addons")
            val saved = getCs3Repos(ctx)
            if (saved.isEmpty()) {
                note(p, "No custom manifest addons added yet. Built-in MovieFox 1-4 manifests and 26 direct website servers are already active.")
            }
            saved.forEach { repo ->
                val row = card().apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.START }
                val line = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
                line.addView(check(repo.enabled, "Enable ${repo.name}") {
                    repo.enabled = it; saveCs3Repos(ctx, getCs3Repos(ctx)); syncRepos()
                }.apply { isEnabled = !syncing })
                copyColumn(line, repo.name, "MANIFEST • ${repo.serverCount} active")
                row.addView(line)
                row.addView(label(runCatching { URL(repo.repoUrl).host }.getOrDefault(repo.repoUrl), 11f, muted))
                row.addView(action("Remove") {
                    confirm("Remove addon?", "Remove ${repo.name}?", "Remove") {
                        val repos = getCs3Repos(ctx).filterNot { it.id == repo.id }
                        saveCs3Repos(ctx, repos); syncRepos()
                    }
                }.apply { isEnabled = !syncing })
                p.addView(row)
            }
        }

        private fun addRepository() {
            val box = popupBox("Add Nuvio / Stremio Manifest")
            val name = input("Addon Name (optional)")
            val url = input("https://…/manifest.json")
            url.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            box.addView(name); box.addView(url)
            lateinit var popup: AlertDialog
            box.addView(action("Add & fetch") {
                val raw = url.text.toString().trim()
                val parsed = runCatching { URL(raw) }.getOrNull()
                if (parsed == null || parsed.protocol !in listOf("http", "https") || parsed.host.isBlank()) {
                    url.error = "Enter a valid http or https manifest.json URL"
                } else if (isBlockedRepoUrl(raw)) {
                    url.error = "GitHub .cs3 repo URLs are not stream domains — paste a manifest.json URL"
                } else {
                    val repos = getCs3Repos(ctx).toMutableList()
                    if (repos.any { it.repoUrl == raw }) url.error = "This addon is already saved"
                    else {
                        repos.add(Cs3RepoConfig("addon_${System.currentTimeMillis()}", name.text.toString().trim().ifBlank { parsed.host }, raw, "NUVIO"))
                        saveCs3Repos(ctx, repos); popup.dismiss(); syncRepos()
                    }
                }
            })
            box.addView(action("Cancel") { popup.dismiss() })
            popup = presentPopup(box)
            popup.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }

        private fun syncRepos() {
            if (syncing) return
            syncing = true
            if (screen == "repos") navigate("repos")
            scope.launch {
                try {
                    val repos = getCs3Repos(ctx).toMutableList()
                    val fetched = supervisorScope {
                        repos.filter { it.enabled }.map { repo ->
                            async {
                                val list = fetchManifestAddon(repo)
                                repo.serverCount = list.size
                                list
                            }
                        }.awaitAll().flatten()
                    }
                    saveCs3Servers(ctx, fetched)
                    saveCs3Repos(ctx, repos)
                    safeToast(ctx, "Synced ${fetched.size} manifest addons")
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    safeToast(ctx, "Could not sync addons: ${error.message.orEmpty().take(90)}")
                } finally {
                    syncing = false
                    if (dialog.isShowing && screen == "repos") navigate("repos")
                }
            }
        }

        // ONLY shows real Cloudflare-protected websites (HDHub4u, VegaMovies, BollyFlix, etc.) — ZERO GitHub links!
        private fun cloudflare() {
            val p = scrollPage()
            val cfServers = getCfProtectedServers(ctx)
            note(p, "Only websites protected by Cloudflare are listed here (${cfServers.size} sites). Non-CF APIs and GitHub repos are excluded.")
            section(p, "Browser verification")
            toggle(p, "Use Cloudflare cookies", "Reuse browser verification when requesting CF-protected sites", isUseWebViewCf(ctx)) { setUseWebViewCf(ctx, it) }
            p.addView(action("Verify enabled CF sites (${cfServers.count { isServerEnabled(ctx, it.key) }})") {
                val targets = cfServers.filter { isServerEnabled(ctx, it.key) }.ifEmpty { cfServers }
                openCfBypassQueue(ctx, targets) {
                    if (dialog.isShowing && screen == "cloudflare") navigate("cloudflare")
                }
            }.apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 44)).apply { bottomMargin = dp(ctx, 8) } })
            p.addView(action("Sync browser cookies") {
                safeToast(ctx, "Synced ${syncCookiesFromWebView(ctx)} CF cookies"); navigate("cloudflare")
            }.apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 44)) })

            section(p, "Cloudflare-Protected Websites")
            cfServers.forEach { srv ->
                val dom = getEffectiveDomain(ctx, srv)
                val host = runCatching { URL(dom).host }.getOrDefault(dom)
                val verified = isDomainCfVerified(ctx, dom)
                val statusText = if (verified) "$host • ✓ Verified" else "$host • Tap to solve Cloudflare"
                nav(p, srv.name, statusText, if (verified) "✓" else "🛡") {
                    openCfBypassWindow(ctx, srv.name, dom) {
                        if (dialog.isShowing && screen == "cloudflare") navigate("cloudflare")
                    }
                }
            }
            p.addView(action("Clear saved CF cookies") {
                confirm("Clear cookies?", "CF-protected sites may ask you to verify again.", "Clear cookies") { clearAllCfCookies(ctx); navigate("cloudflare") }
            }.apply {
                setTextColor(safeColor("#FCA5A5"))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 44)).apply { topMargin = dp(ctx, 8) }
            })
        }

        private fun health() {
            val p = scrollPage()
            note(p, "Probing automatically tests clone/moved mirror domains and switches to the working domain if a site moved.")
            testAllButton = action(if (testingAll) "Testing mirrors…" else "Test all & auto-fix moved domains") { testAll() }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 44)).apply { bottomMargin = dp(ctx, 8) }
            }
            p.addView(testAllButton)
            nav(p, "Sort by", healthSort) { choose("Sort providers", listOf("Name", "Healthy first", "Fastest"), healthSort) { healthSort = it } }
            val sorted = when (healthSort) {
                "Fastest" -> SERVERS.sortedBy { getServerHealth(it.key)?.latencyMs?.takeIf { ms -> ms >= 0 } ?: Long.MAX_VALUE }
                "Healthy first" -> SERVERS.sortedBy { if (getServerHealth(it.key)?.isHealthy == true) 0 else 1 }
                else -> SERVERS.sortedBy { it.name.lowercase() }
            }
            sorted.forEachIndexed { index, srv ->
                val h = getServerHealth(srv.key)
                val domHost = runCatching { URL(getEffectiveDomain(ctx, srv)).host }.getOrDefault("")
                val row = card()
                copyColumn(
                    row,
                    "${index + 1}  ${srv.name}",
                    if (h == null) "$domHost • Not tested yet" else "${h.status} • ${h.latencyMs} ms • $domHost"
                )
                row.addView(action("TEST", "Test ${srv.name}") {
                    scope.launch { runProbe(srv); if (dialog.isShowing && screen == "health") navigate("health") }
                }.apply { isEnabled = srv.key !in busyProviders })
                p.addView(row)
            }
            p.addView(action("Disable failed providers") {
                val count = disableDeadServers(ctx); safeToast(ctx, "Disabled $count providers"); navigate("health")
            }.apply {
                setTextColor(safeColor("#FCA5A5"))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 44)).apply { topMargin = dp(ctx, 8) }
            })
        }

        private fun logs() {
            val p = scrollPage()
            nav(p, "Show", logFilter) {
                choose("Activity filter", listOf("ALL", "SEARCH", "LOADLINK", "PARSING", "TIMEOUT", "ERROR", "INFO"), logFilter) { logFilter = it }
            }
            val entries = getDiagnosticLogs(logFilter)
            if (entries.isEmpty()) note(p, "No activity yet. Search for a title or test a provider to see results here.")
            else p.addView(label(entries.takeLast(100).reversed().joinToString("\n\n"), 11.5f, muted).apply {
                typeface = Typeface.MONOSPACE; setTextIsSelectable(true)
            })
            p.addView(action("Refresh") { navigate("logs") }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 42)).apply { topMargin = dp(ctx, 8); bottomMargin = dp(ctx, 6) }
            })
            p.addView(action("Copy logs") { copyToClipboard(ctx, "MovieFox activity", entries.joinToString("\n")) }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 42)).apply { bottomMargin = dp(ctx, 6) }
            })
            p.addView(action("Clear logs") { clearDiagnosticLogs(); navigate("logs") }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 42))
            })
        }
    }
}
