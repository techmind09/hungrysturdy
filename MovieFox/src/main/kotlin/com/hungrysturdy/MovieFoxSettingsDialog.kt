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
import android.util.Base64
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
    private const val KEY_UNIFIED_CATALOG_V1 = "mf_unified_catalog_v1"
    private const val KEY_SRV_ORDER = "mf_srv_order_csv"
    private const val KEY_PROVIDER_SORT = "mf_provider_sort"
    private const val KEY_CS3_REPOS = "mf_cs3_repos_json"
    private const val KEY_CS3_SERVERS = "mf_cs3_servers_json"
    private const val KEY_DOMAIN_OVERRIDES = "mf_domain_overrides_json"
    private const val KEY_PURGED_GH_V2 = "mf_purged_github_repos_v2"
    private const val KEY_PURGED_DEAD_V3 = "mf_purged_dead_domains_v3"
    private const val KEY_PURGED_DEAD_V4 = "mf_purged_dead_domains_v4"
    private const val KEY_PURGED_DEAD_V5 = "mf_purged_dead_domains_v5"
    private const val KEY_HOME_CLEAN_V6 = "mf_home_clean_categories_v6"
    private const val KEY_HOME_CLEAN_V7 = "mf_home_clean_categories_v7"
    private const val KEY_CF_COOKIES = "mf_cf_cookies_json"
    private const val KEY_USE_WEBVIEW_CF = "mf_use_webview_cf"
    private const val KEY_SFLIX_HOST = "mf_sflix_host"
    private const val KEY_FLIXTENDED_API_URL = "mf_flixtended_api_url"
    private const val KEY_THEME = "mf_ui_theme"
    private const val KEY_PLAYER = "mf_preferred_player"
    private const val KEY_LINK_STYLE = "mf_link_appearance_style"
    private const val KEY_POSTER_PROVIDER = "mf_poster_provider"
    private const val KEY_POSTER_QUALITY = "mf_poster_quality"
    private const val KEY_TOP_POSTERS = "mf_top_posters_key"
    private const val KEY_RPDB = "mf_rpdb_key"
    private const val KEY_OMDB = "mf_omdb_key"
    private const val KEY_SKIP_SDH = "mf_skip_sdh_subs"
    private const val KEY_SUB_CACHE = "mf_sub_session_cache"
    private const val KEY_Q_4K = "mf_q_4k_1440p"
    private const val KEY_Q_1080 = "mf_q_1080p"
    private const val KEY_Q_720 = "mf_q_720p"
    private const val KEY_Q_480 = "mf_q_480p"
    private const val KEY_HINDI_ONLY = "mf_hindi_providers_only"
    private const val KEY_LOW_BUFFER = "mf_low_buffer_mode"
    private const val KEY_DOWNLOAD_ONLY = "mf_download_only_mode"
    private const val KEY_PREFER_H264 = "mf_prefer_h264_avc"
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
    private const val KEY_SHOW_ALL_AUDIO = "mf_show_all_audio"
    private const val KEY_TITLE_MATCH_AUDIO = "mf_title_match_audio"
    private const val KEY_AUTO_HLS_AUDIO = "mf_auto_hls_audio"
    private const val KEY_HIDE_CAM = "mf_hide_cam_ts"
    private const val KEY_MAX_FILE_SIZE_GB = "mf_max_file_size_gb"
    private const val KEY_LINK_PRESET = "mf_link_preset"
    private const val KEY_TAG_VIDEO_TECH = "mf_tag_video_tech"
    private const val KEY_TAG_AUDIO_TECH = "mf_tag_audio_tech"
    private const val KEY_TAG_LANGUAGES = "mf_tag_languages"
    private const val KEY_TAG_EDITION = "mf_tag_edition"
    private const val KEY_TAG_SERVICE = "mf_tag_service"
    private const val KEY_TAG_FILE_SIZE = "mf_tag_file_size"
    private const val KEY_TAG_SERVER_EMOJI = "mf_tag_server_emoji"
    private const val KEY_HIDE_POSTER_TITLES = "mf_hide_poster_titles"
    private const val KEY_STYLE_ANIME_POSTERS = "mf_style_anime_posters"
    private const val KEY_POSTER_STYLE = "mf_poster_style"
    private const val KEY_CUSTOM_POSTER_TMPL = "mf_custom_poster_tmpl"
    private const val KEY_DEBRID_TOKEN = "mf_debrid_token"
    private const val KEY_WYZIE_API_KEY = "mf_wyzie_api_key"
    private const val KEY_PAUSE_FAILING = "mf_pause_failing_providers"
    private const val KEY_PROVIDER_INSIGHTS = "mf_provider_insights_json"
    private const val KEY_RECENT_SEARCHES = "mf_recent_searches_json"

    const val DEFAULT_POSTER_BADGE = "✦ MOVIEFOX STUDIOS"
    const val DEFAULT_POSTER_TITLE = "MovieFox Studios"
    const val DEFAULT_POSTER_SUBTITLE = "Unified Sources • Rated Posters • Smart Shield"

    private val DEFAULT_POSTER_ICON_B64: String = buildString {
        append("/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAUDBAQEAwUEBAQFBQUGBwwIBwcHBw8LCwkMEQ8SEhEPERETFhwXExQaFRERGCEYGh0d")
        append("Hx8fExciJCIeJBweHx7/2wBDAQUFBQcGBw4ICA4eFBEUHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4eHh4e")
        append("Hh4eHh4eHh7/wAARCADwAPADASIAAhEBAxEB/8QAHAABAAEFAQEAAAAAAAAAAAAAAAcDBAUGCAIB/8QARhAAAgEDAgMFBAcFBgQG")
        append("AwAAAQIDAAQRBSEGEjEHE0FRYSIycYEIFCNCkaGxFVJiwdEWM0NygvBTssLhFyQlNGSiRNLx/8QAGQEBAAMBAQAAAAAAAAAAAAAA")
        append("AAECAwQF/8QAJhEAAgICAgICAgIDAAAAAAAAAAECEQMhEjEEQSJREzIUQiMzof/aAAwDAQACEQMRAD8A7LpSlAKUpQClKUApSlAK")
        append("UpQClKUApSlAKVT76LvRF3id4wLBc7kDqceW4qpQClKUApSlAKUpQClKUApSlAKUpQClKUApSlAKUpQClKUApSlAKUpQClKUArFc")
        append("Xa9p3DHDl9r2rTdzZWURllYDJwOgA8SSQAPMiq2u6xpWhadJqOsaha6fZxkB5riUIgJOAMnxJ6CoF+lRxzo2tdm0GmcOa9p16l1q")
        append("MaXwt7lWZI1R3AYZyAWVfDfFAbX9GrWL/jHTNf431kA3t/qRtolxtBbRKDHEvoC7ZPi2Sal6uQuxLtr0Ls97P7zR7nTNRv7830lx")
        append("BHEFSMqyJ7zk7e0p6AnFZLTPpN8T3Oos0/DujRWbNhEEkvMo9X8fjy0B1XSoe07t20trZZNS0DUoW+8bRkuB8QPZY/hWQ1Pt47PL")
        append("OFWjvb+8kYZMUNjIGX/NzhQvzNS4tdkJ2SdNKkMTSyMFRAWZj0AHWvSkMoI6Gor4T4j4h7TNSM8FgNH4OhI7xpXVrrUGGCE2JCRd")
        append("M43PTO5qVF2GM1BJ9pSlAKUpQClKUApSlAKUpQClKUApSlAKUpQClKUApVO5kaKCSRY2lKIWCL1bA6D1NY/h3iDSOINLi1PSL+C7")
        append("tZRs6PuD0KsOqsDkFTgggg0BlK1PjjtC4U4OZIdb1IR3UkZkS1hjaWZkBxzci7hcg7nAqnxr2i8McMJLDc6jDcaisZdLGBw8reWc")
        append("e4CdstgfGuNeIdev+I+IOKeJtRdu/upTFGvOWEYGVRFz91QQB86tGLZDkkZnt87Uz2ja3aR2EdzbaBYtm3jlPK07k+1KyjYbeyo3")
        append("wM+dR9xVD3WsyMVzzqrIflj+VWs6KkSKoIUDA+VXt1OdSsIM/wDubYFX82TwNWS+NFb2YojbG/yqtHNLy8ok2HSqlvbd7zDJGK9S")
        append("2UigMBzL4MKrRbszfDfE89iy295mW3/eAyyf1FbzbPpWs26yKYrhPAjcj+YqJ1Ursd/Wq9vJPbv3kErxtjcqcZrRTpUyrh9EoWWn")
        append("3ejX/wBf0DUrrT7jGDLbSmN8fEbMPRhU0dmvbBNiHS+M2jBLLFFqkSYRmOwEyj3CTj2wOXffl61zTpnFGpRjlkm770kAJ+TdfxrL")
        append("W/FEzuOZRGcbnl/XeqT49ovC+md1o6suQcg716zXI/DPahrmgWqR22qSW1tCM93JGJoAOpHId1H+Uipe4a49484it0bSuFbWQPjl")
        append("uphNDBv972sZHj7JNZKVmjxtEtZFKxehWWoW6NNqmpNe3cgHPyR93DH6Im5AzndiT6+FZSrGYpSlAKUpQClKUApSlAKUpQClKUAp")
        append("SlACMjFRB2x9n/AsVrqPFV3dTaFfzkPJNa4Y3UoGAO5bZ3IGNsE9SdialHXdUs9F0m51TUJlhtbaMySOxAwB4fE9APEkVyhx/wAV")
        append("alxfxBJqN+jwQqOW0tS2VgjIB282bYlvHw2Aq+OLk9FMkkkaNq08WmW73BwO+mUZxg8uQN/Xr0rH68otraRIxhZJUcgfeJyT/v1r")
        append("zx8QIooyc/aLkegB/ma9a4Dc2dsyb5bkPyXb8q2yPdGcVqzA6hGEhXGehI+FfFhZBGE2cjc+tZae1EuipcZP2Y5W28Cevy2/Orez")
        append("ia5naNTggHJ8qypmiKUCmMENjJPUVWhkWNiH3jfY48D51WRWs57a4YEoCGO2enWmoxxnUXCOO6lbnU+QNKFlC9hURsxC8y75HiK8")
        append("RWMskBnjQtGqczMB7vxq5QRnvIJHLLGSOZRuVPjjzq+4Pu4Vl5JCGikLRSDH3WGxxSibMPDbOyFwMhfLqKyWj/V2kjWV+7k5sozd")
        append("D4/CvSoLSBkj5meCVlfAyWQHY+vjVMR8/wBvFySxE8xVRuP6fCqS6LRZtEWlBNPml35gSylT7KjHTFShwRxXrXZ21ity8mr8LajH")
        append("3trJEeYZO7iLOSJFIYNETvjI86ifTdSl0+aETP3lpPspP3CR0z5fGs7Lq+p2Wg6jYWDxXem3i8z2lypdYJR0mhwco48cdfKs060d")
        append("Eo8laOwtG1Kx1bTYNR066iurWdOeKWM5Vh/XwI6g7GryoX+ixqKXmi61Eh5THcxu8YPshmQ5YD15c1NFXRg1ToUpShApSlAKUpQC")
        append("lKUApSlAKUpQClKE4GTQEUdtGt2y8TaJoOpiL9jRwz6tqKyHaYQI7RRN/AXUk+ZVR0Jrnm7urmaU3F9O015cyGWaRurOx5mPwycA")
        append("eAAHhUhfSOvLPUu0RYbW4guEtLJILsK3NySB3buyPPDKx8thUSRXn12/adP7lPZjOfe8Cf13rqxKlZhldujFcVYudTMLH2TGFz67")
        append("mq1oGuLSAIdmwM/uuOn6EfOrJGNxfzTvsME5Phnb9P1qpw9dpbQ3UUzAFjzQ5PiR0HxqH2SujPadFFDpJhmIAfzHT0rH2VtHaaqU")
        append("LNiRMJzeOP8Af6V4+tSTOhdtiB4bfGshJDHdobWTZwOZG8au0Vi2WNyY+5ktpNmRiUOKxlzEygNjIxWQkjaOQrIDzDY5qrHAJrdg")
        append("AOYHasmrLJ0YRGZZUZTv0+NfdKj+r3s6Akodx6DNVxBiYIw67dKqRRsLx2YYJTeqUaIvY8Ad6pXBO5Pn978cZ+IrHzPJperCSI+w")
        append("55ivgc7EVe2JzM8TYKlifyFU9ZtTJaROp9qNuTP5D9KrVk9GxywxS6LzxgGJhzqCOm/T9auNBdJ4TbFyjjPK3U/A56jyrF6NdsNF")
        append("mgl9yMn2v3c5/LI+VeU76ArLGSrKc5qsofZrHI07RNf0XJJbLjPX9OdCi3FlFMw8OeNyCR8RID/3BrogVx/wTxVcadqsWpWEkdtq")
        append("cSGMlkDCWMkFkOeqkgdMEdQQamjQe2nSXZLbiHT7rTZWYJHNbo1zDIxOAPZHOrE+BU/GqrWickb+UeiWKVjdFu76+EtxcWTWcBbE")
        append("Ecu0pUfecdFz4L1AxnBOBkqsZClKUApSlAKUpQClKUApSlAfG3FaN2g6F2ganaSW3CvF9hpkc2Vk+saeWlVSNwkqt7PoeUkedb1S")
        append("gOR+17sv1bhDg621S91eG6Mt8tvJbW0bBAjI5BLseZiWUZ6DfxqOkxDImd9+mcZ22rqX6Tk0LcFWVg+GkuNQVlXO+I0dmPw6D5iu")
        append("XlUTzrKMkN7voP61vCTfZlNV0Y22i5HdN8AhvLm/7VjbmEsXQEqQTg56HNZp8Ga4I+7IE/LNY28TFy2/Xek1qyUVbF3eFBJgSKcN")
        append("5H1FZuQ4khmHVOv41gLU8snITs/T41nZAyDvWGY1VVYD1DE/lirqVxKNUz1dgXOUwFnQ4A/eqnp2Cp8yAarXyHvIJk6Oo36e0P8A")
        append("tivtlylAw6+63xBINKDLDVY+7uIpQPZJwa9XwAVMdTv8qu9Ri72E48N6x4y0srMMxp7Of1rOaovDY08H6w2QfH+Qq7mTNnMpB3PO")
        append("PTG9WkUghR5PADJ8+u9Xsx+yUE55l39apHsmXRX1CJ7dbh4V5TLGki+RB6/zr1YPFc25j9oYQbE74PqPLcfhVHVbvu1sFY7NBjm+")
        append("B2rxAZYeSa3HNHzcsir90N4nyGQN6TNYdkp9knAXB/GnPBeajq1lqtoOeSCGVOSaPOBIpKEjBwGG+CQehqeuEOAuHOF5TcadaPJd")
        append("kcv1m5kMsoX91SdkHooGa5q7PtTvuHO0bSJR3sDpfpaXcLjlPJIwjdWU9COZWwf3RXXw6Vn2Q1R9AA6ClKVJApSlAKUpQChpSgFK")
        append("s7mf6jGzyZaLOx/d9Kr2lxFdQJPA4eNxkEVAKtKUqQKx2u6lJpdqLldOvr9ebDraRiR0GCeblyCw8MLk79KyNMDyoCCeOtN4v7Rb")
        append("oS2Oh3FhAiGCBr5WhEcbMCztzAEsQq7KD0Az41BfDuj393oF/qsZRotLkhW6BHKQJWZVIHkGABHrXdJA+dc19s2iScBT8QSWVvE2")
        append("i8XPCiCNgGtbpJRM2VJyVYd4cjoTg42qylsq0QlF7S3rf/KH/LVjqoVZ1335iuAMnFXllZXENrf3Zh5bWSfkjbnzzOhPNt8CN/Qj")
        append("wq21SSG1mJmflQQ8wz5k7n5AD8a2bXFlUnyqi151E8ZKSqi+PIfDw/StmtJ7a609oVuI2mkl71YmBRgAnLjcb7rnbPvVhJdQ0a1h")
        append("slluHnnjzI4t+RkViQcFub2jjbbpit1h4u4dueCbHRnubNINPwEFxYBJpASSwLLI3NuSdx4VzKe0dTxVF0WNxaSLaLAzc7Qqkkb/")
        append("AL6FQQSPA4yD6rVnHypMwAOJfbG22dgf5GpL0XhGPiXgSy1TQYp49V00GGa1lKsbmPcr3ZBJGRylc9SCMDrWhXemzyXGIEbJJZRj")
        append("lZSMgjB8txj410Y5prfo5suNp/H2erW27y3ZzjDbCsW8EdtpwaRo0VjzBpGC8+Tsd/PrWxzqbey5bmKayTkLPLIhjVIxkFgzDfOM")
        append("DGTv6VbyWfD1hI15q2qJYXkq5gt+5a7uGU+JCcxDHb2SwIGBgb0zSilaJ8fHLk09GpJParq6JatJPCShJSJzkkjONuhOfxq7vZoF")
        append("5I4llRY1KcrxsuME7b+mK+za/pJumktmnuHdVCO0CqxxzYHL3hx1z1J9KxN9qcF403cykmRgwCqRtgZGfiOv4VzYpPlbOnPBKDov")
        append("TLFdxiOZsJ3YAY/dPMwBr7bXM+mXJguVDKQVOfdkQ7FT6GrDTPtfrUbdCigfPNb12QcJW3aDf3vD13ey2N9HaG4gkZOdSyMFIZdi")
        append("NmG4IOw67iuidVs5Yt2btbmHjfUOC9b0+MR6kt/b6ZqkRAzIYSkiT56nMStk/wAOPu11CDgZNc08I9jvahwTxNBqegapw9c93lO8")
        append("mZwChI5lZSmcED7pBHganOK04rv0gTUr+x02MDNwunh3kkPkskgHIPPCk+RFY0XZsgNKo2dtFaW0dvAvJFGoVRknAHqdzVagFKUo")
        append("BSlKAUpSgKdzDHcW7wTIHjdSrKfEGo6guNQ4C1s2993k/D13J9lcHfuGJ2DHwP69RvtUk1RvLaC7tpLa5hjmhkXleORQysPIigPc")
        append("E0c8KTQyLJG45lZTkEeYr3Wnrp+qcKMz6NG+o6QW5nsi32sAP/CJ6geR3+NbJpmp2eoQrJbyg5GSp2ZfQjwNAXlKUoChewyTw8kV")
        append("zLbtnIeMKT+BBGKjbirsesOJ9SOpa9xPxBf3CD7BXkjWOH0VEQADOMgYJ8TUoUNAczdrGg2/1VoLqODS1tEENxDGo5bcgExzJj/D")
        append("Yc2CQNwQdwa1Lsp7Pbji2x/bc12tvBA4NsXjyZZVKlWKHbusY2z7XToCT012jcHW/FektGHSG9jGYZGXKP493KBu0ZOCR5gEbio5")
        append("4N4Z17gzXja6rP3ttqMcrJicSKkiMGCrgDChGYDIBwo8qym3FNL2duNwy1y7X/TVO0vhHU70JeaTd6hpV3JaCy1azhV+7vYwSV7t")
        append("lUqVBZtjjII+dp2V9mGmWjtqmu8Pa3LcQP8A+XjaMPE6MhUho2AB6539MdKmaPV0cSfVfbjjKq1w+RECT4H7+M78uw8SN6pzcRWF")
        append("hp9/eardRxw2UoR51jPLJzAFOQDJZjnGBk5B8KzTlxotJQ5WWfAPDFvwjdXljp5k/Zd0xmgiccxgY+8isdwniFOcHODWF494K7vV")
        append("14k0a2jllSUTT2rKOWUjOfmRkHzz571aL258IrLIkWna/MEYqWSzXlyP9debnt54ShUGTTNeXP71sg/66LmnZXnBmbj4c03iG2t9")
        append("XaaWArbmKzhiQJ9TBOSSrZzKMkZYez1A6Go27VuziK2h0yfgZ49MvNOdzKVZ4ZZOfH2olx7T9cktk5OPKtg/8duBVLPFpurozdcW")
        append("6DP/AN6pnt44R2xZazjy7pP/AN6lKRPPHVWaj2YcB6Dpt3HrOtzXUl/aSpLZwW84eSVxnP2UYJ3OMZP9ajPi6X9ocXa5cW1uR3t1")
        append("LMsSFSI0B3AI2wAAM9CRXQmncY6R2jRXmhaDruoaPdSQkvDJbKrSRj3irDO245gDnHhjNRvxxwrbcHaVPZ2SG4kZBYQyRRhue4lA")
        append("LGVzjlxGRjAwuTjFWU2pWxHFHJGr0RnpWSbjyYKufDJzjfw610n2F6fFddqcfEdko+p3PCVpKSo2WZiIXVv4ua3c177BOyBbPTot")
        append("W4it43SdO8+qSxZE5ZSoMiuuyKD7KdcnmbBwBJ3C/Bv9kWmt+GZreLTZ5+9a1uYi7RAndY5AQ3LuSFbmwScEDauhys4XFR6NxFKL")
        append("0pVQKUpQClKUApSlAKUpQClKUAqwvNLt55DOgMFx1EsezZ9fP51f0oDVrnW7vRNQEetmIWsp5YbgNgE+o8DWdGo2/MmXBV1DK43U")
        append("j41jOLOFtO4ktWgvmmXPusje6cdcVpMHBPEfC8D/ALK1E6panJ7hl5WX1Az+lXiotdlW2iVEdXUMrBlO4INfaj7sr1TVr26v7W6t")
        append("ZIYLcjm71SDznoBn0GT8qkGqyVOiU7FQ19JXXG0W84JaBXlln1d4mhRC7SRNEUkUKPeOHG3jUy1o/GurdnmgcR2eucU6jY22q2sD")
        append("rZm4kZ3hjc+0yRjPLkjBbGTjGaqyU6do1tbG/wBXtbaCGWA6fNEJBJGC1uqk8yhVOO9zno2FUYBUmtR+kVH+zeHdICySviWZ/bfJ")
        append("LCMKDjoPeOwAAya2TRe1fs9ueJn0rSeKLe6tbotKh7p40tXyMoWZRlWLEg/dOQTgita+lk3JomgqCAXuZlPyVT/KskmpHVJ3CznR")
        append("7eCG2S4mednlldRHGwUAKFySTnqW6Y8Ote4LOO85xbLcLMqNIqSMG5lUEkg4Hka+6kOWxtWx1ll/RKzel6y+p6vw3aLbLCun2y2H")
        append("MHLGVWd+ZiT0z3hwOgAraJys1ldxX3FeYvcUHqAM1Uq6KSNl7JrpbLtK4fuZJe5iS7+1fyjMbhvyzXYnB/Cmjm2t9dvtFt21e6UT")
        append("yS3EYkljLbhct7pA5RtjpXG3Zo0UfaNw280DTxrqkDNGqcxfDdAPE+ld16HqMOp2C3MUc0JyUeKZQskbg4KsASAR8TVJRXIvGT40")
        append("X4GKUpQClKUApSlAKUpQClKUApSlAKUpQClKUApSlAfAADkAV9pWK4g1qHSo0XkM1zMD3MCnBbHUk9FUbZY+Y6k4o3QSvRlSdq4M")
        append("7buN7yTtB1ePTbkvyX1ws7SrzZZZCiqM/dCqAK6J7ZO0zjXgrhyLWLKw0CcvcKkkDLNIY4yCS+crzYwM7DY1x7xNd2ut3D6zb5S8")
        append("ly99CR7zk7yr5g5yR1FV5JlnFx7L/h7WdQ1XW44ZUjZyjlTFFh/d3GRvgjORW7cV8Ua3q/D+k6Jq7m4j06SR4JpM97gqBysT72PA")
        append("9dsHNaX2RB/7e2TKNljlLegKEfqRUhdpkcapYMqAO7yFiPHCr/Wqyfyo64w5eO2/Rpk6R3NtHB9ZgikjdmxK3KGVgOhx1yKueGha")
        append("6XrcOoX13btBbK0oWF+8aRwPYQAeJbl3OwAJ8KxN7/fjH7oqiM83WtEtHDZ6iyMAnJAAJqqPGqSdTVUCtYopI3XsLe3i7WeHpLkA")
        append("r37hM/8AEMT8v5111o062PEstn3PJFqMX1iNx0MyAK4PqU5D68reVcU8ETPbcaaJcopYw38MmB1IVsn8ga7LvZJJNMh1DT5FaW1d")
        append("bmHf2ZVA3XPkyMw+JFYZdTR0Yo8sbN0pXiCRJYUljPMrqGU+YO4r3VjMUpSgFKUoBSlMigFKUoBSlKAUpXzmHnQH2lWM+saVb3At")
        append("59SsopieURvcIrE+WCc1iuIOMdJ0mQQAS31wW5TFa8rFPViSFX5nPpQGx0JrUJOMbpnJt+H7pocAo8kqjn28AvNt8TWC4g4h4nvL")
        append("OWOO1XT7ZgVkMaky8pG+HJHL8QM+WKlKyWn9G96nrFlYOsUsvNO4PJBH7UjY67eA9TgVD3a7xZrGlaNq+rxQD62ltGIFUh0tEJ3d")
        append("unNyk8xx5DwBNZTTdchtLWO3SyVAqhByHYgDA67n55rG31y15dPNIB7W2MZGPKrwwyk6ktEPLGCuL2c28McW6roc09jrbXGpaVe8")
        append("31m3nk7zmLn2nUnxO+RnBz4VrfEvD8VjfLc6XdLNptyTJaS4IwufcbyZehqUO0TgiPR+e+sYefRZD9pEMk2Z8Wyf8MnofunbpjEd")
        append("3dvcaerxktJYysCw8AfA+jDz8enpUvCo7RKyclsw2jzato2pJf6fLHHOmQG2ZSD1BB8DUhXWs3vGVtbR2eiXjXdkryXK26mZQrBR")
        append("kYHN1B2xWkTQyRKGYEofdfGzVsnZZxRdcJ8XQ6lBCtxCUZZ4GOO8X0ODykZyDis5w9+zXHkdcG9MxWoexc8j+ywXcNsR18DVHOB0")
        append("rrLhnjngri+COJ5rSO7mbuzYagiCUsdsAHIcHwKk58qx/FHYpwbq0cp0+3l0O7Zi/PakmMHyMTbY9By+lZLJ9l5eM6uLs5eQ+NVl")
        append("6VIvFPYrxZosfe2D2uuKPejtcpOPURt73+kk1H15a3VheSWd9bTW1zEcSQzIUdfip3FbwkmcmSEo9me7NJ4LbtF4anupEjgTVrcy")
        append("M5woBkA39N66w4CMltZ3ekO/ONNuGt4+Yf4YYhQfhiuJtQwbSQHoQM/iK6e+jprF1qmlQXN5I8k13bt3jucl2jYLzE+OcE/OsvI+")
        append("zfxPaJk4ICQ6Q+nJ3nJYzvbJznJ5AeZBn0VlHyrO1rfC8jx67rVo+QpaC5Tyw8fIcfOM/jWyVMXopJVJilKVJUUpWB4315NC0gzL")
        append("vczN3UC/xYzzH0A3Py86AwvaLxl+x4jZ2B5rpsBpBj7LP6nGTVHsp1jWdS+stqt006P7UKnGYxk7Z/30qPbwPd3oeV2lzk8xO5JO")
        append("7fzqS+znT/qyl1QogTAB6k+daOPGJFm60pSsyRSlYvi3Wbbh7hrUdcvD9hY27zuACS3KMgADcknAx60BpHab2m2vC9+dPjnt4pIw")
        append("O+klRpDkjIVFXqdwSWwBkAZPSHuKO1y+uYHGnahf387j/HkMMC5PiiAZ+H5171js04h1jRYNbv5AeIZlNxdwyS84EjHPJzdAwzjI")
        append("28PAVG+t6JqekXHcajZSWsv3WYey3oCNiKnjYcpR9GA1221LWdQe/wBRuYbiZ2J93AT0UdAKz/APGes8KX7WF9Dc6hpLEEqpLtDt")
        append("70WT0818cbb9bNN1BIwSNx1x6V9ZQRg1olTtGblemdJaXrtxHYwNZzRTWzDnQ45gwO43FZiLWLe9gMdwxtpSMK2Mrn/fnUN9kGru")
        append("yzaBMVIjUzW372M+2vqMnI+JqV10gFF5pCCRlhgHFavHCe62TDPOHvRi7yNo7ghkVSTnKe6fUeleK2Wz02zjQBlaYeT9PwrxdaHb")
        append("SsWgkaAn7vvL/Wp/Mk6ZX8LltGvHunQxzKpRgVIO+x9PEelRhxrwSbOSe40uMSWzZd7TGeUE7935r/D1Hh5CV7zSbyMMTFzIPvRn")
        append("NYi8sp2XlVs48DsRWqaZmrjpnPPcDTZGyC9lI2HRv8I58vEeHpVrLZ21rfiaCeMxujYTnBKnbb4Yqb5tNjh1m21IwIl9aTrMHZAw")
        append("Yj94ePxG46g1t1jccG6lHDHq9vp1tcydY72CLlLeIWRhyt59QceFc3kuUFSja+zr8fHHL/amct3pPeIQdwMjHnW78C9rXFvC6/V3")
        append("uf2xYkg/V792Zox4hJM8y7eByPSujouBeA7+AsvDGhXKHq8VqmD80rXNf7D+Ar0NLa2Oo6dIx/8AwLo8oz/BJzDHwrj5xfZv+GcX")
        append("8WZTs+7SuD+Np0t4nlsdTjbKWl4VV3/yEHD/AAG/pWxcccGcPcaaa1rrFmrSYxDdxgCeE+av5fwnIPlUKcYfR7v7K1F5wlq8l/cR")
        append("PzfVroLFI2+xSRcKGHXcD45q/wCx7jzj2y15uEOJ9E1C9a3DNNcTgrcW6Z25y20i52Ug5OepqtJfKJaLlJqE0aTxV2Ya7wlxfp0U")
        append("to2q6VPeKIbmKPmVhzbJIp91sY6+yfA+FS/2P2c9pqyQzBe8RJ3kCZ5U5m2UbDoMDoOhqS1ay1azK4WRGGSrDcfI1bafo0NlfSXU")
        append("RPM4wf4h4Z9R51WWWUqRrjxQxp/Zq3anqGqaPq+j6jpN3PbTsksR7vdX5SrcrL0YYLdem+MVf8Kdo2qTW8ra9o4VEx3ctuQhk9O7")
        append("c9fUHFVu0i3D2On3XMA0F0QB5h42B/QVqVtBLcSCOGMu5O/p6k13YIRljtnn5m45GkSbo3G+lahcmF4buzx0kuEXkJ8uZSQD6HFZ")
        append("6z1CyvS4s7uC47s4fu5A3KfI46VHum2KWsKqpLMDzFsfex/Krl4QLhbuJmgu0A5Z4zh8A55SfvL6HI3rKVXSNI47VskCaRIYmkkZ")
        append("URRksxwAKhLirWG4g4qe5Z2jsbaPu4lfoozlmPqcfgAKzXFXF7XinTu9CKpy7ocIx8M77Y9TjON61/RbX6/dc6jmgDAx5BHMf3j/")
        append("AA7befXyrbHCtsxk30jJcPac17qMbuAincKwxyr4Z9aljSraO3tEWNSMjJJGCfjWD4X0vljWR48J1zjHMf6VtHQVnOVslKhSlKqS")
        append("K0ztDka/vLDh8QCS2kb63esTsI42BjT4vJj5I1bk5CqWJAAGST4VoVtLHqF/davGZCLth3ZkO3dJkJgeAIy3rz5qs3SNMUeUiqyE")
        append("jOeYnrWrcdWFrewx2l5Cs0EqMHRviOh8D5EVuHKAtatxXytMn2i8yHATO+CMk/oKeNJudM28n/Wc7cXaC/D+sSWoYvbyfaQOerKd")
        append("t/UEYP41gZrmKGeOKVghlB7sk+8R1Hx8akvt2DW/D0OoR7SLJ3IOPNlYfo341CHFMwvIFYDaNVZdvPrXRN8XRwxXJWb/AMH3bWXF")
        append("WlXiScnJdIC3ox5SPwNdO83MoOK4W0S+uUmMXfvlkPJk9GG4rt3RLhrzRLG8brPaxSH4sgP86tjlaKTjSLsEg7VVjfI3O9UqYq7i")
        append("mVhkcSuzbGrSeGKY4ljV/j1qpzHxNfPWkY0XnLkjCa1oMV3BmFikq+7ncfD4VEXalBKmipHJGVKTtzKw6ERt1qeRitT7QeGYtb0q")
        append("ZVHJIR7RCBjt0IHiRv8AEEirSbcWjOMqezmW21LUdIuUu9J1G80+fP8AeWs7RMfjykZ+dbjpHbT2iafLC0utJqEcZBZLy3Ru8XxB")
        append("YAN885q0k7OdfupzaWUlndTovOYoi7Py+B5QpIz6/jW7cIfR41e9iS54m1mPSkZQRbWsYmm/1M2FX4DmriklHUjsjye4m/dnfbhw")
        append("xxG6WWsY0HUXcIiTPzQSk9OWTAwfR8ehNSjJBa3TRSvHFMUB7tmUNgEYOD6iontPo8cCRx8tzc63dkjBLXSoD8lT+dSdpGkQ6YgS")
        append("3nuCgGArvzVzSr0dmNP+xVg0+GC4E0JZPNR0q9pSqmjbfZqXaOzN+xrVSQJrtyf9MTY/5qWaxQR93EgQA/jVn2pTFJtGKxmXladu")
        append("RWAY+ygGMkZO/SrbSdUWcLFICHO2SpBz5EHoa9DBHlio87O6ymfDEdDWncX8UGxvXg75I4UPL19qVwM4A67fyrZpWkZCiSGLIOHU")
        append("AkfAHb8awFtwlo8N5LeyC6u7qVizzXExZiT1xgAD5CrxxpO2VlkbRqOlWN/rLJJPF3NuSD3Oebmwc+0fHw2G3xqRtAt10uNXjiNz")
        append("Em72wOWIzuUPnjPsnY9BivCRx2yssQYAjoWJx8M15WcxyB1YAjxPnTInLonHSWyUNPmt7mzhuLVg0EiBo2AwCpG1XFajwLqKcrWJ")
        append("MnLIzyxFt1U9XQfPLAeRPlW3VzktUKUpQgwHG9zNFoxtbfHe3jiDJ6Ih/vG+Sc2PUisLa8nshAFUDAA6AeAr7rl2l/xDOyOzx2K/")
        append("VgPu94cNIR5kDkX8R51a2MoEjRMQCKynvo6sKpGRY4BrR+JiV4jljPR7eN1Pngsrf9P41ucjkLg5rVOMY1W8srkg780JPkTuPlkV")
        append("fxdTI8pf4yL+3hS/Z6z7nkvID+bD+dQT3YkhMbH3l5a6D7Y4frHZzqKjfDRMPlItc/j2WIPhW+ZfI5MP6mG06NxqcUeCCr4P867R")
        append("7L70ah2b8P3Ix/7FIm/zR5jP/LXJUNuo17vMD2oi3zxium/o/wAxl7MbOM79zc3MY+HeE/8AVTF3RXKvjZvdKUroOY+Yr5XqvjD2")
        append("TihZSPoORQnG/kc1SVipINVRQi9mutqeocNQPHp+lWMlrI5bMitC/OerOUBEh9Tg+deIuNtdliZDJaQyHp3cGyj/AFE5rYriJLiF")
        append("4pVDI4wQa0rWNLa0kkEWTy+0PVaqsGNu6Nv5GRqrPv8Aazii3uhcnVGuRCS31eSNFjl290lVBHoQdjipX0TUoNW0q21CDZJkDYz7")
        append("p8RUK4duXkRWdiAoY4GT5nyrOcFcRf2cYaZdM11A74RIhzOviCqDJ6EAj061zeThSpxR1+LlcrUmSyXFY7UtXgtH7lQZ7j/hRkZA")
        append("xnLHoo+PXwBrFXeq3l6pS2R7CEkAyNgzMPHAGQnx3PXYVbwxRxKwjQLzMXY9SzHqSepPqd6pj8dvcicvlKOolBrea7vY9Q1SWOe5")
        append("jUrEqL9nBnqEzvk7ZY7nHgNqwN2GttZukUcgDJNGP4SoBI/1K1bRWH4nhIihvVRW7puSXzCMRuPg2NvImu6NR0jznJydsylvIJoU")
        append("kBzzDNeztWN0GT7J4GDBlORny/8A7Vzqt0tnYyTt4DYE+NKFllfXY+sC3jOZW/BR5mijbA6VjdKifvGln5TKTzSEeJPQZ9Bt8qyh")
        append("OBuaNG6lZcadMsHO7MymArcoQehQ5P5ZB9CalaJldFZSCpGQR4iohtJlW8i50zGx5JFP3lOxH4GpK4Rdm4ftI3cO8KmBmHjyEr+g")
        append("FcuWPGRrdxMtSlKoQR9BEY4URuUucs5XoWJLMfmSatbpu4vY5uitsf0/pV7IcN8Ks9WjEliSOq1EY7s6pSrovVYFeasXxREZtIJQ")
        append("DmRw+/l0/pX3SbsSwoWOMnlbPgaq6yf/AEyfO4K4/Or44OMymafKBGHaN9r2dauzLgi2D48iHWud7kctxIvrXRXHof8AsFxEhGy2")
        append("rsufI4b8jmud78YvZfjWmftHNg6Ktuc6kjfw4/8ArXRX0dXJ4GuYif7vUpsemVRv51zjZtm9iPrj8q6K+jm2eFNRX/55P4xp/Sq4")
        append("v2LZv0JKpQ9aV0nEhSlKA8Omdx1rzGxBwxqrVORd8igKlWuo2yzxZwCy9KrxnIwa9midA0XULNrW6IijyMq6LnGwO4FbFoMFlLbL")
        append("cW4GW35lOK8cQWpKrMvVKsdEvxaagIW/ubk4zjZJP6H9fjV+0Ws2hVI2LZx419pkUqhUVTuI0mgkhkUMkilWB6EHY1UrxKwVCT0o")
        append("iUaFplvHZTyw2zTwmM8gZJ3IdT0bDEgHbHxFZS8lmuFhhu5EkKkN5Bsb9PPocV90Gw+tanLfkMIgBGuRgMAxOR8ScD0HrWZ1ixim")
        append("s3bdJE9pHXYqfD/fqauS9lnY8qxHGM53r0zeNY+wmZpGV+VZFPK6g7A4yD8COmavD1qaNE6R8bJreuze4dhexMwKyck4/wAxHI/5")
        append("oD/qrRicDJ2r1w3xQmi62lwUaSyYGO45RllU4w4HjykZI64zjfass0LWi2OXZNNK8RSJJGrxurqwBDKcgg9CK91xmp//2Q==")
    }

    const val CF_BYPASS_UA =
        "Mozilla/5.0 (Linux; Android 15; Infinix X6851) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36"

    val PLAYER_OPTIONS = listOf(
        "Default (ExoPlayer)",
        "MX Player",
        "MX Player Pro",
        "VLC Player"
    )

    val LINK_PRESET_OPTIONS = listOf(
        "Detailed",
        "Original",
        "Phone",
        "TV"
    )

    val LINK_STYLE_OPTIONS = listOf(
        "Neon Emoji",
        "Cinema Card",
        "Compact Emoji",
        "Classic",
        "Emoji",
        "Enhanced",
        "Multi-Line",
        "Boxed",
        "Sleek",
        "Standard"
    )

    val POSTER_STYLE_OPTIONS = listOf(
        "Original",
        "Ratings bar",
        "Rating boxes",
        "Critics",
        "Year, genre and score",
        "Age rating",
        "Custom"
    )

    val POSTER_PROVIDERS = listOf(
        "TOP Posters",
        "RPDB",
        "OMDb",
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
        ThemePalette("obsidian", "Obsidian Black", "#A78BFA", "#03050A", "#0A0F18", "#020307"),
        ThemePalette("purple", "Indigo Neon", "#6C63FF", "#12102B", "#241A52", "#0C1526"),
        ThemePalette("blue", "Cyber Sapphire", "#3B82F6", "#081529", "#10284A", "#071A2E"),
        ThemePalette("emerald", "Emerald Matrix", "#10B981", "#071F1B", "#0D3329", "#081E24"),
        ThemePalette("crimson", "Crimson Velvet", "#F43F5E", "#240A14", "#381122", "#170C21"),
        ThemePalette("amber", "Royal Gold", "#F59E0B", "#211607", "#33200B", "#181322"),
        ThemePalette("violet", "Amethyst Noir", "#A855F7", "#190B2B", "#2D124B", "#0E0D1F")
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
        val tag: String,
        val probeUrl: String = "",
        val defaultOn: Boolean = true,
        val note: String = ""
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

    data class DiagnosticSummary(
        val total: Int,
        val linksReturned: Int,
        val zeroLinkRuns: Int,
        val parsingErrors: Int,
        val timeouts: Int,
        val cfErrors: Int,
        val topIssues: List<Pair<String, Int>>
    )

    data class ProviderInsightStat(
        val key: String,
        val tries: Int = 0,
        val hits: Int = 0,
        val totalLinks: Int = 0,
        val firstLinkMs: Long = -1L,
        val timeouts: Int = 0,
        val consecutiveFails: Int = 0,
        val lastUsedMs: Long = 0L
    ) {
        val hitRatePct: Int get() = if (tries <= 0) 0 else ((hits * 100) / tries).coerceIn(0, 100)
        val avgLinks: Int get() = if (hits <= 0) 0 else (totalLinks / hits).coerceAtLeast(1)
    }

    data class RecentSearchStat(
        val title: String,
        val totalLinks: Int,
        val firstLinkMs: Long,
        val totalMs: Long,
        val providersAsked: Int,
        val timedOutCount: Int,
        val topServers: String,
        val timestampMs: Long
    )

    private val providerInsightMap = ConcurrentHashMap<String, ProviderInsightStat>()
    private val recentLinkSearches = CopyOnWriteArrayList<RecentSearchStat>()
    @Volatile private var insightsLoaded = false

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
    private var defaultIconBitmap: Bitmap? = null

    private fun getDefaultPosterIconBitmap(): Bitmap? {
        defaultIconBitmap?.let { return it }
        return runCatching {
            val bytes = Base64.decode(DEFAULT_POSTER_ICON_B64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.also { defaultIconBitmap = it }
        }.getOrNull()
    }
    @Volatile
    private var cs3Loaded = false

    private const val KEY_AUTO_MIRRORS = "mf_auto_mirrors_v1"
    private const val KEY_MIRROR_STATE = "mf_mirror_state_v1"
    private const val KEY_PINNED_DOMAINS = "mf_pinned_domains_v1"
    private const val KEY_DISCOVERED_DOMAINS = "mf_discovered_domains_v1"
    private val activeMirrorCache = ConcurrentHashMap<String, String>()
    private val discoveredMirrorCache = ConcurrentHashMap<String, String>()
    private val pinnedMirrorKeys = ConcurrentHashMap.newKeySet<String>()
    private val mirrorRouter = MovieFoxMirrorRouter()
    private val registryMutex = kotlinx.coroutines.sync.Mutex()
    private val mirrorScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val automaticRefreshRunning = AtomicBoolean(false)
    @Volatile private var registryCheckedAt = 0L
    private val autoWebsiteKeys = setOf("hdhub4u", "4khdhub", "vegamovies", "bollyflix", "themoviesflix", "prmovies",
        "moviesdrive", "movies4u", "uhdmovies", "moviesmod", "play4u", "hindidrama", "dramaverse", "katdrama",
        "animeworld", "animesalt", "toonstream", "cinevood", "hindmoviez", "skymovies", "mlsbd", "zinkmovies", "zeefliz4k", "fibwatch",
        "zdkserials", "ringz", "kmmovies", "multimovies", "cinetv", "desiserials",
        "movy", "movielinkbd", "movieslinkbd", "hicine", "filmseli", "hdmoviestime",
        "kdhindidubbed", "kdramasmaza", "yodesitv", "sonyliv", "hotstarmirror")

    fun isAutoMirrors(ctx: Context?): Boolean {
        val c = ctx ?: appContext ?: return true
        return prefs(c).getBoolean(KEY_AUTO_MIRRORS, true)
    }
    fun isDomainPinned(key: String): Boolean = key.lowercase() in pinnedMirrorKeys
    private fun startAutomaticMirrorRefresh() {
        if (!isAutoMirrors(appContext) || !automaticRefreshRunning.compareAndSet(false, true)) return
        mirrorScope.launch {
            try {
                refreshMirrorRegistry()
                val slots = kotlinx.coroutines.sync.Semaphore(4)
                supervisorScope { SERVERS.filter { it.key in autoWebsiteKeys && !isDomainPinned(it.key) &&
                    (appContext?.let { ctx -> isServerEnabled(ctx, it.key) } ?: true) }.map { srv -> async {
                    slots.acquire()
                    try { if (isAutoMirrors(appContext)) checkWebsiteMirrors(srv) } finally { slots.release() }
                } }.awaitAll() }
            } finally { automaticRefreshRunning.set(false) }
        }
    }
    @Synchronized private fun saveMirrorState(ctx: Context?) {
        val c = ctx ?: appContext ?: return
        val states = JSONObject()
        autoWebsiteKeys.forEach { key ->
            val check = mirrorRouter.state(key)
            states.put(key, JSONObject().put("active", activeMirrorCache[key].orEmpty()).put("status", check?.status.orEmpty())
                .put("checked", check?.checkedAt ?: 0L).put("verified", check?.url.orEmpty()).put("latency", check?.latency ?: 0L).put("code", check?.code ?: 0))
        }
        val discovered = JSONObject(); discoveredMirrorCache.forEach { (k, v) -> discovered.put(k, v) }
        val overrides = JSONObject(); domainOverrideCache.forEach { (k, v) -> overrides.put(k, v) }
        prefs(c).edit().putString(KEY_MIRROR_STATE, states.toString()).putString(KEY_DISCOVERED_DOMAINS, discovered.toString())
            .putString(KEY_DOMAIN_OVERRIDES, overrides.toString()).putStringSet(KEY_PINNED_DOMAINS, pinnedMirrorKeys.toSet()).apply()
    }
    private fun loadMirrorState(p: SharedPreferences) {
        pinnedMirrorKeys.clear(); pinnedMirrorKeys.addAll(p.getStringSet(KEY_PINNED_DOMAINS, emptySet()).orEmpty())
        runCatching {
            val states = JSONObject(p.getString(KEY_MIRROR_STATE, "{}").orEmpty())
            states.keys().forEach { key ->
                if (key in autoWebsiteKeys) states.optJSONObject(key)?.let { state ->
                    MovieFoxMirrorPolicy.root(state.optString("active"))?.let { activeMirrorCache[key] = it }
                    if (state.optLong("checked") > 0) mirrorRouter.restore(key, MovieFoxMirrorRouter.Choice(
                        MovieFoxMirrorPolicy.root(state.optString("verified")), state.optString("status"), state.optLong("checked"), state.optLong("latency"), state.optInt("code")))
                }
            }
            val domains = JSONObject(p.getString(KEY_DISCOVERED_DOMAINS, "{}").orEmpty())
            domains.keys().forEach { key -> if (key in autoWebsiteKeys) MovieFoxMirrorPolicy.root(domains.optString(key))?.let { discoveredMirrorCache[key] = it } }
        }
    }
    fun pinDomain(ctx: Context, key: String, url: String) {
        val root = MovieFoxMirrorPolicy.root(url) ?: return
        domainOverrideCache[key.lowercase()] = root
        pinnedMirrorKeys.add(key.lowercase())
        saveMirrorState(ctx)
    }
    fun useAutomaticDomain(ctx: Context, key: String) {
        pinnedMirrorKeys.remove(key.lowercase())
        // Kept for source compatibility with older settings.  Automatic domain
        // recovery is retired and must never be re-enabled by a stale preference.
        prefs(ctx).edit().putBoolean(KEY_AUTO_MIRRORS, false).apply()
        saveMirrorState(ctx)
    }
    fun mirrorStatusLine(key: String): String {
        val state = mirrorRouter.state(key.lowercase()) ?: return "Not checked yet"
        val minutes = ((System.currentTimeMillis() - state.checkedAt).coerceAtLeast(0L) / 60_000L)
        val age = if (minutes == 0L) "just now" else if (minutes < 60) "${minutes}m ago" else "${minutes / 60}h ago"
        return "${state.status} · $age" + if (state.url != null) " · ${state.latency} ms" else ""
    }
    suspend fun refreshMirrorRegistry(force: Boolean = false) = withContext(Dispatchers.IO) {
        if (!isAutoMirrors(appContext)) return@withContext
        registryMutex.lock()
        try {
            if (!force && System.currentTimeMillis() - registryCheckedAt < 6 * 60 * 60 * 1000L) return@withContext
            val sources = listOf("https://raw.githubusercontent.com/Faisal0786/test/main/urls.json", "https://raw.githubusercontent.com/phisher98/Utils/main/domains.json")
            var any = false
            val responses = supervisorScope { sources.map { source -> async {
                try {
                    kotlinx.coroutines.withTimeoutOrNull(5_000L) {
                        val response = com.lagradost.cloudstream3.app.get(source, timeout = 4L)
                        if (response.code == 200) JSONObject(response.text) else null
                    }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
            } }.awaitAll() }
            // The supplied ApiKt registry has priority; fallback supplements missing keys.
            val seen = mutableSetOf<String>()
            for (obj in responses) obj?.keys()?.forEach { rawKey ->
                val key = rawKey.lowercase()
                if (key in autoWebsiteKeys && key !in seen) MovieFoxMirrorPolicy.root(obj.optString(rawKey))?.takeIf { it.startsWith("https://") }?.let {
                    discoveredMirrorCache[key] = it; seen.add(key); any = true
                }
            }
            registryCheckedAt = System.currentTimeMillis() - if (any) 0L else (6 * 60 * 60 * 1000L - 5 * 60 * 1000L)
            saveMirrorState(appContext)
        } finally { registryMutex.unlock() }
    }
    private suspend fun probeWebsite(srv: ServerItem, candidate: String): MovieFoxMirrorRouter.Probe = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        var current = candidate
        val visited = mutableSetOf<String>()
        try {
            repeat(4) {
                kotlinx.coroutines.currentCoroutineContext().let { c -> if (c[kotlinx.coroutines.Job]?.isActive == false) throw kotlinx.coroutines.CancellationException() }
                if (!visited.add(current)) return@withContext MovieFoxMirrorRouter.Probe(candidate, "REDIRECT LOOP")
                val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 3000; readTimeout = 3000; instanceFollowRedirects = false
                    setRequestProperty("User-Agent", CF_BYPASS_UA)
                    getCookieForDomain(appContext, current)?.let { setRequestProperty("Cookie", it) }
                }
                try {
                    val code = conn.responseCode
                    if (code in 300..399) {
                        val target = conn.getHeaderField("Location")?.let { java.net.URI(current).resolve(it).toString() }
                        if (target == null || MovieFoxMirrorPolicy.origin(target) == null || !target.startsWith("https://"))
                            return@withContext MovieFoxMirrorRouter.Probe(candidate, "INVALID REDIRECT", code = code)
                        current = target
                    } else {
                        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.use { input ->
                            val buffer = ByteArray(32768); var size = 0
                            while (size < buffer.size) { val n = input.read(buffer, size, buffer.size - size); if (n < 0) break; size += n }
                            String(buffer, 0, size, Charsets.UTF_8)
                        }.orEmpty()
                        val status = MovieFoxMirrorPolicy.classify(code, body, srv.name)
                        return@withContext MovieFoxMirrorRouter.Probe(MovieFoxMirrorPolicy.origin(current) ?: candidate, status, System.currentTimeMillis() - start, code)
                    }
                } finally { conn.disconnect() }
            }
            MovieFoxMirrorRouter.Probe(candidate, "TOO MANY REDIRECTS")
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) { MovieFoxMirrorRouter.Probe(candidate, if (e is java.net.SocketTimeoutException) "TIMEOUT" else "NETWORK ERROR", System.currentTimeMillis() - start) }
    }
    private suspend fun checkWebsiteMirrors(srv: ServerItem, excluded: Set<String> = emptySet(), force: Boolean = false): ServerHealthInfo {
        refreshMirrorRegistry()
        val choice = mirrorRouter.choose(srv.key, getAllCandidateDomains(appContext, srv.key), excluded, force) { probeWebsite(srv, it) }
        if (choice.url != null && isAutoMirrors(appContext) && !isDomainPinned(srv.key)) updateActiveDomain(appContext, srv.key, choice.url)
        val info = ServerHealthInfo(srv.key, choice.status, choice.url != null, choice.code, choice.latency,
            choice.url ?: "No verified alternate; current domain retained", nowTs())
        serverHealthMap[srv.key] = info
        saveMirrorState(appContext)
        return info
    }
    private fun websiteKeyForRequest(source: String, url: String, forRecovery: Boolean = true): String? {
        if (forRecovery && !isAutoMirrors(appContext)) return null
        val key = SERVERS.firstOrNull { it.key.equals(source, true) || it.name.equals(source, true) }?.key
            ?: if (source == "Master") SERVERS.firstOrNull { srv -> srv.key in autoWebsiteKeys &&
                (getAllCandidateDomains(appContext, srv.key) + srv.probeUrl + srv.mirrorUrls).any { MovieFoxMirrorPolicy.origin(it) == MovieFoxMirrorPolicy.origin(url) } }?.key else null
        if (key == null || key !in autoWebsiteKeys || (forRecovery && isDomainPinned(key))) return null
        val origin = MovieFoxMirrorPolicy.origin(url) ?: return null
        val srv = SERVERS.firstOrNull { it.key == key } ?: return null
        val known = getAllCandidateDomains(appContext, key) + srv.probeUrl + srv.mirrorUrls
        return key.takeIf { known.any { MovieFoxMirrorPolicy.origin(it) == origin } }
    }
    fun automaticRequestUrl(source: String, url: String): String {
        val key = websiteKeyForRequest(source, url, false) ?: return url
        // Only an explicit manual pin may rewrite a request.  Cached automatic
        // mirrors from an older build are ignored so the real URL is restored.
        val active = if (isDomainPinned(key)) domainOverrideCache[key] else null
        if (active == null) return url
        return MovieFoxMirrorPolicy.rewrite(url, url, active) ?: url
    }
    fun canRecoverWebsite(source: String, url: String): Boolean = websiteKeyForRequest(source, url) != null
    suspend fun recoverWebsiteRequest(source: String, failedUrl: String): String? {
        val key = websiteKeyForRequest(source, failedUrl) ?: return null
        val srv = SERVERS.firstOrNull { it.key == key } ?: return null
        checkWebsiteMirrors(srv, setOfNotNull(MovieFoxMirrorPolicy.origin(failedUrl)))
        if (!isAutoMirrors(appContext) || isDomainPinned(key)) return null
        val selected = mirrorRouter.state(key)?.url ?: return null
        return MovieFoxMirrorPolicy.rewrite(failedUrl, failedUrl, selected)?.takeIf { it != failedUrl }
    }

    fun bindContext(ctx: Context?) {
        if (ctx != null) {
            appContext = ctx.applicationContext
            val settings = prefs(ctx.applicationContext)
            if (!settings.getBoolean(KEY_UNIFIED_CATALOG_V1, false)) {
                val edit = settings.edit()
                BASE_SERVERS.asSequence().filter { it.key.startsWith("cs3_", true) }.forEach { server ->
                    edit.putBoolean("$KEY_SRV_PREFIX${server.key.lowercase()}", false)
                }
                edit.putBoolean(KEY_UNIFIED_CATALOG_V1, true).apply()
            }
            startAutomaticMirrorRefresh()
        }
    }

    fun currentContext(): Context? = appContext

    // Individual Sub-Servers (File Hosts & Embed Resolvers) — toggle GDFlix or any host independently!
    val EXTRACTORS = listOf(
        ExtractorItem("cs3ext_akirabox", "Akirabox (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_alions", "Alions (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_allanimeups", "Allanimeups (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_allinonedownloader", "AllinoneDownloader (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_animefever", "Animefever (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_animezia", "Animezia (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_asianload", "Asianload (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_bibiemb", "Bibiemb (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_bulbasaur", "bulbasaur (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_buzzheavier", "Buzzheavier (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_buzzheaviercom", "BuzzheavierCom (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_buzzserver", "BuzzServer (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_bysekoze", "Bysekoze (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_bysesx", "ByseSX (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_cdnstreame", "Cdnstreame (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_cinecloud", "CineCloud (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_comedyshow", "Comedyshow (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_dlions", "dlions (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_do0od", "do0od (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_doodre", "doodre (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_doodytextractor", "DoodYtExtractor (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_driveleech", "Driveleech (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_driveleechnet", "DriveleechNet (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_driveleechpro", "DriveleechPro (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_driveseed", "Driveseed (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_dwish", "dwish (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_embedload", "Embedload (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_embedrise", "Embedrise (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_embedwish", "Embedwish (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_embtaku", "Embtaku (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_fastdlserver", "fastdlserver (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_filelion", "Filelion (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_filelions", "Filelions (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_filemoon", "FileMoon (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_filemoonnl", "FilemoonNl (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_filemoonv2", "FilemoonV2 (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_filesdl", "Filesdl (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_flaswish", "Flaswish (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_flixcloud", "FlixCloud (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_fuckingfast", "FuckingFast (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_fuckingfastco", "FuckingFastCo (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_furher", "furher (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_gdflix", "GDFlix (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_gdflix1", "GdFlix1 (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_gdflix2", "GdFlix2 (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_gdflix3", "GDFlix3 (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_gdflix4", "GDFlix4 (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_gdflix5", "GDFlix5 (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_gdflix6", "GDFlix6 (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_gdflix7", "GDFlix7 (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_gdflix8", "GDFlix8 (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_gdflixapp", "GDFlixApp (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_gdflixnet", "GDFlixNet (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_gdflixonlyapis", "GDFlixOnlyApis (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_gdlink", "GDLink (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_gdmirrorbot", "GDMirrorbot (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_gdshine", "Gdshine (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_gofile", "Gofile (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_graceaddresscommunity", "Graceaddresscommunity (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_hanerix", "Hanerix (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_hblinks", "Hblinks (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_hblinksdad", "HblinksDad (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_hblinkswildcard", "HblinksWildcard (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_hdm2", "HDm2 (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_hdstream4u", "HdStream4u (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_howblogs", "Howblogs (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_hubcdn", "HUBCDN (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_hubcloud", "HubCloud (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_hubcloudapex", "HubCloudApex (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_hubcloudone", "Hubcloudone (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_hubcloudwildcard", "HubCloudWildcard (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_hubdrive", "Hubdrive (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_hubstream", "Hubstream (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_iqsmartgames", "Iqsmartgames (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_iqsmartpro", "IqsmartPro (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_kmcloud", "Kmcloud (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_kmcloudsub", "KmcloudSub (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_krakenfiles", "Krakenfiles (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_kumiuns", "KumiUns (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_kwik", "Kwik (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_kwiksi", "KwikSi (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_linksmod", "Linksmod (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_luluvdo", "Luluvdo (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_m1xdrop", "m1xdrop (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_m4ufree", "M4ufree (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_m4uplay", "M4uplay (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_m4uplaywildcard", "M4uplayWildcard (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_magiclinks", "MagicLinks (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_magiclinkssub", "MagicLinksSub (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_maxfinishseveral", "Maxfinishseveral (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_megaplay", "MegaPlay (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_minochinos", "Minochinos (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_mixdrop", "MixDrop (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_mixdrop21", "mixdrop21 (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_mixdropps", "MixDropPs (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_mixdropsi", "MixDropSi (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_modflix", "Modflix (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_modiplay", "Modiplay (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_molop", "Molop (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_movearnpre", "Movearnpre (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_mp4upload", "Mp4Upload (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_multimovies", "Multimovies (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_multimoviesaio", "MultimoviesAIO (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_multimoviessb", "MultimoviesSB (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_mwish", "Mwish (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_neodrive", "Neodrive (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_netembed", "Netembed (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_ofile", "OFile (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_okruhttp", "OkRuHTTP (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_okrussl", "OkRuSSL (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_otakuhg", "Otakuhg (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_otakuvid", "Otakuvid (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_pahe", "Pahe (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_pixeldra", "Pixeldra (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_pixeldrain", "PixelDrain (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_pixeldraindev", "PixelDrainDev (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_pixelserver", "PixelServer (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_playdrive", "PlayDrive (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_playm4u", "Playm4u (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_playmogo", "Playmogo (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_ppzjyoutube", "PpzjYoutube (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_rapid", "Rapid (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_rapidplayers", "Rapidplayers (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_ridoo", "Ridoo (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_rubyvidhub", "Rubyvidhub (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_sendcm", "SendCm (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_sendnow", "SendNow (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_servertwo", "Servertwo (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_sethniceletter", "Sethniceletter (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_shikshakdaak", "Shikshakdaak (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_skydrop", "SkyDrop (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_skydropsub", "SkyDropSub (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_smoothpre", "smoothpre (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_snolaxstream", "Snolaxstream (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_streameeeeee", "Streameeeeee (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_streamlare", "Streamlare (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_streamruby", "Streamruby (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_streamsb", "StreamSB (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_streamsb8", "StreamSB8 (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_streamtape", "StreamTape (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_streamvid", "Streamvid (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_streamwishextractor", "StreamWishExtractor (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_streamwishhg", "StreamwishHG (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_streamwishto", "StreamwishTO (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_tellygossips", "Tellygossips (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_tvlogy", "Tvlogy (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_uploadever", "Uploadever (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_uqloadsxyz", "UqloadsXyz (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_vcloud", "VCloud (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_vcloudgdirect", "VCloudGDirect (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_vibeplayer", "VibePlayer (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_vidaraa", "Vidaraa (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_videostr", "Videostr (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_vidhidepro6", "VidHidePro6 (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_vidmolyme", "Vidmolyme (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_vidora", "Vidora (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_vidstack", "VidStack (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_vidtube", "Vidtube (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_vidwish", "Vidwish (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_vivibebe", "Vivibebe (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_voe", "Voe (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_wootly", "Wootly (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_xdmoviesextractor", "XdMoviesExtractor (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_yipsu", "Yipsu (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_zencloudextractor", "ZenCloudExtractor (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3ext_zokoanime", "ZokoAnime (CS3)", "Imported host implementation", "CS3", "", true, "Playback test needed; respects parent host-family toggle"),
        ExtractorItem("cs3_hosts", "Imported CS3 sub-servers", "StreamPlay + StreamHubOne extractors", "CS3", "", true, "Original compiled handlers; playback validation required"),
        ExtractorItem("link_wrappers", "Linksmod / Howblogs", "linksmod.* • howblogs.*", "LINKS", "", true, "Resolve nested host links before playback"),
        ExtractorItem("file_hosts", "VikingFile / Buzzheavier / Transfer", "vikingfile • buzzheavier • transfer", "HOST APP", "https://vikingfile.com/", true, "Delegates to installed Cloudstream extractors; host support is required"),
        ExtractorItem("uhd_drive", "UHDMovies Drive & VideoSeed", "driveleech.net/pro • driveseed • video-seed.xyz", "DRIVE"),
        ExtractorItem("hubcloud", "HubCloud / MCloud / ViCloud", "hubcloud.* • mcloud.* • vicloud.*", "FAST", "https://hubcloud.one/", true, "Primary 10Gbps Indian host"),
        ExtractorItem("vcloud", "V-Cloud", "vcloud.lol • vcloud.zip • vcloud.dad", "FAST", "https://vcloud.lol/", true, "VegaMovies & Mirror direct host"),
        ExtractorItem("pixeldrain", "Pixeldrain", "pixeldrain.com • pixeldrain.dev", "FAST", "https://pixeldrain.com/", true, "Direct fast MP4/MKV host"),
        ExtractorItem("fastdl", "FastDL / HubCDN", "fastdl.icu • fastdlserver.* • hubcdn.*", "DIRECT", "https://fastdlserver.cfd/", true, "G-Direct / Worker links"),
        ExtractorItem("gdflix", "GDFlix", "gdflix.cfd • gdflix.dad • gdflix.dev • gdflix.net", "FIX", "https://gdflix.dad/", true, "Built-in direct fallback added • toggle OFF if blocked"),
        ExtractorItem("gdlink", "GDLink", "gdlink.dev • gdlink.cfd", "HOST", "https://gdlink.dev/", true, "Alternate GDrive mirror"),
        ExtractorItem("gamerxyt", "GamerXYT", "gamerxyt.com • hubdrive.*", "HOST", "https://gamerxyt.com/", true, "HubCloud redirector"),
        ExtractorItem("xcloud", "XCloud HLS", "xcloud.tattoo • stream.xcloud1.lol • workers.dev", "HLS", "https://xcloud.tattoo/", true, "DramaVerse HLS worker"),
        ExtractorItem("gdrive", "Google Drive Direct", "drive.google.com • googleusercontent.com", "GDRIVE", "https://drive.google.com/", true, "Direct Google CDN"),
        ExtractorItem("filepress", "FilePress / FileBee", "filebee.xyz • filepress.* • fpgo.*", "HOST", "https://filebee.xyz/", true, "Telegram / Direct mirror"),
        ExtractorItem("vegadrive", "VegaDrive / SkyDrop", "vegadrive.me • skydrop.* • m-drive.*", "HOST", "https://one.vegadrive.me/", true, "TheMoviesFlix & Vega mirror"),
        ExtractorItem("gofile", "GoFile", "gofile.io", "FAST", "https://gofile.io/", true, "Direct file host"),
        ExtractorItem("streamtape", "StreamTape", "streamtape.com/to/net • shavetape • strcloud", "MP4", "https://streamtape.com/", true, "Standard MP4 embed"),
        ExtractorItem("voe", "Voe", "voe.sx • voe.to • voe.co", "HLS", "https://voe.sx/", true, "HLS / MP4 embed"),
        ExtractorItem("buzz_hb_go", "FuckingFast / HBPlay / GoFlix", "fuckingfast.net • hbplay.pages.dev • goflix.sbs", "MIRROR", "https://fuckingfast.net/", true, "Fast secondary mirrors"),
        ExtractorItem("basejwp", "Nitrox / NxStream / VidPrime", "itsnitrox.tech • nxstreamhub • vibuxer • vidprime", "WORKER", "https://itsnitrox.tech/", true, "JWP worker embeds"),
        ExtractorItem("jwp_embeds", "MegaCloud / Lulu / Filemoon / Wish", "megacloud • luluvid • vidara • filemoon • streamwish • vidmoly", "EMBED", "https://filemoon.sx/", true, "Multi-host video embeds")
    )

    val SUB_SERVERS: List<ExtractorItem> get() = EXTRACTORS
    private val subServerHealthMap = ConcurrentHashMap<String, ServerHealthInfo>()

    fun getSubServerHealth(key: String): ServerHealthInfo? = subServerHealthMap[key.lowercase()]

    fun isSubServerEnabled(ctx: Context, key: String): Boolean = isExtractorEnabled(ctx, key)
    fun setSubServerEnabled(ctx: Context, key: String, enabled: Boolean) = setExtractorEnabled(ctx, key, enabled)

    // Source availability depends on the upstream service and saved domain/cookie settings.
    val BASE_SERVERS = listOf(
        ServerItem("cs3_hianime", "HiAnime", "CS3", "", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("cs3_animetosho", "AnimeTosho", "CS3", "", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("cs3_reanime", "Reanime", "CS3", "", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("cs3_animex", "Animex", "CS3", "", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("cs3_kickass", "KickAssAnime", "CS3", "", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("cs3_animepahe", "AnimePahe", "CS3", "", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("cs3_anichi", "Anichi / AllAnime", "CS3", "", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("cs3_anikage", "Anikage", "CS3", "", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("cs3_anilight", "Anilight", "CS3", "", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("cs3_anikoto", "Anikoto", "CS3", "", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("cs3_tokyoinsider", "Tokyo Insider", "CS3", "", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("cs3_anizone", "Anizone", "CS3", "", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("cs3_miruro", "Miruro", "CS3", "", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("cs3_anisuge", "AniSuge", "CS3", "", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("cs3_aniwaves", "AniWaves", "CS3", "", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("cs3_enma", "Enma", "CS3", "", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("cs3_animo", "Animo", "CS3", "", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("cs3_anidap", "Anidap", "CS3", "", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("cs3_anidao", "AniDao", "CS3", "", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("cs3_anichan", "AniChan", "CS3", "", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("cs3_kyren", "Kyren", "CS3", "", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("cs3_anipm", "Ani.pm", "CS3", "", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("cs3_topmovies", "Top Movies", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_rogmovies", "RogMovies", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_multimovies", "Multimovies", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_zshow", "ZShow", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_superstream", "SuperStream", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_vidsrcxyz", "VidSrcXyz", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_hdmovie2", "Hdmovie2", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_vidlink", "VidLink", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_dahmermovies", "DahmerMovies", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_m4uhd", "M4uhd", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_mappletv", "MappleTV", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_subtitleapi", "SubtitleAPI (Subtitles)", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_filmyfiy", "Filmyfiy (Movies Only)", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_2embed", "2Embed", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_dudefilms", "Dudefilms", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_xdmovies", "XDMovies", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_cinefreak", "Cinefreak", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_asiaflix", "Asiaflix", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_vidy", "Vidy", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_atlantic", "Atlantic", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_xpass", "XPass", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_vadapav", "Vadapav", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_lmscript", "LMScript", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_framextv", "FrameX TV (Multi)", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_vidup", "VidUp", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_bingebang", "BingeBang", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_vidstuck", "Vidstuck", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_moviezwap", "MoviezWap", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_extraflix", "ExtraFlix", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_mxplayer", "MX Player", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_cno", "Cno (Multi)", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_movenerds", "MoverNerds (Multi)", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_vidcore", "Vidcore", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_primesrc", "PrimeSrc", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_vidrift", "Vidrift", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_bingr", "Bingr", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_movy", "Movy", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_netmirror_pro", "NetMirror79", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_netmirror", "NetFlix", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_primevideo", "Prime Video Mirror", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_disney_studio", "Disney Studio", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_net27", "NetMirror (Net27)", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_allmovieland", "Allmovieland", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_movieshunt", "MoviesHunt", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_sdmovies", "SDMovies", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_kmmovies", "KMMovies", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_rtally", "Rtally", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_tamiltvtoons", "TamilTvToons", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_onetouchtv", "Onetouchtv", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_anistream", "AniStream", "CS3", "", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("cs3_justanime", "JustAnime", "CS3", "", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("cs3_just4anime", "Just4Anime", "CS3", "", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("cs3_animekizz", "Animekizz", "CS3", "", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("cs3_animevilla", "AnimeVilla", "CS3", "", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("cs3_animedubhindi", "AnimeDubHindi", "CS3", "", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("cs3_wyziesubs", "WYZIESubs", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("cs3_stremiosubs", "StremioSubs", "CS3", "", "#818CF8", false, true, "Movies", "CS3"),
        ServerItem("hindmoviez", "HindMoviez", "MASTER", "https://v3.hindmovie.im/", "#38BDF8", false, true, "Movies", "API", requiresCf = true),
        ServerItem("skymovies", "SkyMovies", "MASTER", "https://new6.skymovieshd.clinic", "#38BDF8", false, true, "Movies", "API", requiresCf = true),
        ServerItem("mlsbd", "Mlsbd", "MASTER", "https://mlsbd.co", "#38BDF8", false, true, "Movies", "API", requiresCf = true),
        ServerItem("zinkmovies", "ZinkMovies", "MASTER", "https://new2.zinkmovies.casa", "#38BDF8", false, true, "Movies", "API", requiresCf = true),
        ServerItem("zeefliz4k", "ZeeFliz4k", "MASTER", "https://zeefliz4k.cfd/", "#38BDF8", false, true, "Movies", "API", requiresCf = true),
        ServerItem("fibwatch", "Fibwatch", "MASTER", "https://fibwatch.art", "#38BDF8", false, true, "Movies", "API", requiresCf = true),
        ServerItem("vidrock", "Vidrock", "MASTER", "https://vidrock.to", "#38BDF8", false, true, "Movies", "API", requiresCf = false),
        ServerItem("peachify", "Peachify", "MASTER", "https://x.eat-peach.sbs", "#38BDF8", false, true, "Movies", "API", requiresCf = false),
        ServerItem("anivortex", "AniVortex", "ANIME/OTT", "https://api.anivortex.in/", "#818CF8", false, true, "Anime", "API", requiresCf = false),
        ServerItem("cinevood", "CineVood", "HI/DUAL", "https://cinevood.net/", "#F97316", false, true, "Movies", "MIRROR", requiresCf = true,
            mirrorUrls = listOf("https://cinevood.college", "https://one.1cinevood.beer")),
        // Fast Manifest Addon Streams (Direct JSON API — No Cloudflare WebView needed)
        ServerItem("mf_3", "HDHub Volecitor", "MANIFEST", "https://hdhub.thevolecitor.qzz.io/eyJ0b3Jib3giOiJ1bnNldCIsInF1YWxpdGllcyI6IjIxNjBwLDEwODBwLDcyMHAsNDgwcCIsInNvcnQiOiJkZXNjIiwiY29udGVudCI6ImxhdGluLGdlcm1hbixwb3J0dWd1ZXNlLGZyZW5jaCxpdGFsaWFuLGFzaWFuIiwiY2F0YWxvZ3MiOiJmZWF0dXJlZCxwb3B1bGFyIn0/manifest.json", "#10B981", false, true, "Movies", "VOL", requiresCf = false),
        ServerItem("mf_4", "FlixNest", "MANIFEST", "https://free.flixnest.app/eNqNUctuwjAQ_BefQXKcQKX8SoVWJt40W9Z25EciqPrvNa9CgUNPlnd2RrMzXwIwRnSJNAPThIBT-UXQzH4GwzEF1DaCwzT7sBNtChkXAvqACLEb0GrRCiXVWq6VWp7Zy544YViOPh6fqRYLcZPqdMIPHwijaN83f5BBO4cMZ_oTTK7jbBC0yZxE22uOxQo6vWWEZjeYIW-vBi9To4n31ify7hG5yj7MX8bxn527sAwF7NID6WSvyb_TFxoQRx_S5W5yMZUWgEwJuCeQrN7qdaMkKSWd_FxV9dzEapa-3le1rGqWq5LznVoii9D7YHU6dtQMz_DBOyzYGPxEBgOw7zSXtTGgpWzP3tIEts4QfQ7dqbRbJ2Lz_QPhgdTs/manifest.json", "#F59E0B", false, true, "Movies", "FLX", requiresCf = false),

        // Indian & Multi-Audio Movie/Series Sites (Updated Live Domains + Clone Mirrors + CF Flag)
        ServerItem(
            "hdhub4u", "HDHub4u", "4K/HI/DUAL", "https://new18.hdhub4u.cl/", "#10B981",
            false, true, "Movies", "⚡ MF", requiresCf = true,
            mirrorUrls = listOf("https://new18.hdhub4u.cl/")
        ),
        ServerItem(
            "4khdhub", "4KHDHub", "4K/HDR", "https://4khdhub.lol/", "#38BDF8",
            false, true, "Movies", "⚡ MF", requiresCf = true,
            mirrorUrls = listOf("https://4khdhub.one/"),
        ),
        ServerItem(
            "castle", "Castle", "HI/MULTI/HD", "https://castleapp.me/", "#A855F7",
            false, true, "Movies", "⚡ MF", requiresCf = false,
            mirrorUrls = listOf("https://castleapp.me/")
        ),
        ServerItem(
            "vegamovies", "VegaMovies", "FSL/PXL", "https://vegamoviee.co.in/", "#FACC15",
            false, true, "Movies", "⚡ MF", requiresCf = true,
            mirrorUrls = listOf("https://vegamoviez.cv/")
        ),
        ServerItem(
            "bollyflix", "BollyFlix", "GDFlix/HI", "https://bollyflix3.asia/", "#F43F5E",
            false, true, "Movies", "⚡ MF", requiresCf = true,
            mirrorUrls = listOf("https://bollymasala.biz/", "https://new1.bollyflix.tours/", "https://bollyflix.frl/", "https://bollyflix.yoga/")
        ),
        ServerItem(
            "themoviesflix", "TheMoviesFlix", "4K/1080p", "https://moviesflixmax.com/", "#22D3EE",
            false, true, "Movies", "⚡ MF", requiresCf = true,
            mirrorUrls = listOf("https://moviesflixpro.co.in/", "https://moviesflixhd.buzz/", "https://themoviesflix.eat/", "https://themoviesflix.xin/", "https://moviesflixmax.com/")
        ),
        ServerItem(
            "prmovies", "Prmovies", "HI/M3U8", "https://prmovies.institute/", "#F59E0B",
            false, true, "Movies", "⚡ MF", requiresCf = true,
            mirrorUrls = listOf("https://prmovies.institute/", "https://prmovies.press/", "https://prmovies.style/", "https://prmovies.mba/")
        ),
        ServerItem(
            "moviesdrive", "MoviesDrive", "DRIVE/HI", "https://new6.moviesdrive.cyou/", "#34D399",
            false, true, "Movies", "⚡ MF", requiresCf = true,
            mirrorUrls = listOf("https://new5.moviesdrive.cyou/", "https://new6.moviesdrive.cyou/")
        ),
        ServerItem(
            "movies4u", "Movies4u", "DUAL/HD", "https://new11.movies4u.garden/", "#FB923C",
            false, true, "Movies", "⚡ MF", requiresCf = true,
            mirrorUrls = listOf("https://new2.movies4u.garden/", "https://movis4u.shop/", "https://movies4u.courses/")
        ),
        ServerItem(
            "uhdmovies", "UHDMovies", "4K/REMUX", "https://uhdmovies.forum/", "#818CF8",
            false, true, "Movies", "⚡ MF", requiresCf = true,
            mirrorUrls = listOf("https://uhdmovies.my/"),
        ),
        ServerItem(
            "moviesmod", "MoviesMod", "1080p/HI", "https://moviesmods.cyou/", "#EC4899",
            false, true, "Movies", "⚡ MF", requiresCf = true,
            mirrorUrls = listOf("https://moviesmods.cyou/", "https://moviesmod.free/")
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
        // FliXtended's dynamic providers are served by a separately deployed
        // FlixQuest API.  Keep the row visible, but require an explicit API URL
        // in Settings so an unavailable placeholder never creates timeouts.
        ServerItem("flixtended", "FliXtended", "FLIX/API", "", "#FBBF24", true, true, "Movies", "FQ", requiresCf = false),
        ServerItem(
            "moviebox", "MovieBox", "MULTI/HD", "https://apig.inmoviebox.com/", "#FB7185",
            false, true, "Series", "⚡ MF", requiresCf = false,
            mirrorUrls = listOf("https://moviebox01.com/")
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
        ServerItem(
            "showbox", "ShowBox Ultra", "4K/MULTI", "https://www.showbox.media/", "#F59E0B",
            false, true, "Movies", "⚡ MF", requiresCf = false,
            mirrorUrls = listOf("https://febbox.com/", "https://shegu.net/")
        ),
        ServerItem(
            "vidsrc", "VidSrc Pro", "MULTI/HLS", "https://vidsrc.cc/", "#6C63FF",
            false, false, "Movies", "⚡ MF", requiresCf = false,
            mirrorUrls = listOf("https://vidsrc.xyz/", "https://vidsrc.me/", "https://vidsrc.to/")
        ),

        // Asian Drama & Anime Servers
        ServerItem(
            "hindidrama", "HindiDrama", "K-DRA/HI", "https://hindidrama.net/", "#EC4899",
            false, true, "AsianDrama", "⚡ MF", requiresCf = false,
            mirrorUrls = listOf(
                "https://hindidrama.org/", "https://kdhindidubbed.cfd/", "https://kdramasmaza.net/",
                "https://www.desiserial.su/", "https://yodesitv.org.in/"
            )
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
            "animeworld", "AnimeWorld", "ANIME/HI", "https://watchanimeworld.in/", "#818CF8",
            false, true, "AsianDrama", "⚡ MF", requiresCf = true,
            mirrorUrls = listOf("https://watchanimeworld.top/")
        ),
        ServerItem(
            "animesalt", "AnimeSalt", "ANIME/HI", "https://animesalt.cx/", "#22D3EE",
            false, true, "AsianDrama", "⚡ MF", requiresCf = false,
            mirrorUrls = listOf("https://animesalt.cc/")
        ),
        ServerItem(
            "toonstream", "ToonStream", "TOON/HI", "https://toonstream.us/", "#FACC15",
            false, true, "AsianDrama", "⚡ MF", requiresCf = true,
            mirrorUrls = listOf("https://toonstream.one/", "https://toonstream.co/")
        ),

        // Requested smali providers.  These are the only rows exposed through SERVERS below.
        ServerItem("zdkserials", "ZDK Serials", "SMALI", "https://zdkserials.site/", "#F97316", false, true, "Series", "SMALI", requiresCf = true),
        ServerItem("ringz", "RingZ", "SMALI/CF", "https://dataapi.yomoviesapk.com/", "#22D3EE", false, true, "Movies", "SMALI", requiresCf = true,
            mirrorUrls = listOf("https://mainapi.yomoviesapk.com/")),
        ServerItem("netnaija", "NetNaija", "SMALI/API", "https://api3.aoneroom.com/", "#F43F5E", false, true, "Movies", "SMALI", requiresCf = false),
        ServerItem("eclipsia", "Eclipsia", "CS3/JS", "https://www.themoviedb.org/", "#8B5CF6", false, true, "Movies", "CS3", requiresCf = false),
        ServerItem("kmmovies", "KMMovies", "SMALI/CS3", "https://kmmovies.baby/", "#A855F7", false, true, "Movies", "CS3", requiresCf = true),
        ServerItem("multimovies", "Multimovies", "SMALI/CS3", "https://m1.multimovies.bar/", "#818CF8", false, true, "Movies", "CS3", requiresCf = true,
            mirrorUrls = listOf("https://m1.multimovies.courses/", "https://multimovies.garden/")),
        ServerItem("allmovieland", "AllMovieLand", "SMALI/CS3", "https://mapi.elochkaigolochla.com/", "#34D399", false, true, "Movies", "CS3", requiresCf = false,
            mirrorUrls = listOf("https://api.tmdb.org/3/")),
        ServerItem("netflixmirror", "Netflix Mirror", "SMALI/CS3", "https://net89.cc/", "#EF4444", false, true, "Movies", "CS3", requiresCf = true),
        ServerItem("cinetv", "CineTV", "SMALI/API", "https://filmin.ajfysu.com/", "#F59E0B", false, true, "Movies", "SMALI", requiresCf = true),
        ServerItem("desiserials", "Desi Serials", "SMALI/WEB", "https://www.desiserial.su/", "#EC4899", false, true, "Series", "SMALI", requiresCf = true,
            mirrorUrls = listOf(
                "https://www.desi-serials.to/", "https://yodeserial.co/", "https://desiserials.si/",
                "https://yodesitv.org.in/", "https://flow.tvlogy.to/"
            )),
        ServerItem("sonyliv", "SonyLIV", "SMALI/API", "https://www.sonyliv.com/", "#0EA5E9", false, true, "Series", "SMALI", requiresCf = false,
            mirrorUrls = listOf("https://sxcce.dpdns.org/")),
        ServerItem("netmirror", "NetMirror", "SMALI/CS3", "https://netmirror.fast/", "#6366F1", false, true, "Movies", "CS3", requiresCf = true,
            mirrorUrls = listOf("https://netmirror.movie/", "https://net52.cc/")),
        ServerItem("justplay", "JustPlay", "SMALI", "https://www.themoviedb.org/", "#14B8A6", false, true, "Movies", "CATALOG", requiresCf = false),
        ServerItem("movy", "Movy", "SMALI/CS3", "https://www.movy.sx/", "#8B5CF6", false, true, "Movies", "CS3", requiresCf = true,
            mirrorUrls = listOf("https://api.wecollege.net/")),
        ServerItem("primevideo", "Prime Video Mirror", "SMALI/CS3", "https://net89.cc/", "#0EA5E9", false, true, "Movies", "CS3", requiresCf = true),
        ServerItem("dudefilms", "Dudefilms", "SMALI/CS3", "https://v3-cinemeta.strem.io/", "#64748B", false, true, "Movies", "CS3", requiresCf = false),
        ServerItem("movielinkbd", "MovieLinkBD", "CS3", "https://movielinkbd.com/", "#F97316", false, true, "Movies", "SMALI", requiresCf = true,
            mirrorUrls = listOf("https://movielinkbd.com/")),
        ServerItem("hotstarmirror", "Hotstar Mirror", "SMALI", "https://www.hotstar.com/in/home", "#F59E0B", false, true, "Series", "SMALI", requiresCf = true,
            mirrorUrls = listOf("https://net89.cc/")),
        ServerItem("movieslinkbd", "MoviesLinkBD", "SMALI", "https://movielinkbd.com/", "#FB7185", false, true, "Movies", "SMALI", requiresCf = true,
            mirrorUrls = listOf("https://utdyd7.movielinkbd.de/")),
        ServerItem("hicine", "HiCine", "SMALI", "https://hicine.help/", "#10B981", false, true, "Movies", "SMALI", requiresCf = true,
            mirrorUrls = listOf("https://hicine.biz/")),
        ServerItem("disneyplus", "Disney+ Mirror", "SMALI/CS3", "https://net89.cc/", "#2563EB", false, true, "Series", "CS3", requiresCf = true),
        ServerItem("netmovie", "NetMovie", "CS3", "https://pc.netmovie.site/", "#38BDF8", false, true, "Movies", "CS3"),
        ServerItem("movieshunt", "MoviesHunt", "CS3", "https://movieshunt.living/", "#F97316", false, true, "Movies", "CS3"),
        ServerItem("hdplay4u", "HDPlay4u", "CS3", "https://hdplay4u.tv/", "#38BDF8", false, true, "Movies", "CS3"),
        ServerItem("animedubhindi", "AnimeDubHindi", "CS3", "https://www.animedubhindi.link/", "#818CF8", false, true, "Anime", "CS3"),
        ServerItem("india4movies", "India4Movies", "CS3", "https://go4.india4movies.click/", "#34D399", false, true, "Movies", "CS3"),
        ServerItem("cinevood2", "CineVood 2", "CS3", "https://1cinevood.best/", "#FB7185", false, true, "Movies", "CS3"),

        // Newly reported web sources. The provider uses conservative selectors
        // and a short resolver budget so a dead site cannot block MovieFox.
        ServerItem("filmseli", "FilmSeli", "WEB/GENERIC", "https://filmseli.com/", "#FB7185", false, true, "Movies", "WEB", requiresCf = true),
        ServerItem("hdmoviestime", "HDMoviesTime", "WEB/GENERIC", "https://hdmoviestime.com/", "#38BDF8", false, true, "Movies", "WEB", requiresCf = true),
        ServerItem("kdhindidubbed", "KDHindiDubbed", "WEB/GENERIC", "https://kdhindidubbed.cfd/", "#A855F7", false, true, "AsianDrama", "WEB", requiresCf = true),
        ServerItem("kdramasmaza", "KDramaSmaza", "WEB/GENERIC", "https://kdramasmaza.net/", "#EC4899", false, true, "AsianDrama", "WEB", requiresCf = true),
        ServerItem("yodesitv", "YoDesiTV", "WEB/GENERIC", "https://yodesitv.org.in/", "#F59E0B", false, true, "Series", "WEB", requiresCf = true)
    )

    /**
     * Website rows imported from the supplied providers.json and FilmyZilla.
     * They stay inside MovieFox (no separate plugin) but are default-off until
     * their website format is verified against a MovieFox playback contract.
     * Cookie/token JSON files and endpoint-only server definitions are never
     * copied into the source.
     */
    private val IMPORTED_JSON_SERVERS = listOf(
        ServerItem("json_topmovies", "Topmovies", "JSON/CATALOG", "https://moviesleech.help/", "#38BDF8", true, true, "Movies", "JSON"),
        ServerItem("json_uhdmovies", "UHDMovies (JSON)", "JSON/CATALOG", "https://uhdmovies.ceo/", "#818CF8", true, true, "Movies", "JSON"),
        ServerItem("json_hdhub4u", "HDHub4u (JSON)", "JSON/CATALOG", "https://new17.hdhub4u.cl/", "#10B981", true, true, "Movies", "JSON"),
        ServerItem("json_katmovieshd", "KatMoviesHD", "JSON/CATALOG", "https://katmoviehd.lol/", "#F97316", true, true, "Movies", "JSON"),
        ServerItem("json_nfmirror", "nfMirror", "JSON/CATALOG", "https://net22.vip/", "#EF4444", true, true, "Movies", "JSON"),
        ServerItem("json_rivestream", "RiveStream", "JSON/CATALOG", "https://watch.rivestream.app/", "#22D3EE", true, true, "Movies", "JSON"),
        ServerItem("json_kisskh", "KissKH (JSON)", "JSON/CATALOG", "https://kisskh.is/", "#F43F5E", true, true, "AsianDrama", "JSON"),
        ServerItem("json_filmyfly", "FilmyFly", "JSON/CATALOG", "https://filmyfly.haus/", "#FB923C", true, true, "Movies", "JSON"),
        ServerItem("json_kmmovies", "KMMovies (JSON)", "JSON/CATALOG", "https://kmmovies.cyou/", "#A855F7", true, true, "Movies", "JSON"),
        ServerItem("json_desiremovies", "DesiReMovies", "JSON/CATALOG", "https://1desiremovies.eu/", "#EC4899", true, true, "Movies", "JSON"),
        ServerItem("json_allmovieshub", "AllMoviesHub", "JSON/CATALOG", "https://allmovieshub.com/", "#34D399", true, true, "Movies", "JSON"),
        ServerItem("json_dramafull", "DramaFull", "JSON/CATALOG", "https://dramafull.cc/", "#A855F7", true, true, "AsianDrama", "JSON"),
        ServerItem("json_yomovies", "YoMovies", "JSON/CATALOG", "https://yomovies.shop/", "#F59E0B", true, true, "Movies", "JSON"),
        ServerItem("json_filmyclub", "FilmyClub", "JSON/CATALOG", "https://filmycab.club/", "#F43F5E", true, true, "Movies", "JSON"),
        ServerItem("json_zeefliz", "ZeeFliz", "JSON/CATALOG", "https://zeefliz2.xyz/", "#38BDF8", true, true, "Movies", "JSON"),
        ServerItem("json_vegamovies", "VegaMovies (JSON)", "JSON/CATALOG", "https://vegamovies.lol/", "#FACC15", true, true, "Movies", "JSON"),
        ServerItem("json_joya9tv", "Joya9TV", "JSON/CATALOG", "https://joya9tv1.com/", "#22D3EE", true, true, "Movies", "JSON"),
        ServerItem("json_cinemaluxe", "CinemaLuxe", "JSON/CATALOG", "https://cinemalux.motorcycles/", "#C084FC", true, true, "Movies", "JSON"),
        ServerItem("json_srmovies", "SRMovies", "JSON/CATALOG", "https://ssrmovies.vu/", "#F97316", true, true, "Movies", "JSON"),
        ServerItem("json_movies4u2", "Movies4u (JSON)", "JSON/CATALOG", "https://movies4u.ee/", "#FB923C", true, true, "Movies", "JSON"),
        ServerItem("json_tokyoinsider", "Tokyo Insider (JSON)", "JSON/CATALOG", "https://www.tokyoinsider.com/", "#818CF8", true, true, "Anime", "JSON"),
        ServerItem("json_watchulz", "WatchU LZ", "JSON/CATALOG", "https://www.watchmovierulz.srl/", "#0EA5E9", true, true, "Movies", "JSON"),
        ServerItem("json_kissanime", "KissAnime", "JSON/CATALOG", "https://kissanime.co/kissanime-home.html", "#A855F7", true, true, "Anime", "JSON"),
        ServerItem("json_theanimeworld", "TheAnimeWorld", "JSON/CATALOG", "https://watchanimeworld.one/", "#818CF8", true, true, "Anime", "JSON"),
        ServerItem("json_moviebox", "MovieBox (JSON)", "JSON/CATALOG", "https://officialmoviebox.com/", "#FB7185", true, true, "Movies", "JSON"),
        ServerItem("json_xdmovies", "XDMovies (JSON)", "JSON/CATALOG", "https://top.xdmovies.wtf/", "#6C63FF", true, true, "Movies", "JSON"),
        ServerItem("json_hianime", "HiAnime (JSON)", "JSON/CATALOG", "https://ww19.hianime.mx/", "#818CF8", true, true, "Anime", "JSON"),
        ServerItem("json_lux", "RogMovies", "JSON/CATALOG", "https://rogmovies.beauty/", "#A855F7", true, true, "Movies", "JSON"),
        ServerItem("json_movieshub", "MoviesHub", "JSON/CATALOG", "https://hdmoviehub.trade/", "#34D399", true, true, "Movies", "JSON"),
        ServerItem("json_moviezwap", "MoviezWap (JSON)", "JSON/CATALOG", "https://www.moviezwap.boo/", "#F59E0B", true, true, "Movies", "JSON"),
        ServerItem("json_tamilmv", "TamilMV", "JSON/CATALOG", "https://www.1tamilmv.promo/", "#EC4899", true, true, "Movies", "JSON"),
        ServerItem("json_tamilblasters", "TamilBlasters", "JSON/CATALOG", "https://www.1tamilblasters.lol/", "#F43F5E", true, true, "Movies", "JSON"),
        ServerItem("json_filmyzilla", "FilmyZilla", "JSON/CATALOG", "https://filmyzilla-blond.vercel.app/", "#FB923C", true, true, "Movies", "JSON"),
        ServerItem("json_anantplay_sites", "AnantPlay Sites Index", "INDEX", "https://raw.githubusercontent.com/AnantPlay/scraper/main/sites.json", "#22D3EE", true, true, "Movies", "INDEX")
    )

    /** One list of the supplied providers plus the StreamPlay/StreamHubOne
     * backends. Aliases that duplicate a named provider are kept internal. */
    private val RETAINED_SERVER_KEYS: Set<String> = MovieFoxCs3Catalog.entries
        .mapTo(mutableSetOf()) { it.key }
        .apply {
            // Keep one visible row per supplied provider. Registry aliases that
            // point to the same named provider remain internal fallbacks.
            removeAll(setOf(
                "cs3_movieshunt", "cs3_kmmovies", "cs3_multimovies", "cs3_allmovieland",
                "cs3_netmirror_pro", "cs3_netmirror", "cs3_movy", "cs3_primevideo",
                "cs3_dudefilms", "cs3_disney_studio", "cs3_cinevood", "cs3_animedubhindi"
            ))
            addAll(setOf(
                "prmovies", "skymovies", "sflix", "play4u", "netnaija", "justplay",
                "hicine", "netmirror", "eclipsia", "zeefliz4k", "themoviesflix", "netmovie",
                "movieshunt", "kmmovies", "india4movies", "4khdhub", "uhdmovies", "moviebox",
                "anivortex", "cinevood", "cinevood2", "cinetv", "sonyliv", "castle", "vegamovies",
                "zdkserials", "ringz", "movies4u", "multimovies", "hindmoviez", "allmovieland",
                "netflixmirror", "desiserials", "movy", "primevideo", "dudefilms", "movielinkbd",
                "hdhub4u", "hotstarmirror", "moviesdrive", "movieslinkbd", "disneyplus",
                "hdplay4u", "animedubhindi", "filmseli", "hdmoviestime", "kdhindidubbed",
                "kdramasmaza", "yodesitv"
            ))
        }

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
            return BASE_SERVERS.asSequence()
                .filter { it.key.lowercase(Locale.US) in RETAINED_SERVER_KEYS }
                .distinctBy { it.key.lowercase(Locale.US) }
                .toList()
        }

    fun getNuvioManifestServers(ctx: Context?): List<ServerItem> {
        val c = ctx ?: appContext
        if (c != null && !cs3Loaded) prefs(c)
        // Manifest rows belong to the previous server set and are intentionally not
        // exposed when the canonical smali provider set is active.
        return emptyList()
    }

    fun getEffectiveDomain(ctx: Context?, srv: ServerItem): String {
        val c = ctx ?: appContext
        if (c != null && !cs3Loaded) prefs(c)
        if (srv.key.equals("flixtended", true) && c != null) {
            return getFlixtendedApiUrl(c)
        }
        if (srv.key.equals("4khdhub", true)) return srv.probeUrl.trimEnd('/')
        val k = srv.key.lowercase()
        val override = domainOverrideCache[k]?.takeIf { it.startsWith("http") && !isBlockedRepoUrl(it) }
        if (isDomainPinned(k) && !override.isNullOrBlank()) return override
        if (isAutoMirrors(c)) {
            val active = activeMirrorCache[k]?.takeIf { it.startsWith("http") && !isBlockedRepoUrl(it) }
            if (!active.isNullOrBlank()) return active
            val discovered = discoveredMirrorCache[k]?.takeIf { it.startsWith("http") && !isBlockedRepoUrl(it) }
            if (!discovered.isNullOrBlank()) return discovered
        }
        return srv.probeUrl
    }

    fun getEffectiveDomainByKey(ctx: Context?, key: String, fallback: String): String {
        val c = ctx ?: appContext
        if (c != null && !cs3Loaded) prefs(c)
        if (key.equals("4khdhub", true)) {
            return SERVERS.firstOrNull { it.key.equals("4khdhub", true) }?.probeUrl?.trimEnd('/') ?: fallback.trimEnd('/')
        }
        val override = domainOverrideCache[key.lowercase()]?.takeIf { it.startsWith("http") && !isBlockedRepoUrl(it) }
        if (isDomainPinned(key) && !override.isNullOrBlank()) return override.trimEnd('/')
        if (isDomainPinned(key)) activeMirrorCache[key.lowercase()]?.let { return it.trimEnd('/') }
        if (!override.isNullOrBlank()) return override.trimEnd('/')
        if (key.equals("flixtended", true)) {
            val configured = c?.let { getFlixtendedApiUrl(it) }.orEmpty()
            if (configured.isNotBlank()) return configured
        }
        val srv = SERVERS.firstOrNull { it.key.equals(key, true) }
        return (srv?.probeUrl ?: fallback).trimEnd('/')
    }

    fun getAllCandidateDomains(ctx: Context?, key: String, extraMirrors: List<String> = emptyList()): List<String> {
        val c = ctx ?: appContext
        if (c != null && !cs3Loaded) prefs(c)
        val srv = SERVERS.firstOrNull { it.key.equals(key, true) }
        if (srv != null && key.equals("4khdhub", true))
            return listOf(srv.probeUrl.trimEnd('/'))
        if (srv != null && key.lowercase() in autoWebsiteKeys && (isDomainPinned(key) || !isAutoMirrors(c)))
            return listOf(getEffectiveDomain(c, srv).trimEnd('/'))
        val out = linkedSetOf<String>()
        activeMirrorCache[key.lowercase()]?.let { out.add(it) }
        discoveredMirrorCache[key.lowercase()]?.let { out.add(it) }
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
        if (k in autoWebsiteKeys) {
            if (isDomainPinned(k) || !isAutoMirrors(ctx)) return
            val root = MovieFoxMirrorPolicy.root(clean) ?: return
            val checked = mirrorRouter.state(k)
            if (checked?.url != null && root != checked.url && System.currentTimeMillis() - checked.checkedAt < 600_000L) return
            activeMirrorCache[k] = root
            saveMirrorState(ctx)
            return
        }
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
        val reason = error?.let { classifyDiagnosticError(it.javaClass.simpleName, it.message.orEmpty()) }.orEmpty()
        val err = error?.let { " -> ${it.javaClass.simpleName}: ${it.message.orEmpty()}" }.orEmpty()
        val extra = if (detail.isNotBlank()) " | $detail" else ""
        val reasonTag = reason.takeIf { it.isNotBlank() }?.let { " | reason=$it" }.orEmpty()
        appendDiagLog("PARSING", source, "[$stage] $url$extra$err$reasonTag")
    }

    /** Informational telemetry that must not mark a provider as broken. */
    fun logInfo(source: String, url: String, message: String) {
        appendDiagLog("INFO", source, "$message${if (url.isNotBlank()) " | $url" else ""}")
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

    private fun classifyDiagnosticError(className: String, message: String): String {
        val combined = "$className $message".lowercase(Locale.US)
        return when {
            "nosuchmethod" in combined || "noclassdeffound" in combined -> "BRIDGE_SCHEMA"
            "mismatchedinput" in combined || "json" in combined || "jackson" in combined -> "JSON_SHAPE"
            "nullpointer" in combined || "illegalstate" in combined -> "PROVIDER_DATA"
            "403" in combined || "cloudflare" in combined || "challenge" in combined -> "CF_BLOCK"
            "timeout" in combined || "sockettimeout" in combined -> "UPSTREAM_TIMEOUT"
            "decrypt" in combined || "token" in combined || "signature" in combined -> "TOKEN_PROTOCOL"
            else -> "PARSER_ERROR"
        }
    }

    fun getDiagnosticSummary(): DiagnosticSummary {
        val snapshot = diagLogs.toList()
        val issueCounts = mutableMapOf<String, Int>()
        var links = 0
        var zero = 0
        var parsing = 0
        var timeouts = 0
        var cf = 0
        snapshot.forEach { entry ->
            val msg = entry.message
            if (entry.category == "LOADLINK") {
                Regex("links=(\\d+)").find(msg)?.groupValues?.get(1)?.toIntOrNull()?.let {
                    if (it > 0) links += it else zero++
                }
            }
            if (entry.category == "PARSING") parsing++
            if (entry.category == "TIMEOUT") timeouts++
            if (entry.category == "PARSING" || entry.category == "ERROR" || entry.category == "TIMEOUT") {
                val key = Regex("reason=([A-Za-z][A-Za-z0-9_]+)").find(msg)?.groupValues?.get(1)
                    ?: Regex(": ([A-Za-z][A-Za-z0-9_]*(?:Exception|Error))").find(msg)?.groupValues?.get(1)
                    ?: Regex("-> ([A-Za-z][A-Za-z0-9_]+)").find(msg)?.groupValues?.get(1)
                    ?: entry.category
                issueCounts[key] = (issueCounts[key] ?: 0) + 1
            }
            if (msg.contains("CF", true) || msg.contains("403") || msg.contains("challenge", true)) cf++
        }
        return DiagnosticSummary(snapshot.size, links, zero, parsing, timeouts, cf,
            issueCounts.entries.sortedByDescending { it.value }.take(8).map { it.key to it.value })
    }

    fun importDiagnosticText(raw: String): Int {
        var imported = 0
        raw.lineSequence().forEach { line ->
            // Accept both normal lines and the first WhatsApp-copied line, which may
            // lose its opening timestamp bracket during copy/paste.
            val m = Regex("^\\[?([^]]+)] \\[([^]]+)] \\[([^]]+)](?: \\[([^]]+)])?\\s+(.*)$").find(line.trim()) ?: return@forEach
            val category = m.groupValues[2].uppercase(Locale.US)
            val source = m.groupValues[3]
            val latency = m.groupValues[4].removeSuffix("ms").toLongOrNull() ?: -1L
            appendDiagLog(category, source, m.groupValues[5], latency)
            imported++
        }
        return imported
    }

    fun importClipboardDiagnostics(ctx: Context): Int {
        val clip = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return 0
        val raw = clip.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
        return importDiagnosticText(raw)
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

    // Tests the saved primary domain. Mirror candidates are displayed for manual
    // selection only; automatic domain switching is disabled.
    private suspend fun probeServerLive(srv: ServerItem): ServerHealthInfo = withContext(Dispatchers.IO) {
        if (srv.key.startsWith("cs3_")) {
            val detail = MovieFoxCs3Bridge.status(srv.key)
            val info = ServerHealthInfo(srv.key, "PLAYBACK TEST NEEDED", false, 0, -1L, detail, nowTs())
            serverHealthMap[srv.key] = info
            return@withContext info
        }
        if (srv.key.equals("flixtended", true)) {
            val api = appContext?.let { getFlixtendedApiUrl(it) }.orEmpty()
            if (api.isBlank()) {
                val info = ServerHealthInfo(
                    srv.key, "CONFIGURE API", false, 0, -1L,
                    "Enter your FlixQuest Scraper API v2 instance in Speed & Failover", nowTs()
                )
                serverHealthMap[srv.key] = info
                return@withContext info
            }
            val root = api.trimEnd('/')
            val probe = if (root.endsWith("/api/v2", true)) "$root/providers" else "$root/api/v2/providers"
            val (code, ms, detail) = probeSingleUrl(probe, 9_000)
            val ok = code in 200..399 || code == 405
            val info = ServerHealthInfo(
                srv.key, if (ok) "LIVE" else if (code == -2) "TIMEOUT" else "API ERROR",
                ok, code.coerceAtLeast(0), ms, if (ok) probe else "${detail ?: "HTTP $code"} • $probe", nowTs()
            )
            serverHealthMap[srv.key] = info
            return@withContext info
        }
        if (srv.key in autoWebsiteKeys) return@withContext checkWebsiteMirrors(srv, force = true)
        val tMs = (appContext?.let { getTimeoutSeconds(it) } ?: 25).coerceIn(8, 15) * 1000
        // API-only providers return 404/403 on root "/" even when their real API endpoints are healthy.
        val customApiProbe: Pair<String, String>? = when (srv.key.lowercase()) {
            "moviebox", "netnaija" -> "https://h5-api.aoneroom.com/wefeed-h5api-bff/app/get-latest-app-pkgs?app_name=moviebox" to "Aoneroom API"
            "eclipsia", "justplay" -> "https://api.themoviedb.org/3/configuration?api_key=b030404650f279792a8d3287232358e3" to "TMDB Catalog API"
            "dudefilms" -> "https://v3-cinemeta.strem.io/manifest.json" to "Cinemeta API"
            "kisskh" -> "https://kisskh.nl/api/DramaList/Search?q=love&type=1" to "KissKH API"
            "allmovieland" -> "https://mapi.elochkaigolochla.com/" to "AllMovieLand API"
            else -> null
        }
        if (customApiProbe != null) {
            val (probeUrl, label) = customApiProbe
            val (code, ms, detailStr) = probeSingleUrl(probeUrl, tMs)
            val ok = code in 200..405
            val info = ServerHealthInfo(
                srv.key,
                if (ok) "LIVE (API)" else if (code == -2) "TIMEOUT" else "API ERROR",
                ok,
                code.coerceAtLeast(0),
                ms,
                if (ok) "$label • $probeUrl" else "${detailStr ?: "HTTP $code"} • $probeUrl",
                nowTs()
            )
            serverHealthMap[srv.key.lowercase()] = info
            return@withContext info
        }
        // Mirror/API gateways whose root "/" returns 404 while subpaths (/mobile/home, /pv/home) work
        if (srv.key.lowercase() in setOf("netflixmirror", "netmirror", "primevideo", "hotstarmirror", "disneyplus", "sonyliv")) {
            val rootUrl = "${srv.probeUrl.trimEnd('/')}/"
            val (code, ms, detailStr) = probeSingleUrl(rootUrl, tMs)
            val ok = code in 200..405
            val info = ServerHealthInfo(
                srv.key,
                if (ok) "LIVE (API)" else if (code == -2) "TIMEOUT" else "DOWN",
                ok,
                code.coerceAtLeast(0),
                ms,
                if (ok) "Gateway reachable (HTTP $code) • $rootUrl" else "${detailStr ?: "DOWN"} • $rootUrl",
                nowTs()
            )
            serverHealthMap[srv.key.lowercase()] = info
            return@withContext info
        }
        // The AniVortex root may return 404; probe the signed API instead.
        if (srv.key == "anivortex") {
            val started = System.currentTimeMillis()
            var healthy = false
            var detail = "Signed API did not respond"
            try {
                kotlinx.coroutines.withTimeout(tMs.toLong()) {
                    MovieFoxAniApi.get("/api/v1/search", mapOf("q" to "test", "include_adult" to "false", "limit" to "1"), (tMs / 1000).toLong())
                }
                healthy = true; detail = "Signed API responded"
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) { detail = "Signed API probe timed out"
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { detail = e.message ?: "Registration or API error" }
            val info = ServerHealthInfo(srv.key, if (healthy) "LIVE" else "API ERROR", healthy, if (healthy) 200 else 0,
                System.currentTimeMillis() - started, detail, nowTs())
            serverHealthMap[srv.key] = info
            return@withContext info
        }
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
                // CF challenge means the saved domain is alive but needs a cookie;
                // do not silently switch to a different domain.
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

    private suspend fun probeSubServerLive(ext: ExtractorItem): ServerHealthInfo = withContext(Dispatchers.IO) {
        if (ext.key.startsWith("cs3")) {
            val info = ServerHealthInfo(ext.key, "PLAYBACK TEST NEEDED", false, 0, -1L,
                "Imported resolver: test with a real file/embed URL; no homepage health claim", nowTs())
            subServerHealthMap[ext.key] = info
            return@withContext info
        }
        val url = ext.probeUrl.trim()
        if (!url.startsWith("http")) {
            return@withContext ServerHealthInfo(ext.key, "NEEDS URL", false, 0, 0L, "Add a concrete host URL to test", nowTs())
        }
        val (code, ms, detailStr) = probeSingleUrl(url, 9000)
        val ok = code in 200..405
        val status = when {
            code in 200..399 || code == 405 -> "LIVE"
            code == 403 || code == 503 -> "CF $code"
            code == -2 -> "TIMEOUT"
            code < 0 -> "DOWN"
            else -> "HTTP $code"
        }
        val info = ServerHealthInfo(
            key = ext.key,
            status = status,
            isHealthy = ok && code !in listOf(403, 503),
            httpCode = code.coerceAtLeast(0),
            latencyMs = ms,
            detail = detailStr ?: url,
            updatedAt = nowTs()
        )
        subServerHealthMap[ext.key.lowercase()] = info
        info
    }

    private fun resolveDirectImageShareUrl(rawUrl: String): String {
        val u = toRawGithubUrl(rawUrl)
        // Convert Google Drive share link to direct image download URL
        Regex("""drive\.google\.com/file/d/([a-zA-Z0-9_-]+)""").find(u)?.groupValues?.get(1)?.let { id ->
            return "https://drive.google.com/uc?export=view&id=$id"
        }
        return u
    }

    private fun fetchBitmapBytes(targetUrl: String): Pair<String, ByteArray>? {
        return runCatching {
            val conn = (URL(targetUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", CF_BYPASS_UA)
                setRequestProperty("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
            }
            val code = conn.responseCode
            val cType = conn.contentType.orEmpty().lowercase(Locale.US)
            val bytes = if (code in 200..299) conn.inputStream.use { it.readBytes() } else null
            runCatching { conn.errorStream?.close() }
            conn.disconnect()
            if (bytes != null && bytes.isNotEmpty()) cType to bytes else null
        }.getOrNull()
    }

    private suspend fun loadBitmapFromUrl(urlStr: String): Bitmap? = withContext(Dispatchers.IO) {
        val clean = urlStr.trim()
        if (clean.isBlank()) return@withContext null
        bitmapCache[clean]?.let { return@withContext it }
        runCatching {
            val firstUrl = resolveDirectImageShareUrl(clean)
            val firstRes = fetchBitmapBytes(firstUrl) ?: return@withContext null
            val (cType, bytes) = firstRes

            // Direct image bytes
            if (cType.startsWith("image/") || (!cType.contains("html") && !cType.contains("text"))) {
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bmp != null) {
                    bitmapCache[clean] = bmp
                    return@withContext bmp
                }
            }

            // HTML share page (Google Photos photos.app.goo.gl, imgbb, imgur, etc.) -> extract og:image / twitter:image!
            val html = String(bytes, Charsets.UTF_8)
            val ogUrl = Regex("""<meta[^>]+property=["']og:image["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
                ?: Regex("""<meta[^>]+content=["']([^"']+)["'][^>]+property=["']og:image["']""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
                ?: Regex("""<meta[^>]+name=["']twitter:image["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
                ?: Regex("""https://lh3\.googleusercontent\.com/pw/[A-Za-z0-9_-]+""").find(html)?.value
            if (!ogUrl.isNullOrBlank()) {
                val directImgUrl = ogUrl.replace("&amp;", "&").trim()
                val imgRes = fetchBitmapBytes(directImgUrl)
                if (imgRes != null) {
                    val bmp = BitmapFactory.decodeByteArray(imgRes.second, 0, imgRes.second.size)
                    if (bmp != null) {
                        bitmapCache[clean] = bmp
                        return@withContext bmp
                    }
                }
            }
            null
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
                    if (!p.getBoolean(KEY_PURGED_DEAD_V5, false)) {
                        p.edit().remove(KEY_DOMAIN_OVERRIDES).putBoolean(KEY_PURGED_DEAD_V5, true).apply()
                    }
                    if (!p.getBoolean(KEY_HOME_CLEAN_V7, false)) {
                        p.edit().remove(KEY_HOME_ORDER).remove(KEY_HOME_DISABLED).putBoolean(KEY_HOME_CLEAN_V7, true).apply()
                    }
                    loadDomainOverridesInternal(p)
                    loadMirrorState(p)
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
        val id = prefs(ctx).getString(KEY_THEME, "obsidian") ?: "obsidian"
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

    fun getTopPostersKey(ctx: Context): String = prefs(ctx).getString(KEY_TOP_POSTERS, "").orEmpty()
    fun setTopPostersKey(ctx: Context, value: String) = prefs(ctx).edit().putString(KEY_TOP_POSTERS, value.trim()).apply()
    fun getRpdbKey(ctx: Context): String = prefs(ctx).getString(KEY_RPDB, "").orEmpty()
    fun setRpdbKey(ctx: Context, value: String) = prefs(ctx).edit().putString(KEY_RPDB, value.trim()).apply()
    fun getOmdbKey(ctx: Context): String = prefs(ctx).getString(KEY_OMDB, "").orEmpty()
    fun setOmdbKey(ctx: Context, value: String) = prefs(ctx).edit().putString(KEY_OMDB, value.trim()).apply()

    fun getPosterQuality(ctx: Context): String =
        prefs(ctx).getString(KEY_POSTER_QUALITY, POSTER_QUALITIES[2]) ?: POSTER_QUALITIES[2]
    fun setPosterQuality(ctx: Context, qual: String) =
        prefs(ctx).edit().putString(KEY_POSTER_QUALITY, qual).apply()

    fun getUiPosterBadge(ctx: Context): String =
        prefs(ctx).getString(KEY_UI_POSTER_BADGE, "").orEmpty().let { saved ->
            if (saved.isBlank() || saved == "★ HUNGRYSTURDY SIGNATURE" || saved == "✦ MOVIEFOX PREMIUM") DEFAULT_POSTER_BADGE else saved
        }
    fun setUiPosterBadge(ctx: Context, value: String) =
        prefs(ctx).edit().putString(KEY_UI_POSTER_BADGE, value.trim()).apply()

    fun getUiPosterTitle(ctx: Context): String =
        prefs(ctx).getString(KEY_UI_POSTER_TITLE, "").orEmpty().let { saved ->
            if (saved.isBlank() || saved == "MOVIEFOX ULTRA CORE" || saved == "MOVIEFOX PREMIUM STUDIO") DEFAULT_POSTER_TITLE else saved
        }
    fun setUiPosterTitle(ctx: Context, value: String) =
        prefs(ctx).edit().putString(KEY_UI_POSTER_TITLE, value.trim()).apply()

    fun getUiPosterSubtitle(ctx: Context): String =
        prefs(ctx).getString(KEY_UI_POSTER_SUBTITLE, "").orEmpty().let { saved ->
            if (saved.isBlank() || saved.matches(Regex("\\d+ Live Servers.*")) || saved.matches(Regex("\\d+ Active Servers.*")) || saved.contains("Zero-Duplicate 4K Catalog") || saved.contains("Catalog Rows") || saved == DEFAULT_POSTER_SUBTITLE) {
                val active = SERVERS.count { isServerEnabled(ctx, it.key) }
                val rows = getHomeSections(ctx).size
                val style = getPosterStyle(ctx)
                "$active Active Servers • $rows Home Rows • $style"
            } else saved
        }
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

    /** Avoid ExoPlayer decoder-init failures on HEVC/H.265 MKV links when an AVC fallback exists. */
    fun isPreferH264(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_PREFER_H264, true)
    fun setPreferH264(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_PREFER_H264, enabled).apply()

    fun isShowAllAudio(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_SHOW_ALL_AUDIO, true)
    fun setShowAllAudio(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_SHOW_ALL_AUDIO, enabled).apply()

    fun isTitleMatchAudio(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_TITLE_MATCH_AUDIO, true)
    fun setTitleMatchAudio(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_TITLE_MATCH_AUDIO, enabled).apply()

    fun isAutoHlsAudio(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_AUTO_HLS_AUDIO, true)
    fun setAutoHlsAudio(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_AUTO_HLS_AUDIO, enabled).apply()

    fun isHideCam(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_HIDE_CAM, false)
    fun setHideCam(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_HIDE_CAM, enabled).apply()

    fun getMaxFileSizeGb(ctx: Context): Int = prefs(ctx).getInt(KEY_MAX_FILE_SIZE_GB, 0).coerceIn(0, 100)
    fun setMaxFileSizeGb(ctx: Context, gb: Int) = prefs(ctx).edit().putInt(KEY_MAX_FILE_SIZE_GB, gb.coerceIn(0, 100)).apply()

    fun getLinkPreset(ctx: Context): String =
        prefs(ctx).getString(KEY_LINK_PRESET, LINK_PRESET_OPTIONS.first()) ?: LINK_PRESET_OPTIONS.first()
    fun setLinkPreset(ctx: Context, preset: String) =
        prefs(ctx).edit().putString(KEY_LINK_PRESET, preset).apply()

    fun isTagVideoTech(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_TAG_VIDEO_TECH, true)
    fun setTagVideoTech(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_TAG_VIDEO_TECH, enabled).apply()

    fun isTagAudioTech(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_TAG_AUDIO_TECH, true)
    fun setTagAudioTech(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_TAG_AUDIO_TECH, enabled).apply()

    fun isTagLanguages(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_TAG_LANGUAGES, true)
    fun setTagLanguages(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_TAG_LANGUAGES, enabled).apply()

    fun isTagEdition(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_TAG_EDITION, false)
    fun setTagEdition(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_TAG_EDITION, enabled).apply()

    fun isTagService(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_TAG_SERVICE, true)
    fun setTagService(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_TAG_SERVICE, enabled).apply()

    fun isTagFileSize(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_TAG_FILE_SIZE, true)
    fun setTagFileSize(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_TAG_FILE_SIZE, enabled).apply()

    fun isTagServerEmoji(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_TAG_SERVER_EMOJI, true)
    fun setTagServerEmoji(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_TAG_SERVER_EMOJI, enabled).apply()

    fun resetLinkAppearance(ctx: Context) {
        prefs(ctx).edit()
            .putString(KEY_LINK_PRESET, "Detailed")
            .putString(KEY_LINK_STYLE, "Neon Emoji")
            .putBoolean(KEY_TAG_VIDEO_TECH, true)
            .putBoolean(KEY_TAG_AUDIO_TECH, true)
            .putBoolean(KEY_TAG_LANGUAGES, true)
            .putBoolean(KEY_TAG_EDITION, false)
            .putBoolean(KEY_TAG_SERVICE, true)
            .putBoolean(KEY_TAG_FILE_SIZE, true)
            .putBoolean(KEY_TAG_SERVER_EMOJI, true)
            .apply()
    }

    fun isHidePosterTitles(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_HIDE_POSTER_TITLES, false)
    fun setHidePosterTitles(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_HIDE_POSTER_TITLES, enabled).apply()

    fun isStyleAnimePosters(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_STYLE_ANIME_POSTERS, true)
    fun setStyleAnimePosters(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_STYLE_ANIME_POSTERS, enabled).apply()

    fun getPosterStyle(ctx: Context): String =
        prefs(ctx).getString(KEY_POSTER_STYLE, "Ratings bar") ?: "Ratings bar"
    fun setPosterStyle(ctx: Context, style: String) = prefs(ctx).edit().putString(KEY_POSTER_STYLE, style).apply()

    fun getCustomPosterTemplate(ctx: Context): String = prefs(ctx).getString(KEY_CUSTOM_POSTER_TMPL, "").orEmpty()
    fun setCustomPosterTemplate(ctx: Context, value: String) = prefs(ctx).edit().putString(KEY_CUSTOM_POSTER_TMPL, value.trim()).apply()

    fun getDebridToken(ctx: Context): String = prefs(ctx).getString(KEY_DEBRID_TOKEN, "").orEmpty()
    fun setDebridToken(ctx: Context, value: String) = prefs(ctx).edit().putString(KEY_DEBRID_TOKEN, value.trim()).apply()

    fun getWyzieApiKey(ctx: Context): String = prefs(ctx).getString(KEY_WYZIE_API_KEY, "").orEmpty()
    fun setWyzieApiKey(ctx: Context, value: String) = prefs(ctx).edit().putString(KEY_WYZIE_API_KEY, value.trim()).apply()

    fun isPauseFailingProviders(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_PAUSE_FAILING, false)
    fun setPauseFailingProviders(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_PAUSE_FAILING, enabled).apply()

    private fun resolveAnyContext(ctx: Context?): Context? {
        if (ctx != null) {
            if (appContext == null) appContext = ctx.applicationContext
            return ctx.applicationContext
        }
        appContext?.let { return it }
        return runCatching {
            com.lagradost.cloudstream3.CloudStreamApp.context?.also { appContext = it.applicationContext }
        }.getOrNull()
    }

    private fun ensureInsightsLoaded(ctx: Context?) {
        if (insightsLoaded) return
        val c = resolveAnyContext(ctx) ?: return
        insightsLoaded = true
        runCatching {
            val raw = prefs(c).getString(KEY_PROVIDER_INSIGHTS, "{}").orEmpty()
            val obj = JSONObject(raw)
            obj.keys().forEach { k ->
                val it = obj.optJSONObject(k) ?: return@forEach
                providerInsightMap[k.lowercase(Locale.US)] = ProviderInsightStat(
                    key = k.lowercase(Locale.US),
                    tries = it.optInt("tries", 0),
                    hits = it.optInt("hits", 0),
                    totalLinks = it.optInt("totalLinks", 0),
                    firstLinkMs = it.optLong("firstLinkMs", -1L),
                    timeouts = it.optInt("timeouts", 0),
                    consecutiveFails = it.optInt("fails", 0),
                    lastUsedMs = it.optLong("last", 0L)
                )
            }
        }
        runCatching {
            val raw = prefs(c).getString(KEY_RECENT_SEARCHES, "[]").orEmpty()
            val arr = JSONArray(raw)
            recentLinkSearches.clear()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                recentLinkSearches.add(
                    RecentSearchStat(
                        title = o.optString("title", "Title"),
                        totalLinks = o.optInt("links", 0),
                        firstLinkMs = o.optLong("firstMs", -1L),
                        totalMs = o.optLong("totalMs", 0L),
                        providersAsked = o.optInt("asked", 0),
                        timedOutCount = o.optInt("timeouts", 0),
                        topServers = o.optString("top", ""),
                        timestampMs = o.optLong("ts", 0L)
                    )
                )
            }
        }
    }

    @Synchronized
    private fun saveInsightsAsync(ctx: Context?) {
        val c = resolveAnyContext(ctx) ?: return
        runCatching {
            val obj = JSONObject()
            providerInsightMap.forEach { (k, v) ->
                obj.put(k, JSONObject()
                    .put("tries", v.tries)
                    .put("hits", v.hits)
                    .put("totalLinks", v.totalLinks)
                    .put("firstLinkMs", v.firstLinkMs)
                    .put("timeouts", v.timeouts)
                    .put("fails", v.consecutiveFails)
                    .put("last", v.lastUsedMs))
            }
            prefs(c).edit().putString(KEY_PROVIDER_INSIGHTS, obj.toString()).apply()
        }
    }

    private fun canonicalServerKey(rawKey: String): String {
        val clean = rawKey.trim().lowercase(Locale.US)
        SERVERS.firstOrNull { it.key.equals(clean, true) }?.let { return it.key.lowercase(Locale.US) }
        SERVERS.firstOrNull { it.name.equals(rawKey.trim(), true) }?.let { return it.key.lowercase(Locale.US) }
        return clean
    }

    fun recordProviderRun(
        ctx: Context?,
        key: String,
        linksFound: Int,
        latencyMs: Long,
        firstLinkMs: Long = -1L,
        timedOut: Boolean = false
    ) {
        val c = resolveAnyContext(ctx)
        ensureInsightsLoaded(c)
        val k = canonicalServerKey(key)
        val now = System.currentTimeMillis()
        synchronized(providerInsightMap) {
            val prev = providerInsightMap[k] ?: ProviderInsightStat(k)
            val effectiveFirst = when {
                firstLinkMs > 0L && prev.firstLinkMs > 0L -> (prev.firstLinkMs + firstLinkMs) / 2L
                firstLinkMs > 0L -> firstLinkMs
                linksFound > 0 && prev.firstLinkMs <= 0L -> latencyMs.coerceAtLeast(1L)
                else -> prev.firstLinkMs
            }
            val updated = ProviderInsightStat(
                key = k,
                tries = prev.tries + 1,
                hits = prev.hits + if (linksFound > 0) 1 else 0,
                totalLinks = prev.totalLinks + linksFound.coerceAtLeast(0),
                firstLinkMs = effectiveFirst,
                timeouts = prev.timeouts + if (timedOut) 1 else 0,
                consecutiveFails = if (linksFound > 0) 0 else prev.consecutiveFails + 1,
                lastUsedMs = now
            )
            providerInsightMap[k] = updated
        }
        saveInsightsAsync(c)
    }

    fun isProviderTemporarilyPaused(ctx: Context?, key: String): Boolean {
        val c = ctx ?: appContext ?: return false
        if (!isPauseFailingProviders(c)) return false
        ensureInsightsLoaded(c)
        val st = providerInsightMap[key.lowercase(Locale.US)] ?: return false
        return st.consecutiveFails >= 5 && (System.currentTimeMillis() - st.lastUsedMs) < 30 * 60 * 1000L
    }

    fun resumeAllPausedProviders(ctx: Context?) {
        ensureInsightsLoaded(ctx)
        providerInsightMap.keys.forEach { k ->
            providerInsightMap[k]?.let { providerInsightMap[k] = it.copy(consecutiveFails = 0) }
        }
        saveInsightsAsync(ctx)
    }

    fun getProviderInsights(ctx: Context?): Map<String, ProviderInsightStat> {
        ensureInsightsLoaded(ctx)
        return providerInsightMap.toMap()
    }

    fun clearProviderInsights(ctx: Context?) {
        providerInsightMap.clear()
        val c = ctx ?: appContext ?: return
        prefs(c).edit().remove(KEY_PROVIDER_INSIGHTS).apply()
    }

    fun recordRecentLinkSearch(
        ctx: Context?,
        title: String,
        totalLinks: Int,
        firstLinkMs: Long,
        totalMs: Long,
        providersAsked: Int,
        timedOutCount: Int,
        topServers: String
    ) {
        ensureInsightsLoaded(ctx)
        val entry = RecentSearchStat(
            title = title.ifBlank { "Untitled" },
            totalLinks = totalLinks,
            firstLinkMs = firstLinkMs,
            totalMs = totalMs,
            providersAsked = providersAsked,
            timedOutCount = timedOutCount,
            topServers = topServers,
            timestampMs = System.currentTimeMillis()
        )
        recentLinkSearches.add(0, entry)
        while (recentLinkSearches.size > 30) recentLinkSearches.removeAt(recentLinkSearches.lastIndex)
        val c = resolveAnyContext(ctx) ?: return
        runCatching {
            val arr = JSONArray()
            recentLinkSearches.forEach { r ->
                arr.put(JSONObject()
                    .put("title", r.title)
                    .put("links", r.totalLinks)
                    .put("firstMs", r.firstLinkMs)
                    .put("totalMs", r.totalMs)
                    .put("asked", r.providersAsked)
                    .put("timeouts", r.timedOutCount)
                    .put("top", r.topServers)
                    .put("ts", r.timestampMs))
            }
            prefs(c).edit().putString(KEY_RECENT_SEARCHES, arr.toString()).apply()
        }
    }

    fun getRecentLinkSearches(ctx: Context?): List<RecentSearchStat> {
        ensureInsightsLoaded(ctx)
        return recentLinkSearches.toList()
    }

    fun clearRecentLinkSearches(ctx: Context?) {
        recentLinkSearches.clear()
        val c = ctx ?: appContext ?: return
        prefs(c).edit().remove(KEY_RECENT_SEARCHES).apply()
    }

    fun exportSettingsJson(ctx: Context): String {
        val root = JSONObject()
        prefs(ctx).all.forEach { (k, v) ->
            if (k == KEY_CF_COOKIES || k == KEY_PROVIDER_INSIGHTS || k == KEY_RECENT_SEARCHES) return@forEach
            when (v) {
                is Boolean, is Int, is Long, is String -> root.put(k, v)
                is Set<*> -> root.put(k, JSONArray(v.filterIsInstance<String>()))
            }
        }
        root.put("__mf_lang__", MovieFoxProvider.getPreferredLanguage(ctx))
        return root.toString(2)
    }

    fun importSettingsJson(ctx: Context, rawJson: String): Int {
        val obj = runCatching { JSONObject(rawJson.trim()) }.getOrNull() ?: return 0
        val ed = prefs(ctx).edit()
        var count = 0
        obj.keys().forEach { k ->
            val v = obj.opt(k) ?: return@forEach
            if (k == "__mf_lang__" && v is String) {
                MovieFoxProvider.setPreferredLanguage(ctx, v)
                count++
                return@forEach
            }
            when (v) {
                is Boolean -> { ed.putBoolean(k, v); count++ }
                is Int -> { ed.putInt(k, v); count++ }
                is Long -> { ed.putLong(k, v); count++ }
                is String -> { ed.putString(k, v); count++ }
                is JSONArray -> {
                    val set = mutableSetOf<String>()
                    for (i in 0 until v.length()) v.optString(i).takeIf { it.isNotBlank() }?.let { set.add(it) }
                    ed.putStringSet(k, set)
                    count++
                }
            }
        }
        ed.apply()
        return count
    }

    fun resetAllSettings(ctx: Context) {
        prefs(ctx).edit().clear().apply()
        MovieFoxProvider.setPreferredLanguage(ctx, "ALL")
        providerInsightMap.clear()
        recentLinkSearches.clear()
        domainOverrideCache.clear()
    }

    private fun formatTimeAgo(tsMs: Long): String {
        if (tsMs <= 0L) return "never"
        val mins = ((System.currentTimeMillis() - tsMs).coerceAtLeast(0L) / 60_000L)
        return when {
            mins < 1L -> "just now"
            mins < 60L -> "${mins}m ago"
            mins < 1440L -> "${mins / 60L}h ago"
            else -> "${mins / 1440L}d ago"
        }
    }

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
        prefs(ctx).getString(KEY_SFLIX_HOST, SFLIX_HOSTS.first())
            ?.takeIf { it in SFLIX_HOSTS }
            ?: SFLIX_HOSTS.first()
    fun setSflixHost(ctx: Context, host: String) =
        prefs(ctx).edit().putString(KEY_SFLIX_HOST, host.takeIf { it in SFLIX_HOSTS } ?: SFLIX_HOSTS.first()).apply()

    /**
     * Optional FlixQuest Scraper API v2 instance used by FliXtended.  The
     * upstream repository deliberately ships an empty placeholder rather than
     * a public default, so MovieFox keeps this disabled until the user enters
     * an instance URL.  This prevents a dead/unknown host from adding timeout
     * noise to every playback request.
     */
    fun getFlixtendedApiUrl(ctx: Context): String =
        prefs(ctx).getString(KEY_FLIXTENDED_API_URL, "")?.trim()?.trimEnd('/').orEmpty()

    fun setFlixtendedApiUrl(ctx: Context, url: String) {
        val clean = url.trim().trimEnd('/')
        if (clean.isBlank()) {
            prefs(ctx).edit().remove(KEY_FLIXTENDED_API_URL).apply()
            return
        }
        val parsed = runCatching { URL(clean) }.getOrNull()
        if (parsed?.protocol !in listOf("http", "https") || parsed?.host.isNullOrBlank()) return
        prefs(ctx).edit().putString(KEY_FLIXTENDED_API_URL, clean).apply()
    }

    fun getPreferredPlayer(ctx: Context): String =
        // MediaCodec 4001 is a device/codec failure, not a provider HTTP error.
        // Prefer the external software-capable player for new installs; users can
        // still explicitly switch back to ExoPlayer in the Player screen.
        prefs(ctx).getString(KEY_PLAYER, "MX Player")
            ?.takeIf { it in PLAYER_OPTIONS }
            ?: "MX Player"
    fun setPreferredPlayer(ctx: Context, player: String) =
        prefs(ctx).edit().putString(KEY_PLAYER, player.takeIf { it in PLAYER_OPTIONS } ?: "MX Player").apply()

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

    fun getConcurrency(ctx: Context): Int = prefs(ctx).getInt(KEY_CONCURRENCY, 24).coerceIn(2, 50)
    fun setConcurrency(ctx: Context, value: Int) = prefs(ctx).edit().putInt(KEY_CONCURRENCY, value.coerceIn(2, 50)).apply()

    fun getTimeoutSeconds(ctx: Context): Int = prefs(ctx).getInt(KEY_TIMEOUT_SEC, 25).coerceIn(10, 60)
    fun setTimeoutSeconds(ctx: Context, sec: Int) = prefs(ctx).edit().putInt(KEY_TIMEOUT_SEC, sec.coerceIn(10, 60)).apply()

    fun isShuffleHomeCategories(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_SHUFFLE_HOME, false)
    fun setShuffleHomeCategories(ctx: Context, enabled: Boolean) = prefs(ctx).edit().putBoolean(KEY_SHUFFLE_HOME, enabled).apply()

    fun isServerEnabled(ctx: Context, key: String): Boolean {
        val item = SERVERS.firstOrNull { it.key.equals(key, true) }
        val enabled = prefs(ctx).getBoolean("$KEY_SRV_PREFIX${key.lowercase()}", true)
        if (!enabled) return false
        val langPref = MovieFoxProvider.getPreferredLanguage(ctx)
        if (langPref == "HI" || isHindiOnly(ctx)) {
            if (item != null && !item.isCustom && !item.isHindi) return false
        }
        return true
    }

    private fun isImportedCatalogRow(item: ServerItem): Boolean =
        item.tag.equals("JSON/CATALOG", true) || item.tag.equals("INDEX", true)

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

    val PROVIDER_SORT_OPTIONS = listOf("A-Z", "Healthy first", "Fastest", "Custom order")
    fun getProviderSort(ctx: Context): String = prefs(ctx).getString(KEY_PROVIDER_SORT, "A-Z")
        ?.takeIf { it in PROVIDER_SORT_OPTIONS } ?: "A-Z"
    fun setProviderSort(ctx: Context, mode: String) {
        prefs(ctx).edit().putString(KEY_PROVIDER_SORT, mode.takeIf { it in PROVIDER_SORT_OPTIONS } ?: "A-Z").apply()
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
        "/live/indian" to "📡 Indian Live TV",
        "/trending" to "📈 Trending Now",
        "/cinema/spotlight" to "🔥 Cinema Spotlight",
        "/bollywood/hits" to "🎬 Bollywood Blockbusters",
        "/south/cinema" to "⚡ South Indian Cinema",
        "/hollywood/picks" to "🌟 Hollywood Premieres",
        "/tv" to "📺 TV Shows",
        "/series/top" to "🎬 Global Web Series",
        "/ott/zee5" to "🟣 ZEE5 Serials & Originals",
        "/ott/sonyliv" to "🟢 SonyLIV & Sony SAB",
        "/ott/hotstar" to "✨ JioHotstar & Star Serials",
        "/ott/indian_other" to "🇮🇳 Other Indian OTT Series",
        "/anime" to "⛩️ Anime",
        "/dramas" to "🎭 Dramas",
        "/drama/korean" to "💫 Original K-Drama",
        "/drama/chinese" to "🏮 Original C-Drama",
        "/genres" to "🗂️ Genres",
        "/universes" to "🌌 Universes",
        "/studios" to "🏢 Studios & Streaming",
        "/genre/superhero" to "🦸 Superhero",
        "/genre/mind-bending" to "🧠 Mind-Bending",
        "/genre/action" to "💥 Action & Crime Thrillers",
        "/genre/scifi" to "🚀 Sci-Fi & Fantasy Worlds",
        "/genre/horror" to "👁️ Horror & Dark Mystery",
        "/genre/romance" to "❤️ Romance & Feel-Good",
        "/upcoming/soon" to "⏳ Coming Soon"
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
        private var mirrorUiRefreshJob: kotlinx.coroutines.Job? = null
        private var providerQuery = ""
        private var providerStatusFilter = "All servers"
        private var logFilter = "ALL"
        private var healthSort = "Name"
        private var insightTab = "Best"
        private var syncing = false
        private var testingAll = false
        private var providerAdapter: BaseAdapter? = null
        private var providerItems: List<ServerItem> = emptyList()
        private var enabledCount: TextView? = null
        private var testAllButton: TextView? = null
        private var providerEmpty: TextView? = null

        private val theme: ThemePalette get() = getSelectedTheme(ctx)
        private val accent: Int get() = safeColor(theme.primaryHex)
        private val accentHex: String get() = theme.primaryHex
        private val fg = safeColor("#F8FAFC")
        private val muted = safeColor("#94A3B8")

        private val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            clipToOutline = true
            isFocusableInTouchMode = true
            // Inner keyline keeps the panel visibly framed on dark host screens.
            setPadding(dp(ctx, 1), dp(ctx, 1), dp(ctx, 1), dp(ctx, 1))
            elevation = dp(ctx, 18).toFloat()
        }
        private val title = label("MovieFox Studio", 19f, fg, bold = true)
        private val subtitle = label("", 10.5f, muted)
        private val back = label("‹", 28f, fg, true).apply {
            gravity = Gravity.CENTER
            contentDescription = "Back to settings"
            background = GradientDrawable().apply {
                setColor(safeColor("#1B2033"))
                cornerRadius = dpf(ctx, 14f)
                setStroke(1, safeColor("#2E3754"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 40), dp(ctx, 40)).apply { marginEnd = dp(ctx, 10) }
            interactive(this)
            attachPressAnim(this)
            setOnClickListener { navigate("home") }
        }
        private val save = label("✓  Save", 12f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            contentDescription = "Save settings and close"
            setPadding(dp(ctx, 16), dp(ctx, 8), dp(ctx, 16), dp(ctx, 8))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 40))
            interactive(this)
            attachPressAnim(this)
            setOnClickListener {
                safeToast(ctx, "MovieFox settings saved")
                dialog.dismiss()
            }
        }
        private val content = FrameLayout(ctx)
        private val dialog: AlertDialog = AlertDialog.Builder(ctx).create().apply { setView(root, 0, 0, 0, 0) }

        private fun refreshChromeTheme() {
            root.background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    safeColor(theme.gradStart),
                    safeColor(theme.gradMid),
                    safeColor(theme.gradEnd)
                )
            ).apply {
                cornerRadius = dpf(ctx, 24f)
                setStroke(dp(ctx, 1), alphaColor(accentHex, 220))
            }
            root.foreground = GradientDrawable().apply {
                cornerRadius = dpf(ctx, 24f)
                setStroke(dp(ctx, 1), alphaColor("#FFFFFF", 22))
            }
            content.background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(alphaColor("#080B16", 34), Color.TRANSPARENT)
            ).apply { cornerRadius = dpf(ctx, 22f) }
            save.background = neonGradBtn(accentHex, dpf(ctx, 20f))
        }

        private fun bg(hex: String = "#171B2A", radius: Int = 14) = GradientDrawable().apply {
            setColor(safeColor(hex))
            cornerRadius = dpf(ctx, radius.toFloat())
        }

        private fun glassRowBg(highlightAccent: Boolean = false) = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(safeColor("#181D2E"), safeColor("#121624"))
        ).apply {
            cornerRadius = dpf(ctx, 16f)
            setStroke(
                dp(ctx, 1),
                if (highlightAccent) alphaColor(accentHex, 175) else safeColor("#242C44")
            )
        }

        private fun label(value: String, size: Float = 14f, color: Int = fg, bold: Boolean = false) = TextView(ctx).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setLineSpacing(dpf(ctx, 1.5f), 1f)
        }

        private fun interactive(view: View) {
            view.isFocusable = true
            if (android.os.Build.VERSION.SDK_INT >= 23) {
                view.foreground = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(alphaColor(accentHex, 55)), null,
                    GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dpf(ctx, 16f) }
                )
            }
        }

        private fun action(text: String, description: String = text, tintHex: String? = null, onClick: () -> Unit): TextView =
            label(text, 11.8f, if (tintHex != null) Color.WHITE else safeColor("#D6D3FF"), true).apply {
                gravity = Gravity.CENTER
                contentDescription = description
                minHeight = dp(ctx, 42)
                setPadding(dp(ctx, 14), dp(ctx, 6), dp(ctx, 14), dp(ctx, 6))
                background = if (tintHex != null) {
                    neonGradBtn(tintHex, dpf(ctx, 14f))
                } else {
                    GradientDrawable().apply {
                        setColor(safeColor("#1E2338"))
                        cornerRadius = dpf(ctx, 14f)
                        setStroke(1, alphaColor(accentHex, 95))
                    }
                }
                interactive(this)
                attachPressAnim(this)
                setOnClickListener { onClick() }
            }

        private fun column(): LinearLayout = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        private fun card(highlightAccent: Boolean = false): LinearLayout = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(ctx, 62)
            background = glassRowBg(highlightAccent)
            setPadding(dp(ctx, 13), dp(ctx, 11), dp(ctx, 13), dp(ctx, 11))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(ctx, 8)
            }
        }

        private fun copyColumn(row: LinearLayout, heading: String, detail: String = ""): LinearLayout {
            val col = column().apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(ctx, 8)
                }
                addView(label(heading, 14f, fg, true))
                if (detail.isNotBlank()) addView(label(detail, 11.2f, muted).apply { setPadding(0, dp(ctx, 3), 0, 0) })
            }
            row.addView(col)
            return col
        }

        private fun section(parent: LinearLayout, text: String, barHex: String = accentHex) {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(ctx, 2), dp(ctx, 16), 0, dp(ctx, 8))
            }
            row.addView(View(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(dp(ctx, 3), dp(ctx, 13)).apply { marginEnd = dp(ctx, 8) }
                background = GradientDrawable().apply {
                    setColor(safeColor(barHex))
                    cornerRadius = dpf(ctx, 3f)
                }
            })
            row.addView(label(text.uppercase(Locale.US), 10.5f, safeColor("#94A3B8"), true).apply {
                letterSpacing = 0.09f
            })
            parent.addView(row)
        }

        private fun note(parent: LinearLayout, text: String) {
            parent.addView(label(text, 11.5f, muted).apply {
                setPadding(dp(ctx, 4), dp(ctx, 6), dp(ctx, 4), dp(ctx, 10))
            })
        }

        // High-Level Luxury Branded Poster Showcase + Live Telemetry Dock + Quick Actions
        private fun buildUniquePosterHeroCard(showQuickBar: Boolean = true): LinearLayout {
            val wrap = column()
            val t = theme
            val badgeTxt = getUiPosterBadge(ctx)
            val titleTxt = getUiPosterTitle(ctx)
            val subTxt = getUiPosterSubtitle(ctx)
            val customUrl = getCustomBannerThumbnailUrl(ctx)
            val enabledSrvs = SERVERS.count { isServerEnabled(ctx, it.key) }
            val cfServers = getCfProtectedServers(ctx)
            val cfVerified = cfServers.count { isDomainCfVerified(ctx, getEffectiveDomain(ctx, it)) }
            val langCode = MovieFoxProvider.getPreferredLanguage(ctx)

            val heroCard = FrameLayout(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 174)).apply {
                    topMargin = dp(ctx, 10)
                    bottomMargin = dp(ctx, 8)
                }
                background = GradientDrawable().apply {
                    setColor(safeColor("#101322"))
                    cornerRadius = dpf(ctx, 20f)
                    setStroke(dp(ctx, 1), alphaColor(t.primaryHex, 185))
                }
                clipToOutline = true
            }

            val backdropIv = ImageView(ctx).apply {
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(createUniquePosterBitmap(760, 340, t, "MF"))
            }
            heroCard.addView(backdropIv)

            heroCard.addView(View(ctx).apply {
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                background = GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(alphaColor("#080A12", 232), alphaColor("#0B0E1A", 165), alphaColor("#080A12", 95))
                )
            })

            val overlay = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12))
            }

            // Left vertical 4K HD portrait poster card
            val posterFrame = FrameLayout(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(dp(ctx, 92), dp(ctx, 138)).apply { marginEnd = dp(ctx, 14) }
                background = GradientDrawable().apply {
                    cornerRadius = dpf(ctx, 14f)
                    setStroke(dp(ctx, 2), alphaColor(t.primaryHex, 215))
                    setColor(safeColor("#15192B"))
                }
                clipToOutline = true
            }
            val defaultIconBmp = getDefaultPosterIconBitmap()
            val miniPosterIv = ImageView(ctx).apply {
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                scaleType = ImageView.ScaleType.CENTER_CROP
                setImageBitmap(defaultIconBmp ?: createUniquePosterBitmap(240, 360, t, "MF"))
            }
            val posterScrim = View(ctx).apply {
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 36), Gravity.BOTTOM)
                background = GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(Color.TRANSPARENT, alphaColor("#070912", 225))
                )
            }
            val posterTag = label("4K • UHD", 8.5f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER
                background = neonGradBtn(t.primaryHex, dpf(ctx, 7f))
                setPadding(dp(ctx, 7), dp(ctx, 2), dp(ctx, 7), dp(ctx, 2))
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                ).apply { bottomMargin = dp(ctx, 6) }
            }
            posterFrame.addView(miniPosterIv)
            posterFrame.addView(posterScrim)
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
            textCol.addView(label(badgeTxt, 8.6f, safeColor("#DDD6FE"), true).apply {
                letterSpacing = 0.09f
                background = tintBadgeBg(t.primaryHex, dpf(ctx, 8f), 70, 165)
                setPadding(dp(ctx, 8), dp(ctx, 3), dp(ctx, 8), dp(ctx, 3))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(ctx, 6)
                }
            })
            textCol.addView(label(titleTxt, 15.2f, Color.WHITE, true).apply {
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            })
            textCol.addView(label(subTxt, 10.6f, safeColor("#CBD5E1")).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(ctx, 3), 0, dp(ctx, 9))
            })

            val pillRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            fun miniPill(txt: String, hex: String) = label(txt, 8.2f, safeColor(hex), true).apply {
                isSingleLine = true
                background = tintBadgeBg(hex, dpf(ctx, 7f), 46, 125)
                setPadding(dp(ctx, 5), dp(ctx, 2), dp(ctx, 5), dp(ctx, 2))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(ctx, 4)
                }
            }
            pillRow.addView(miniPill("⚡ $enabledSrvs/${SERVERS.size}", "#38BDF8"))
            pillRow.addView(miniPill("🛡 $cfVerified/${cfServers.size}", "#34D399"))
            pillRow.addView(miniPill("🌐 $langCode", "#FBBF24"))
            pillRow.addView(miniPill(if (isShowAllAudio(ctx)) "🎧 ALL AUDIO" else "🎧 $langCode", "#22D3EE"))
            textCol.addView(HorizontalScrollView(ctx).apply {
                isHorizontalScrollBarEnabled = false
                addView(pillRow)
            })

            overlay.addView(posterFrame)
            overlay.addView(textCol)
            heroCard.addView(overlay)
            interactive(heroCard)
            attachPressAnim(heroCard)
            heroCard.setOnClickListener { navigate("posters") }
            wrap.addView(heroCard)

            if (showQuickBar) {
                val quickRow = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = dp(ctx, 4)
                    }
                }
                fun quickChip(txt: String, hex: String, onTap: () -> Unit) = label(txt, 10f, safeColor(hex), true).apply {
                    gravity = Gravity.CENTER
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                    background = tintBadgeBg(hex, dpf(ctx, 12f), 34, 105)
                    setPadding(dp(ctx, 6), dp(ctx, 8), dp(ctx, 6), dp(ctx, 8))
                    layoutParams = LinearLayout.LayoutParams(0, dp(ctx, 36), 1f).apply {
                        marginEnd = dp(ctx, 6)
                    }
                    interactive(this)
                    attachPressAnim(this)
                    setOnClickListener { onTap() }
                }
                quickRow.addView(quickChip("⚡ Servers", "#38BDF8") { navigate("providers") })
                quickRow.addView(quickChip("🛡 Shield", "#34D399") { navigate("cloudflare") })
                quickRow.addView(quickChip("🎧 Audio", "#22D3EE") { navigate("subtitles") })
                quickRow.addView(quickChip("🎨 Theme", "#C084FC") { navigate("theme") }.apply {
                    (layoutParams as LinearLayout.LayoutParams).marginEnd = 0
                })
                wrap.addView(quickRow)
            }
            return wrap
        }

        private fun nav(
            parent: LinearLayout,
            text: String,
            detail: String,
            symbol: String = "",
            iconHex: String = accentHex,
            badge: String = "",
            onClick: () -> Unit
        ) {
            val row = card()
            if (symbol.isNotEmpty()) row.addView(label(symbol, 16f, safeColor(iconHex), true).apply {
                gravity = Gravity.CENTER
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                background = tintBadgeBg(iconHex, dpf(ctx, 12f), 42, 115)
                layoutParams = LinearLayout.LayoutParams(dp(ctx, 38), dp(ctx, 38)).apply { marginEnd = dp(ctx, 11) }
            })
            copyColumn(row, text, detail)
            if (badge.isNotBlank()) {
                row.addView(label(badge, 9.5f, safeColor(iconHex), true).apply {
                    background = tintBadgeBg(iconHex, dpf(ctx, 8f), 38, 95)
                    setPadding(dp(ctx, 7), dp(ctx, 3), dp(ctx, 7), dp(ctx, 3))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        marginEnd = dp(ctx, 8)
                    }
                })
            }
            row.addView(label("›", 20f, muted).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO })
            interactive(row)
            attachPressAnim(row)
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
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(accent, safeColor("#94A3B8"))
                )
                trackTintList = android.content.res.ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(alphaColor(accentHex, 120), safeColor("#2A3248"))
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
            textSize = 13.5f
            setTextColor(fg)
            setHintTextColor(muted)
            isSingleLine = true
            minHeight = dp(ctx, 46)
            background = GradientDrawable().apply {
                setColor(safeColor("#0F1320"))
                cornerRadius = dpf(ctx, 12f)
                setStroke(dp(ctx, 1), safeColor("#29324D"))
            }
            setPadding(dp(ctx, 13), dp(ctx, 10), dp(ctx, 13), dp(ctx, 10))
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
            val body = column().apply { setPadding(dp(ctx, 14), 0, dp(ctx, 14), dp(ctx, 18)) }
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
            popup.window?.setLayout(minOf((ctx.resources.displayMetrics.widthPixels * 0.89f).toInt(), dp(ctx, 440)), ViewGroup.LayoutParams.WRAP_CONTENT)
            return popup
        }

        private fun popupBox(text: String): LinearLayout = column().apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(safeColor("#151A2B"), safeColor("#0E121E"))
            ).apply {
                cornerRadius = dpf(ctx, 22f)
                setStroke(dp(ctx, 1), alphaColor(accentHex, 140))
            }
            setPadding(dp(ctx, 20), dp(ctx, 20), dp(ctx, 20), dp(ctx, 16))
            addView(label(text, 18f, fg, bold = true).apply { setPadding(0, 0, 0, dp(ctx, 14)) })
        }

        private fun choose(title: String, values: List<String>, selected: String, change: (String) -> Unit) {
            val box = popupBox(title)
            val options = column()
            lateinit var popup: AlertDialog
            values.forEach { value ->
                options.addView(RadioButton(ctx).apply {
                    text = value; textSize = 14f; setTextColor(fg); minHeight = dp(ctx, 46)
                    isChecked = value == selected
                    buttonTintList = android.content.res.ColorStateList.valueOf(accent)
                    setOnClickListener { change(value); popup.dismiss(); navigate(screen) }
                })
            }
            box.addView(ScrollView(ctx).apply { addView(options) }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                minOf(dp(ctx, values.size * 46), (ctx.resources.displayMetrics.heightPixels * 0.5f).toInt())
            ))
            box.addView(action("Cancel") { popup.dismiss() }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 42)).apply { topMargin = dp(ctx, 10) }
            })
            popup = presentPopup(box)
        }

        private fun confirm(title: String, message: String, button: String, action: () -> Unit) {
            val box = popupBox(title)
            note(box, message)
            lateinit var popup: AlertDialog
            box.addView(this.action(button, tintHex = "#E11D48") { action(); popup.dismiss() }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 42)).apply { bottomMargin = dp(ctx, 8) }
            })
            box.addView(this.action("Cancel") { popup.dismiss() }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 42))
            })
            popup = presentPopup(box)
        }

        private fun serverIssueDetails(srv: ServerItem) {
            val health = getServerHealth(srv.key)
            val check = mirrorRouter.state(srv.key)
            val status = health?.status ?: check?.status ?: "NOT CHECKED"
            val code = health?.httpCode ?: check?.code ?: 0
            val state = status.uppercase()
            val reason: String
            val next: String
            when {
                code == 401 || state.contains("AUTH") || state.contains("API ERROR") -> {
                    reason = "API authentication or registration may have failed. A homepage check cannot confirm a signed API works."
                    next = "Check the API response in Logs. Token, signing or registration code may need an update; changing only the domain may not help."
                }
                code == 429 || state.contains("RATE LIMIT") -> {
                    reason = "The website is limiting requests."
                    next = "Wait before retrying. Avoid repeated checks; use Details to pin a verified domain only when confirmed."
                }
                code == 403 || state.contains("VERIFICATION") || state.startsWith("CF ") -> {
                    reason = "Access is blocked or browser verification is required. HTTP 403 alone does not prove Cloudflare is the cause."
                    next = "Open Verify website and inspect Logs for the response; automatic mirrors are disabled in this build."
                }
                code == 406 -> {
                    reason = "The server rejected the request format or client headers."
                    next = "Inspect the API response. The provider's request headers or protocol may need updating."
                }
                state.contains("PARKED") || state.contains("MISMATCH") || state.contains("REDIRECT") -> {
                    reason = "This address did not verify as the expected provider website."
                    next = "Pin a confirmed provider domain manually. Automatic switching is disabled; do not mark this page as working."
                }
                code == 404 -> {
                    reason = "The requested page or endpoint was not found. An API root can return 404 even when its real endpoints work."
                    next = "Check the request path in Logs. A missing movie or episode alone does not mean the whole server is down."
                }
                code in 500..599 -> {
                    reason = "The service or its upstream host returned a server error (HTTP $code)."
                    next = "Try a verified mirror or retry later. An upstream outage cannot always be fixed inside MovieFox."
                }
                state.contains("TIMEOUT") || state.contains("NETWORK") || state == "DOWN" -> {
                    reason = "The request could not reach the site or complete in time. This can be a network, DNS, ISP or remote-server problem."
                    next = "Check connectivity and inspect Logs to distinguish DNS errors from timeouts."
                }
                state.contains("NO LINK") || state.contains("EMPTY") || state.contains("NO RESULT") -> {
                    reason = "No usable result or stream was returned for this request."
                    next = "Try another title. If several titles fail, the search parser, API or extractor needs investigation."
                }
                health?.isHealthy == true || check?.url != null -> {
                    reason = "A site or API response was received. This does not confirm video or audio playback."
                    next = "If playback fails, open Logs after trying the movie. The embed extractor, signed stream URL, headers or audio tracks may be the problem."
                }
                health == null && check == null -> {
                    reason = "No check has been recorded yet."
                    next = "Tap Check again to inspect this provider. Then try a title to test playback separately."
                }
                else -> {
                    reason = "The available status is not enough to identify the cause."
                    next = "Open Logs after reproducing the failure; use the exact response instead of guessing a new domain."
                }
            }
            val box = popupBox("${srv.name} · Problem & fix")
            val domain = getEffectiveDomain(ctx, srv)
            note(box, "${runCatching { URL(domain).host }.getOrDefault("")}\n$status${if (code > 0) " · HTTP $code" else ""}")
            note(box, "Last check: ${health?.updatedAt?.takeIf { it.isNotBlank() } ?: mirrorStatusLine(srv.key)}")
            box.addView(label("WHAT THIS MEANS", 11f, safeColor("#FBBF24"), true))
            note(box, reason)
            box.addView(label("WHAT TO TRY", 11f, safeColor("#5EEAD4"), true))
            note(box, next)
            lateinit var popup: AlertDialog
            fun button(title: String, action: () -> Unit) {
                box.addView(this.action(title) { popup.dismiss(); action() }.apply {
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 44)).apply { bottomMargin = dp(ctx, 6) }
                })
            }
            button("Check again") { scope.launch { runProbe(srv); if (dialog.isShowing) serverIssueDetails(srv) } }
            if (srv.key in autoWebsiteKeys) button("Mirrors & domain mode") { editMovedDomainDialog(srv) }
            if (code == 403 || state.contains("VERIFICATION") || state.startsWith("CF ")) button("Verify website") {
                openCfBypassWindow(ctx, srv.name, domain) { if (dialog.isShowing) refreshProviderRows() }
            }
            button("Open diagnostic logs") { navigate("logs") }
            button("Close") { }
            popup = presentPopup(box)
        }

        private fun editMovedDomainDialog(srv: ServerItem) {
            val box = popupBox("${srv.name} Domain")
            note(box, if (isDomainPinned(srv.key)) "PINNED · This domain stays fixed until you change it manually."
                else "FIXED · Automatic switching is disabled. API and manifest addresses stay separate.")
            note(box, "Active: ${runCatching { URL(getEffectiveDomain(ctx, srv)).host }.getOrDefault("")}\n${mirrorStatusLine(srv.key)}")
            val domInput = input("https://new-domain.com/", getEffectiveDomain(ctx, srv))
            domInput.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            box.addView(domInput)
            val candidateDomains = getAllCandidateDomains(ctx, srv.key) + srv.mirrorUrls
            if (candidateDomains.isNotEmpty()) {
                val mirrorRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
                candidateDomains.distinct().forEach { mUrl ->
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
            box.addView(action("Save & pin domain", tintHex = accentHex) {
                val raw = domInput.text.toString().trim()
                val fixed = if (raw.startsWith("http")) raw else "https://$raw"
                if (isBlockedRepoUrl(fixed) || MovieFoxMirrorPolicy.root(fixed) == null) {
                    domInput.error = "Enter a website origin, e.g. https://example.com (no path/query)"
                } else {
                    pinDomain(ctx, srv.key, fixed)
                    safeToast(ctx, "${srv.name} pinned — Auto will not replace it")
                    popup.dismiss()
                    navigate(screen)
                }
            }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 42)).apply { bottomMargin = dp(ctx, 8) }
            })
            box.addView(action("Cancel") { popup.dismiss() }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 42))
            })
            popup = presentPopup(box)
            popup.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }

        fun show() {
            refreshChromeTheme()
            val titleStack = column().apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(title)
                addView(subtitle)
            }
            val toolbar = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 10))
                background = GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(alphaColor("#12172A", 225), alphaColor(accentHex, 42), alphaColor("#12172A", 225))
                ).apply {
                    cornerRadius = dpf(ctx, 19f)
                    setStroke(dp(ctx, 1), alphaColor(accentHex, 95))
                }
                elevation = dp(ctx, 3).toFloat()
                addView(back)
                addView(titleStack)
                addView(save)
            }
            root.addView(toolbar)
            root.addView(
                View(ctx).apply {
                    background = GradientDrawable(
                        GradientDrawable.Orientation.LEFT_RIGHT,
                        intArrayOf(Color.TRANSPARENT, alphaColor(accentHex, 130), Color.TRANSPARENT)
                    )
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1))
            )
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
                setLayout(minOf((metrics.widthPixels * 0.94f).toInt(), dp(ctx, 560)), (metrics.heightPixels * 0.86f).toInt())
                setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                setDimAmount(0.72f)
            }
            navigate("home")
        }

        private fun navigate(destination: String) {
            val previousScroll = if (screen == destination) (content.getChildAt(0) as? ScrollView)?.scrollY ?: 0 else 0
            screen = destination
            refreshChromeTheme()
            content.removeAllViews()
            providerAdapter = null
            enabledCount = null
            testAllButton = null
            providerEmpty = null

            val (hdrTitle, hdrSub) = when (destination) {
                "providers" -> "MovieFox Servers" to "${SERVERS.count { isServerEnabled(ctx, it.key) }} active • all sources stay inside MovieFox"
                "order" -> "Provider Priority" to "Arrange request order for fastest links"
                "extractors" -> "Sub-Servers & Hosts" to "${EXTRACTORS.count { isExtractorEnabled(ctx, it.key) }}/${EXTRACTORS.size} hosts active • Toggle GDFlix / HubCloud"
                "filters" -> "Stream Filters" to "Quality caps, CAM filter, file size & audio rules"
                "links" -> "Link Appearance" to "Live preview, presets, emoji format & tag toggles"
                "player" -> "Preferred Player" to "Default playback engine"
                "repos" -> "Stremio / Nuvio Addons" to "External manifest.json stream sources"
                "debrid" -> "Febbox / Debrid Account" to "Token & API configuration for fast links"
                "cloudflare" -> "Cloudflare Shield" to "Verify CF-protected domains only"
                "posters" -> "Posters & Artwork" to "Live preview, rating badges, anime style & quality"
                "sections" -> "Home Categories" to "${HOME_SECTIONS.size} clean rows • Live TV, Indian OTT & Catalog"
                "language" -> "Content Language" to "19 Indian, Asian & Global languages"
                "subtitles" -> "Audio & Subtitles" to "All audio tracks, title-match audio & Wyzie API"
                "speed" -> "Speed & Smart Loading" to "Parallel sliders, per-provider timeout & pause failing"
                "insights" -> "Provider Insights" to "Real playback hit rates, fastest & problem servers"
                "recent" -> "Recent Link Searches" to "First-link timing, link counts & top sources"
                "health" -> "Server Health" to "Probe fixed domains • no automatic switching"
                "logs" -> "Live Diagnostics" to "Real-time search, link & error logs"
                "backup" -> "Backup & Restore" to "Export or restore your full MovieFox setup"
                "theme" -> "Studio Theme" to "Choose your dark luxury accent"
                else -> "MovieFox Studio" to "Ultra Core • ${SERVERS.count { isServerEnabled(ctx, it.key) }}/${SERVERS.size} active servers"
            }
            title.text = hdrTitle
            subtitle.text = hdrSub
            back.visibility = if (destination == "home") View.GONE else View.VISIBLE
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
                "debrid" -> debridAccount()
                "cloudflare" -> cloudflare()
                "posters" -> posters()
                "sections" -> homeSections()
                "language" -> languages()
                "subtitles" -> subtitles()
                "speed" -> speed()
                "insights" -> providerInsights()
                "recent" -> recentSearches()
                "health" -> health()
                "logs" -> logs()
                "backup" -> backupRestore()
                "theme" -> themes()
                else -> home()
            }
            if (previousScroll > 0) (content.getChildAt(0) as? ScrollView)?.let { scroll ->
                scroll.post { scroll.scrollTo(0, previousScroll) }
            }
        }

        private fun home() {
            val p = scrollPage()
            p.addView(buildUniquePosterHeroCard(showQuickBar = true))
            val cfList = getCfProtectedServers(ctx)
            val cfDone = cfList.count { isDomainCfVerified(ctx, getEffectiveDomain(ctx, it)) }
            val enabledSrvs = SERVERS.count { isServerEnabled(ctx, it.key) }
            val addonCount = getCs3Repos(ctx).count { it.enabled }
            val insightsCount = getProviderInsights(ctx).values.count { it.hits > 0 }
            val recentCount = getRecentLinkSearches(ctx).size

            section(p, "Streaming Engine", "#38BDF8")
            nav(p, "MovieFox Servers", "$enabledSrvs active • ${SERVERS.size} supplied sources in one list", "▦", "#38BDF8", "$enabledSrvs ON") {
                providerQuery = ""
                navigate("providers")
            }
            nav(p, "Sub-Servers (GDFlix / Hosts)", "Separate toggles & live tester for GDFlix, HubCloud, VCloud, Pixeldrain & ${EXTRACTORS.size} hosts", "↗", "#818CF8", "${EXTRACTORS.count { isExtractorEnabled(ctx, it.key) }}/${EXTRACTORS.size}") { navigate("extractors") }
            nav(p, "Link Filters", "4K/1080p/720p, hide CAM, max GB, H.264 & audio rules", "≡", "#A855F7") { navigate("filters") }
            nav(p, "Link Appearance", "${getLinkPreset(ctx)} • ${getLinkAppearanceStyle(ctx)} • Emoji tags & live preview", "Aa", "#EC4899", getLinkAppearanceStyle(ctx)) { navigate("links") }
            nav(p, "Player", getPreferredPlayer(ctx), "▷", "#F59E0B") { navigate("player") }

            section(p, "Account & Addons", "#A855F7")
            nav(p, "Stremio / Nuvio Addons", "Add external Stremio stream/subtitle manifest addons", "🧩", "#34D399", if (addonCount > 0) "$addonCount ON" else "ADD") { navigate("repos") }
            nav(p, "Febbox / Debrid Account", if (getDebridToken(ctx).isNotBlank()) "Token saved • ready for fast direct links" else "Paste Febbox / Debrid cookie or API token", "🔑", "#F59E0B", if (getDebridToken(ctx).isNotBlank()) "SET" else "") { navigate("debrid") }

            section(p, "Cloudflare Shield", "#10B981")
            nav(p, "Cloudflare Checks", "Verify only CF-protected websites (zero GitHub links)", "🛡", "#10B981", "$cfDone/${cfList.size}") { navigate("cloudflare") }

            section(p, "Catalog, Posters & Languages", "#F43F5E")
            nav(p, "Poster Gallery & Artwork", "${getPosterStyle(ctx)} • ${getPosterProvider(ctx)} • ${getPosterQuality(ctx)}", "▧", "#F43F5E", "4K") { navigate("posters") }
            nav(p, "Home Categories", "Live TV, ZEE5, SonyLIV/SAB, Hotstar & ${HOME_SECTIONS.size} clean rows", "⌂", "#FB923C", "${getHomeSections(ctx).size}") { navigate("sections") }
            nav(p, "Content Language", "${languageName(MovieFoxProvider.getPreferredLanguage(ctx))} • 19 languages + Others", "◎", "#FBBF24", MovieFoxProvider.getPreferredLanguage(ctx)) { navigate("language") }
            nav(p, "Audio & Captions", "Show all audio + Title-match audio + Wyzie subtitles", "♫", "#22D3EE", if (isShowAllAudio(ctx)) "ALL" else "FILTER") { navigate("subtitles") }

            section(p, "Smart Loading & Diagnostics", "#6C63FF")
            nav(p, "Speed & Failover", "${getConcurrency(ctx)} parallel • ${getTimeoutSeconds(ctx)}s timeout • visual sliders", "ϟ", "#38BDF8", "${getConcurrency(ctx)}x") { navigate("speed") }
            nav(p, "Provider Insights", "Which providers actually deliver links, ranked live", "📊", "#10B981", if (insightsCount > 0) "$insightsCount LIVE" else "NEW") { navigate("insights") }
            nav(p, "Recent Link Searches", "Time to first link, link counts & best sources per title", "🕒", "#818CF8", if (recentCount > 0) "$recentCount" else "") { navigate("recent") }
            nav(p, "Server Health", "Probe fixed domains • no automatic switching", "▥", "#34D399") { navigate("health") }
            nav(p, "Live Activity Logs", "Inspect search, link & error telemetry", "◷", "#94A3B8") { navigate("logs") }

            section(p, "Personalization & Backup", "#C084FC")
            nav(p, "Studio Color Theme", "7 dark luxury palettes", "◐", "#A78BFA", theme.name) { navigate("theme") }
            nav(p, "Backup & Restore", "Copy your MovieFox settings or restore from JSON", "💾", "#38BDF8") { navigate("backup") }
        }

        private fun refreshProviderRows() {
            providerItems = visibleProviders()
            providerAdapter?.notifyDataSetChanged()
            enabledCount?.text = "${SERVERS.count { isServerEnabled(ctx, it.key) }} active • ${SERVERS.size} MovieFox servers • no separate provider groups"
            providerEmpty?.visibility = if (providerItems.isEmpty()) View.VISIBLE else View.GONE
        }

        private fun visibleProviders(): List<ServerItem> {
            val order = getServerOrder(ctx).withIndex().associate { it.value to it.index }
            val filtered = SERVERS.filter { srv ->
                val dom = getEffectiveDomain(ctx, srv)
                val textMatch = providerQuery.isBlank() || "${srv.name} ${srv.tag} ${srv.category} $dom".contains(providerQuery, true)
                val health = getServerHealth(srv.key)
                val statusMatch = when (providerStatusFilter) {
                    "Reachable" -> health?.isHealthy == true
                    "Playback test needed" -> health?.status == "PLAYBACK TEST NEEDED" || (health == null && srv.key.startsWith("cs3_"))
                    "Timeout / error" -> health != null && !health.isHealthy && health.status != "PLAYBACK TEST NEEDED"
                    "Not checked" -> health == null
                    else -> true
                }
                textMatch && statusMatch
            }
            return when (getProviderSort(ctx)) {
                "Healthy first" -> filtered.sortedWith(compareBy<ServerItem> { getServerHealth(it.key)?.isHealthy != true }.thenBy { it.name.lowercase(Locale.US) })
                "Fastest" -> filtered.sortedWith(compareBy<ServerItem> { getServerHealth(it.key)?.latencyMs?.takeIf { ms -> ms >= 0 } ?: Long.MAX_VALUE }.thenBy { it.name.lowercase(Locale.US) })
                "Custom order" -> filtered.sortedBy { order[it.key] ?: Int.MAX_VALUE }
                else -> filtered.sortedBy { it.name.lowercase(Locale.US) }
            }
        }

        private fun providers() {
            mirrorUiRefreshJob?.cancel()
            mirrorUiRefreshJob = scope.launch {
                while (dialog.isShowing && screen == "providers") {
                    kotlinx.coroutines.delay(2_000L)
                    if (dialog.isShowing && screen == "providers") refreshProviderRows()
                }
            }
            val list = ListView(ctx).apply {
                divider = ColorDrawable(Color.TRANSPARENT); dividerHeight = dp(ctx, 6)
                isVerticalScrollBarEnabled = false
                setPadding(dp(ctx, 14), 0, dp(ctx, 14), dp(ctx, 14)); clipToPadding = false
            }
            val header = column()
            val automationCard = column().apply {
                background = bg("#102B35", 18)
                setPadding(dp(ctx, 14), dp(ctx, 14), dp(ctx, 14), dp(ctx, 10))
            }
            automationCard.addView(label("FIXED URL MODE", 11f, safeColor("#5EEAD4"), true))
            automationCard.addView(label("Original domains stay pinned", 18f, fg, true))
            note(automationCard, "Automatic domain recovery is disabled. Each provider keeps its original main URL; use Details → Save & pin domain only when you have verified a replacement.")
            header.addView(automationCard)
            enabledCount = label("", 11.5f, muted).apply { setPadding(0, dp(ctx, 10), 0, dp(ctx, 10)) }
            header.addView(enabledCount)
            val search = input("Search providers or domains (e.g. hdhub4u, castle, showbox)", providerQuery)
            header.addView(search)
            nav(header, "Server status", providerStatusFilter, "◉", "#34D399") {
                choose("Show servers", listOf("All servers", "Reachable", "Playback test needed", "Timeout / error", "Not checked"), providerStatusFilter) {
                    providerStatusFilter = it
                    refreshProviderRows()
                }
            }
            nav(header, "Provider order", getProviderSort(ctx), "A–Z", "#38BDF8") {
                choose("Provider order", PROVIDER_SORT_OPTIONS, getProviderSort(ctx)) {
                    setProviderSort(ctx, it)
                    refreshProviderRows()
                }
            }
            val actions = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            actions.addView(action("All ON") {
                visibleProviders().forEach { setServerEnabled(ctx, it.key, true) }
                refreshProviderRows()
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
            testAllButton = action(if (testingAll) "Testing…" else "Refresh & check", tintHex = accentHex) { testAll() }.apply {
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
                            setPadding(dp(ctx, 10), dp(ctx, 12), dp(ctx, 10), dp(ctx, 12))
                            layoutParams = AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        }
                        val cb = check(false, "") {}
                        val name = label("", 13.5f, fg, true)
                        val hostTv = label("", 10.2f, muted)
                        val status = label("", 10f, fg, true)
                        val col = column().apply {
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                            addView(name); addView(hostTv); addView(status)
                        }
                        val domainBtn = action("MIRRORS") {}.apply {
                            textSize = 10f
                            setPadding(dp(ctx, 8), dp(ctx, 4), dp(ctx, 8), dp(ctx, 4))
                            background = bg("#1A1F33", 10)
                            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 34)).apply { marginEnd = dp(ctx, 4) }
                        }
                        val test = action("TEST") {}.apply {
                            textSize = 10.5f
                            setTextColor(safeColor("#34D399")); background = ColorDrawable(Color.TRANSPARENT)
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
                    val displayDomain = if (activeDom.isBlank()) "CS3 main URL in bundled payload" else activeDom
                    val cfTag = if (srv.requiresCf) " • CF" else ""
                    val mirrorTag = if (srv.mirrorUrls.isNotEmpty()) " • +${srv.mirrorUrls.size} clones" else ""
                    val realTitle = srv.name.replace(Regex("\\s*\\((?:Multi|Movies Only)\\)"), "").trim()
                    holder.name.text = "$realTitle  [${srv.tag}]$cfTag"
                    val mode = if (srv.key !in autoWebsiteKeys) "API / FIXED" else if (isDomainPinned(srv.key)) "PINNED" else "FIXED"
                    holder.host.text = "$mode · $displayDomain$mirrorTag"

                    val h = getServerHealth(srv.key)
                    val busy = srv.key in busyProviders
                    holder.status.contentDescription = "Problem and fix for ${srv.name}"
                    holder.status.setOnClickListener { serverIssueDetails(srv) }
                    holder.status.visibility = View.VISIBLE
                    holder.status.text = if (busy) "Checking fixed domain…" else if (srv.key in autoWebsiteKeys) mirrorStatusLine(srv.key)
                        else h?.let { "${it.status} · ${it.latencyMs} ms · ${it.updatedAt}" } ?: "Not checked yet"
                    holder.status.setTextColor(safeColor(
                        if (busy) "#FBBF24" else if (h?.status == "PLAYBACK TEST NEEDED") "#A78BFA"
                        else if (h?.isHealthy == true) "#67E8F9" else if (h == null) "#94A3B8" else "#FCA5A5"
                    ))

                    holder.domainBtn.text = when {
                        srv.key.equals("4khdhub", true) -> "MAIN URL"
                        srv.key in autoWebsiteKeys -> "MIRRORS (${srv.mirrorUrls.size})"
                        else -> "DOMAIN"
                    }
                    holder.domainBtn.visibility = if (srv.tag.equals("MANIFEST", true)) View.GONE else View.VISIBLE
                    holder.domainBtn.setOnClickListener { editMovedDomainDialog(srv) }

                    holder.test.text = "DETAILS"
                    holder.test.contentDescription = "Show ${srv.name} problem and fix"
                    holder.test.isEnabled = !busy
                    holder.test.setOnClickListener { serverIssueDetails(srv) }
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
            val catalogFilter = providerQuery.contains("JSON/CATALOG", true) || providerQuery.contains("INDEX", true)
            val targets = if (screen == "providers") {
                visibleProviders().filter { catalogFilter || !isImportedCatalogRow(it) }
            } else {
                SERVERS.filterNot { isImportedCatalogRow(it) }
            }
            scope.launch {
                try { refreshMirrorRegistry(force = true); supervisorScope { targets.map { async { runProbe(it) } }.awaitAll() } }
                finally {
                    testingAll = false
                    if (dialog.isShowing) {
                        testAllButton?.text = "Test all fixed domains"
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
                    }.apply {
                        layoutParams = LinearLayout.LayoutParams(dp(ctx, 40), dp(ctx, 38)).apply { marginStart = dp(ctx, 4) }
                        isEnabled = index + delta in keys.indices
                        alpha = if (isEnabled) 1f else 0.25f
                    })
                }
                p.addView(row)
            }
        }

        private fun extractors() {
            val p = scrollPage()
            val onCount = EXTRACTORS.count { isExtractorEnabled(ctx, it.key) }
            note(p, "$onCount / ${EXTRACTORS.size} sub-servers enabled. Turn OFF broken hosts (like GDFlix if blocked on your ISP) or tap TEST to check live reachability.")

            val actRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            actRow.addView(action("All ON") {
                EXTRACTORS.forEach { setExtractorEnabled(ctx, it.key, true) }
                navigate("extractors")
            }.apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 40)).apply { marginEnd = dp(ctx, 6) } })
            actRow.addView(action("OFF GDFlix") {
                setExtractorEnabled(ctx, "gdflix", false)
                setExtractorEnabled(ctx, "gdlink", false)
                safeToast(ctx, "GDFlix & GDLink turned OFF")
                navigate("extractors")
            }.apply {
                setTextColor(safeColor("#FCA5A5"))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 40)).apply { marginEnd = dp(ctx, 6) }
            })
            actRow.addView(action("Disable dead hosts") {
                var off = 0
                EXTRACTORS.forEach { ext ->
                    val h = getSubServerHealth(ext.key)
                    if (h != null && !h.isHealthy && isExtractorEnabled(ctx, ext.key)) {
                        setExtractorEnabled(ctx, ext.key, false)
                        off++
                    }
                }
                safeToast(ctx, if (off > 0) "Disabled $off non-working sub-servers" else "Tap Test hosts first")
                navigate("extractors")
            }.apply {
                setTextColor(safeColor("#FBBF24"))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 40)).apply { marginEnd = dp(ctx, 6) }
            })
            actRow.addView(action("Test hosts", tintHex = accentHex) {
                scope.launch {
                    safeToast(ctx, "Testing ${EXTRACTORS.size} sub-servers…")
                    supervisorScope { EXTRACTORS.map { async { probeSubServerLive(it) } }.awaitAll() }
                    if (dialog.isShowing && screen == "extractors") navigate("extractors")
                }
            }.apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 40)) })
            p.addView(HorizontalScrollView(ctx).apply {
                isHorizontalScrollBarEnabled = false
                addView(actRow)
                setPadding(0, 0, 0, dp(ctx, 10))
            })

            EXTRACTORS.forEach { ext ->
                val h = getSubServerHealth(ext.key)
                val row = card(highlightAccent = isExtractorEnabled(ctx, ext.key) && ext.key == "gdflix")
                val cb = check(isExtractorEnabled(ctx, ext.key), "Enable ${ext.name}") {
                    setExtractorEnabled(ctx, ext.key, it)
                }
                row.addView(cb)
                val statusStr = h?.let { " • ${it.status} (${it.latencyMs}ms)" }.orEmpty()
                val detail = buildString {
                    append(ext.hosts)
                    if (ext.note.isNotBlank()) append("\n${ext.note}")
                    if (statusStr.isNotBlank()) append(statusStr)
                }
                copyColumn(row, "${ext.name}  [${ext.tag}]", detail)
                val testBtn = action("TEST") {
                    scope.launch {
                        probeSubServerLive(ext)
                        if (dialog.isShowing && screen == "extractors") navigate("extractors")
                    }
                }.apply {
                    textSize = 10.5f
                    setTextColor(safeColor(if (h == null) "#38BDF8" else if (h.isHealthy) "#34D399" else "#F87171"))
                    background = ColorDrawable(Color.TRANSPARENT)
                    setPadding(dp(ctx, 8), dp(ctx, 4), dp(ctx, 8), dp(ctx, 4))
                }
                row.addView(testBtn)
                row.setOnClickListener { cb.isChecked = !cb.isChecked }
                p.addView(row)
            }
        }

        private fun sliderCard(
            parent: LinearLayout,
            heading: String,
            detail: String,
            minVal: Int,
            maxVal: Int,
            step: Int,
            currentVal: Int,
            unitSuffix: String,
            barHex: String,
            onChange: (Int) -> Unit
        ) {
            val box = column().apply {
                background = glassRowBg(false)
                setPadding(dp(ctx, 13), dp(ctx, 12), dp(ctx, 13), dp(ctx, 12))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(ctx, 8)
                }
            }
            val topRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val valTv = label("$currentVal$unitSuffix", 14f, safeColor(barHex), true)
            topRow.addView(label(heading, 14f, fg, true).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            topRow.addView(valTv)
            box.addView(topRow)
            box.addView(label(detail, 11.2f, muted).apply { setPadding(0, dp(ctx, 2), 0, dp(ctx, 8)) })
            val steps = ((maxVal - minVal) / step).coerceAtLeast(1)
            val sb = SeekBar(ctx).apply {
                max = steps
                progress = ((currentVal - minVal) / step).coerceIn(0, steps)
                progressTintList = android.content.res.ColorStateList.valueOf(safeColor(barHex))
                thumbTintList = android.content.res.ColorStateList.valueOf(safeColor(barHex))
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                        val v = (minVal + progress * step).coerceIn(minVal, maxVal)
                        valTv.text = "$v$unitSuffix"
                        if (fromUser) onChange(v)
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                    override fun onStopTrackingTouch(seekBar: SeekBar?) {}
                })
            }
            box.addView(sb)
            parent.addView(box)
        }

        private fun filters() {
            val p = scrollPage()
            section(p, "Resolution", "#38BDF8")
            toggle(p, "4K & 1440p", "Ultra HD and QHD links", isQuality4kEnabled(ctx)) { setQuality4kEnabled(ctx, it) }
            toggle(p, "1080p", "Full HD links", isQuality1080Enabled(ctx)) { setQuality1080Enabled(ctx, it) }
            toggle(p, "720p", "HD links", isQuality720Enabled(ctx)) { setQuality720Enabled(ctx, it) }
            toggle(p, "480p & below", "Lower resolution links", isQuality480Enabled(ctx)) { setQuality480Enabled(ctx, it) }
            note(p, "Adaptive streams and links with unknown quality may still appear.")

            section(p, "Quality & File Guards", "#F43F5E")
            toggle(p, "Hide CAM / TS / Screener", "Filter out CAMRip, HDCAM, HDTS, Telesync & PreDVD rips", isHideCam(ctx)) { setHideCam(ctx, it) }
            val maxGb = getMaxFileSizeGb(ctx)
            nav(p, "Max file size limit", if (maxGb <= 0) "Unlimited (show all sizes)" else "Hide files larger than ${maxGb} GB", "💾", "#FB923C", if (maxGb <= 0) "OFF" else "${maxGb}GB") {
                val opts = listOf("Unlimited", "2 GB", "4 GB", "8 GB", "15 GB", "25 GB", "50 GB")
                val cur = if (maxGb <= 0) "Unlimited" else "$maxGb GB"
                choose("Max file size", opts, cur) { sel ->
                    setMaxFileSizeGb(ctx, if (sel == "Unlimited") 0 else sel.substringBefore(" ").toIntOrNull() ?: 0)
                }
            }

            section(p, "Audio & Language Rules", "#FBBF24")
            toggle(p, "Show all audio languages", "Keep Hindi, English, Tamil, Telugu, Dual & Multi-Audio links visible", isShowAllAudio(ctx)) { setShowAllAudio(ctx, it) }
            toggle(p, "Title-match audio tagging", "Automatically tag streams with matched title language & dual pairs", isTitleMatchAudio(ctx)) { setTitleMatchAudio(ctx, it) }
            nav(p, "Preferred language", languageName(MovieFoxProvider.getPreferredLanguage(ctx)), "◎", "#FBBF24") { navigate("language") }
            toggle(p, "Hindi providers only", "Limit requests to Hindi-compatible providers", isHindiOnly(ctx)) { setHindiOnly(ctx, it) }

            section(p, "Link Type & Playback", "#A855F7")
            toggle(p, "Download links only", "Prefer direct files and exclude HLS / DASH streams", isDownloadOnly(ctx)) { setDownloadOnly(ctx, it) }
            toggle(p, "Prefer H.264 / AVC", "Hide HEVC/H.265 and MKV links that trigger ExoPlayer 4001; turn off for MX/VLC", isPreferH264(ctx)) { setPreferH264(ctx, it) }

            section(p, "Provider Health", "#10B981")
            toggle(p, "Disable failing providers", "Automatically turn off providers that fail or time out", isAutoOffDeadServers(ctx)) { setAutoOffDeadServers(ctx, it) }
        }

        private fun radioCard(parent: LinearLayout, title: String, description: String, selected: Boolean, badge: String = "", select: () -> Unit) {
            val row = card(highlightAccent = selected)
            if (badge.isNotBlank()) {
                row.addView(label(badge, 11f, if (selected) Color.WHITE else safeColor("#C7C4FF"), true).apply {
                    gravity = Gravity.CENTER
                    background = if (selected) neonGradBtn(accentHex, dpf(ctx, 10f)) else tintBadgeBg(accentHex, dpf(ctx, 10f), 38, 100)
                    layoutParams = LinearLayout.LayoutParams(dp(ctx, 44), dp(ctx, 34)).apply { marginEnd = dp(ctx, 10) }
                })
            }
            copyColumn(row, title, description)
            row.addView(RadioButton(ctx).apply {
                isChecked = selected
                contentDescription = title
                buttonTintList = android.content.res.ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(accent, muted)
                )
                minHeight = dp(ctx, 46); minWidth = dp(ctx, 40)
                setOnClickListener { select() }
            })
            interactive(row)
            attachPressAnim(row)
            row.setOnClickListener { select() }
            parent.addView(row)
        }

        private fun buildLinkPreviewSamples(): List<String> {
            val style = getLinkAppearanceStyle(ctx)
            val preset = getLinkPreset(ctx)
            val vTech = isTagVideoTech(ctx)
            val aTech = isTagAudioTech(ctx)
            val langs = isTagLanguages(ctx)
            val edition = isTagEdition(ctx)
            val service = isTagService(ctx)
            val fSize = isTagFileSize(ctx)
            val emoji = isTagServerEmoji(ctx) && preset != "Phone"

            fun sample(srvIcon: String, srv: String, qual: String, qIcon: String, vidTags: String, audTags: String, langTxt: String, edTxt: String, svcTxt: String, sizeTxt: String, typeTxt: String): String {
                val head = if (emoji) "$srvIcon $srv" else srv
                val qPart = if (emoji) "$qIcon $qual" else qual
                val vt = if (vTech && vidTags.isNotBlank()) vidTags else null
                val at = if (aTech && audTags.isNotBlank()) audTags else null
                val lt = if (langs && langTxt.isNotBlank()) (if (emoji) "🎧 $langTxt" else langTxt) else null
                val et = if (edition && edTxt.isNotBlank()) edTxt else null
                val st = if (service && svcTxt.isNotBlank()) svcTxt else null
                val sz = if (fSize && sizeTxt.isNotBlank()) (if (emoji) "💾 $sizeTxt" else sizeTxt) else null

                if (preset == "Original" || style == "Standard") return "$srv [$qual $typeTxt]" + (lt?.let { " • $it" } ?: "")
                if (preset == "TV") return listOfNotNull(head, qPart, vt, at, lt, sz).joinToString(" • ")

                return when (style) {
                    "Neon Emoji" -> listOfNotNull(head, qPart, sz).joinToString("  •  ") + "\n" + listOfNotNull(if (emoji) "📡 $typeTxt" else typeTxt, vt, at, lt, st, et).joinToString("  •  ")
                    "Cinema Card" -> listOfNotNull(head, qPart, vt ?: typeTxt).joinToString("  |  ") + "\n" + listOfNotNull(sz, at, lt, st, et).joinToString("  •  ")
                    "Compact Emoji" -> listOfNotNull(head, qPart, if (emoji) "📡 $typeTxt" else typeTxt, sz, lt).joinToString(" • ")
                    "Classic" -> "$srv  ${listOfNotNull(vt, at, lt, st, et, sz?.let { "[$it]" }).joinToString(" ")}\n$qual"
                    "Emoji" -> "$head\n${listOfNotNull(vt, at, st, et).joinToString(" | ")}\n${listOfNotNull(lt, sz, qPart).joinToString(" | ")}"
                    "Multi-Line" -> "$head ⟫ ${vt ?: typeTxt}\n${listOfNotNull(qPart, at, sz, lt).joinToString(" • ")}"
                    "Boxed" -> listOfNotNull("[$head]", "[$qPart]", "[$typeTxt]", sz?.let { "[$it]" }, lt?.let { "[$it]" }).joinToString(" ")
                    "Sleek" -> listOfNotNull(head, qual, typeTxt, sz, lt).joinToString(" • ")
                    else -> listOfNotNull(head, vt ?: typeTxt, "⚡ $qual", sz, lt).joinToString(" • ")
                }
            }

            return listOf(
                sample("🚀", "HubCloud [FSL]", "4K UHD", "💎", "BluRay REMUX | IMAX | HEVC | HDR10+", "Atmos | TrueHD 7.1", "Hindi / English (Dual)", "Extended", "", "64.2 GB", "Direct"),
                sample("💎", "4KHDHub [Pixeldrain]", "1080p", "🔥", "WEB-DL | 10-Bit | HEVC", "DD+ 5.1", "Hindi / English", "", "Netflix", "3.8 GB", "Direct"),
                sample("⚡", "Videasy [Neon]", "720p", "⚡", "", "", "Hindi / English", "", "", "", "HLS")
            )
        }

        private fun linkAppearance() {
            val p = scrollPage()
            section(p, "Live Source Picker Preview", "#38BDF8")
            val previewBox = column().apply {
                background = GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(safeColor("#0C101C"), safeColor("#080B14"))
                ).apply {
                    cornerRadius = dpf(ctx, 16f)
                    setStroke(dp(ctx, 1), alphaColor(accentHex, 150))
                }
                setPadding(dp(ctx, 13), dp(ctx, 11), dp(ctx, 13), dp(ctx, 6))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(ctx, 8)
                }
            }
            buildLinkPreviewSamples().forEachIndexed { i, sampleText ->
                previewBox.addView(label(sampleText, 11.4f, if (i == 0) fg else safeColor("#CBD5E1"), i == 0).apply {
                    setPadding(0, dp(ctx, 5), 0, dp(ctx, 7))
                })
                if (i < 2) previewBox.addView(View(ctx).apply {
                    background = ColorDrawable(safeColor("#1E263D"))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1))
                })
            }
            p.addView(previewBox)

            section(p, "Presets", "#A855F7")
            val presetDesc = mapOf(
                "Detailed" to "Every tag with emojis, grouped cleanly on lines",
                "Original" to "MovieFox classic single-line source names",
                "Phone" to "No extra icons, clean compact text for phones",
                "TV" to "One crisp line: picture, HDR, audio, language, size"
            )
            LINK_PRESET_OPTIONS.forEach { preset ->
                val badge = when (preset) {
                    "Detailed" -> "✨"
                    "Phone" -> "📱"
                    "TV" -> "📺"
                    else -> "📄"
                }
                radioCard(p, preset, presetDesc[preset].orEmpty(), getLinkPreset(ctx) == preset, badge) {
                    setLinkPreset(ctx, preset)
                    when (preset) {
                        "Detailed" -> {
                            setTagVideoTech(ctx, true); setTagAudioTech(ctx, true); setTagLanguages(ctx, true)
                            setTagService(ctx, true); setTagFileSize(ctx, true); setTagServerEmoji(ctx, true)
                        }
                        "Phone" -> {
                            setTagServerEmoji(ctx, false); setTagEdition(ctx, false); setTagService(ctx, false)
                            setTagLanguages(ctx, true); setTagFileSize(ctx, true)
                        }
                        "TV" -> {
                            setTagServerEmoji(ctx, true); setTagVideoTech(ctx, true); setTagAudioTech(ctx, true)
                            setTagLanguages(ctx, true); setTagFileSize(ctx, true)
                        }
                    }
                    navigate("links")
                }
            }

            section(p, "Emoji & Label Format", "#EC4899")
            val styleMeta = mapOf(
                "Neon Emoji" to ("✨" to "Clean server + emoji badges on 2 crisp lines"),
                "Cinema Card" to ("🎬" to "Rich cinematic card with dividers & release tags"),
                "Compact Emoji" to ("⚡" to "Single-line ultra-clean emoji format"),
                "Classic" to ("🎞️" to "Release tags & quality line (StreamPlay Classic style)"),
                "Emoji" to ("🔥" to "Every tag with its icon across multi-line blocks"),
                "Enhanced" to ("💫" to "Clear quality, stream type and language tags"),
                "Multi-Line" to ("📑" to "Separate server header and technical specs"),
                "Boxed" to ("🏷️" to "Crisp bracketed tags with emoji accents"),
                "Sleek" to ("💎" to "Minimalist dot-separated pro layout"),
                "Standard" to ("📄" to "Original classic source label")
            )
            LINK_STYLE_OPTIONS.forEach { style ->
                val (badge, desc) = styleMeta[style] ?: ("🎬" to "")
                radioCard(p, style, desc, getLinkAppearanceStyle(ctx) == style, badge) {
                    setLinkAppearanceStyle(ctx, style); navigate("links")
                }
            }

            section(p, "Tag Visibility", "#10B981")
            toggle(p, "Server & Quality Emojis", "Show 🚀 💎 🔥 📡 icons on source cards", isTagServerEmoji(ctx)) { setTagServerEmoji(ctx, it); navigate("links") }
            toggle(p, "Video & HDR Tech", "BluRay REMUX, WEB-DL, IMAX, Dolby Vision, HDR10+, 10-Bit", isTagVideoTech(ctx)) { setTagVideoTech(ctx, it); navigate("links") }
            toggle(p, "Audio Tech", "Atmos, TrueHD, DD+ 5.1, DTS-HD, Dual Audio", isTagAudioTech(ctx)) { setTagAudioTech(ctx, it); navigate("links") }
            toggle(p, "Languages & Title-Match Audio", "Hindi, English, Tamil, Telugu, Dual / Multi Audio", isTagLanguages(ctx)) { setTagLanguages(ctx, it); navigate("links") }
            toggle(p, "Edition", "Extended, Director's Cut, Remastered, REPACK", isTagEdition(ctx)) { setTagEdition(ctx, it); navigate("links") }
            toggle(p, "Streaming Service", "Netflix, Prime Video, Disney+, Hotstar, Apple TV+", isTagService(ctx)) { setTagService(ctx, it); navigate("links") }
            toggle(p, "File Size", "Show 3.05 GB / 1.4 GB size tags when available", isTagFileSize(ctx)) { setTagFileSize(ctx, it); navigate("links") }

            p.addView(action("Reset Link Appearance to Default", tintHex = accentHex) {
                resetLinkAppearance(ctx)
                safeToast(ctx, "Link appearance reset")
                navigate("links")
            }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 44)).apply { topMargin = dp(ctx, 8) }
            })
            note(p, "A tag only appears when the source or title metadata mentions it. Changes apply to the next link search.")
        }

        private fun player() {
            val p = scrollPage()
            section(p, "Preferred player", "#F59E0B")
            PLAYER_OPTIONS.forEach { option ->
                radioCard(p, option, "", getPreferredPlayer(ctx) == option) { setPreferredPlayer(ctx, option); navigate("player") }
            }
            note(p, "For MediaCodec 4001 / HEVC / MKV errors, use MX Player or VLC. The host app controls whether a link opens externally.")
        }

        private fun languageName(code: String): String = when (code.uppercase(Locale.US)) {
            "HI" -> "Hindi"
            "EN" -> "English"
            "TA" -> "Tamil"
            "TE" -> "Telugu"
            "ML" -> "Malayalam"
            "KN" -> "Kannada"
            "PA" -> "Punjabi"
            "BN" -> "Bengali"
            "MR" -> "Marathi"
            "SOUTH" -> "South Indian (All 4)"
            "KO" -> "Korean"
            "JA" -> "Japanese"
            "ZH" -> "Chinese"
            "ASIAN" -> "Asian (K / J / C)"
            "ES" -> "Spanish"
            "FR" -> "French"
            "TR" -> "Turkish"
            "OTHER" -> "Others / World Cinema"
            else -> "All Languages"
        }

        private fun languageDetail(code: String): String = when (code.uppercase(Locale.US)) {
            "ALL" -> "Global + Indian + Anime + K/C-Drama"
            "HI" -> "Bollywood, Hindi Web Series & Hindi Dubbed"
            "EN" -> "Hollywood Movies & English Series"
            "TA" -> "Kollywood Tamil Cinema & Shows"
            "TE" -> "Tollywood Telugu Cinema & Shows"
            "ML" -> "Mollywood Malayalam Cinema & Shows"
            "KN" -> "Sandalwood Kannada Cinema & Shows"
            "PA" -> "Pollywood Punjabi Movies & Music"
            "BN" -> "Bengali Cinema & Hoichoi-style Series"
            "MR" -> "Marathi Regional Cinema & Shows"
            "SOUTH" -> "Combined Tamil, Telugu, Malayalam & Kannada"
            "KO" -> "K-Drama, Korean Thrillers & Movies"
            "JA" -> "Anime, J-Drama & Japanese Cinema"
            "ZH" -> "C-Drama, Wuxia & Chinese Cinema"
            "ASIAN" -> "Combined Korean, Japanese & Chinese"
            "ES" -> "Spanish & Latin Cinema / Series"
            "FR" -> "French Movies & European Series"
            "TR" -> "Turkish Dramas (Dizi) & Movies"
            "OTHER" -> "Arabic, German, Italian, Russian, Thai, Indonesian & more"
            else -> ""
        }

        private fun languages() {
            val p = scrollPage()
            note(p, "Applies to home catalog discovery, search priority, and audio preference.")
            val selected = MovieFoxProvider.getPreferredLanguage(ctx)

            section(p, "Primary & Global", "#38BDF8")
            listOf("ALL", "HI", "EN").forEach { code ->
                radioCard(p, languageName(code), languageDetail(code), selected == code, code) {
                    MovieFoxProvider.setPreferredLanguage(ctx, code)
                    setHindiOnly(ctx, code == "HI")
                    navigate("language")
                }
            }

            section(p, "Indian Regional Languages", "#F59E0B")
            listOf("SOUTH", "TA", "TE", "ML", "KN", "PA", "BN", "MR").forEach { code ->
                radioCard(p, languageName(code), languageDetail(code), selected == code, code) {
                    MovieFoxProvider.setPreferredLanguage(ctx, code)
                    setHindiOnly(ctx, false)
                    navigate("language")
                }
            }

            section(p, "Asian & Anime", "#EC4899")
            listOf("ASIAN", "KO", "JA", "ZH").forEach { code ->
                radioCard(p, languageName(code), languageDetail(code), selected == code, code) {
                    MovieFoxProvider.setPreferredLanguage(ctx, code)
                    setHindiOnly(ctx, false)
                    navigate("language")
                }
            }

            section(p, "International & Others", "#10B981")
            listOf("ES", "FR", "TR", "OTHER").forEach { code ->
                radioCard(p, languageName(code), languageDetail(code), selected == code, if (code == "OTHER") "OTH" else code) {
                    MovieFoxProvider.setPreferredLanguage(ctx, code)
                    setHindiOnly(ctx, false)
                    navigate("language")
                }
            }
        }

        private fun subtitles() {
            val p = scrollPage()
            section(p, "Audio Tracks & Title-Match", "#22D3EE")
            toggle(p, "Show All Audio Languages", "Never hide Hindi, English, Tamil, Telugu, Dual or Multi-Audio streams", isShowAllAudio(ctx)) { setShowAllAudio(ctx, it) }
            toggle(p, "Title-Match Audio Detection", "Match stream audio with title original language & resolve Dual Audio pairs", isTitleMatchAudio(ctx)) { setTitleMatchAudio(ctx, it) }
            toggle(p, "Auto-Inspect HLS Audio Tracks", "Read #EXT-X-MEDIA audio languages inside HLS manifests automatically", isAutoHlsAudio(ctx)) { setAutoHlsAudio(ctx, it) }
            nav(p, "Preferred Content Language", languageName(MovieFoxProvider.getPreferredLanguage(ctx)), "◎", "#FBBF24", MovieFoxProvider.getPreferredLanguage(ctx)) { navigate("language") }

            section(p, "Subtitles & Wyzie API", "#38BDF8")
            toggle(p, "Skip SDH Subtitles", "Filter tracks tagged for hearing-impaired viewers", isSkipSdhSubs(ctx)) { setSkipSdhSubs(ctx, it) }
            toggle(p, "Session Subtitle Cache", "Reuse fetched subtitles while switching sources", isSubSessionCache(ctx)) { setSubSessionCache(ctx, it) }
            val wyzieIn = input("Wyzie Subtitles API Key (optional)", getWyzieApiKey(ctx))
            p.addView(wyzieIn)
            p.addView(action("Save Wyzie Key", tintHex = accentHex) {
                setWyzieApiKey(ctx, wyzieIn.text.toString())
                safeToast(ctx, "Wyzie API key saved")
            }.apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 42)) })
        }

        private fun buildPosterStylePreviewRow(): LinearLayout {
            val style = getPosterStyle(ctx)
            val hideTitle = isHidePosterTitles(ctx)
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(ctx, 10)
                }
            }

            fun previewImageUrl(mediaType: String, tmdbId: Int, fallbackTmdbPath: String): String {
                val topKey = getTopPostersKey(ctx)
                val rpdbKey = getRpdbKey(ctx)
                return when (style) {
                    "Original" -> "https://image.tmdb.org/t/p/w342$fallbackTmdbPath"
                    "Rating boxes", "Critics" -> {
                        val k = rpdbKey.ifBlank { "t0-free-rpdb" }
                        "https://api.ratingposterdb.com/$k/tmdb/poster-default/$mediaType-$tmdbId.jpg?fallback=true"
                    }
                    "Custom" -> {
                        val tmpl = getCustomPosterTemplate(ctx)
                        when {
                            tmpl.startsWith("http") -> tmpl.replace("{tmdb_id}", tmdbId.toString()).replace("{type}", mediaType)
                            topKey.isNotBlank() -> "https://api.top-posters.com/$topKey/tmdb/poster/$mediaType-$tmdbId.jpg"
                            rpdbKey.isNotBlank() -> "https://api.ratingposterdb.com/$rpdbKey/tmdb/poster-default/$mediaType-$tmdbId.jpg?fallback=true"
                            else -> "https://openposterdb.com/t0-free-rpdb/tmdb/poster-default/$mediaType-$tmdbId.jpg?fallback=true"
                        }
                    }
                    else -> {
                        if (topKey.isNotBlank() && getPosterProvider(ctx).equals("TOP Posters", true)) {
                            "https://api.top-posters.com/$topKey/tmdb/poster/$mediaType-$tmdbId.jpg"
                        } else {
                            "https://openposterdb.com/t0-free-rpdb/tmdb/poster-default/$mediaType-$tmdbId.jpg?fallback=true"
                        }
                    }
                }
            }

            fun miniCard(
                titleTxt: String,
                badgeBottom: String,
                mediaType: String,
                tmdbId: Int,
                tmdbPath: String,
                gradA: String,
                gradB: String
            ): LinearLayout {
                val wrap = column().apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(ctx, 8) }
                }
                val box = FrameLayout(ctx).apply {
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 210))
                    background = GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        intArrayOf(safeColor(gradA), safeColor(gradB), safeColor("#090C15"))
                    ).apply {
                        cornerRadius = dpf(ctx, 14f)
                        setStroke(dp(ctx, 1), alphaColor(accentHex, 175))
                    }
                    clipToOutline = true
                }
                val iv = ImageView(ctx).apply {
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                }
                box.addView(iv)
                val fallbackTv = label(titleTxt, 12.5f, Color.WHITE, true).apply {
                    gravity = Gravity.CENTER
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                }
                box.addView(fallbackTv)
                // MovieFox Studios corner tag
                box.addView(label("MF STUDIOS", 7.8f, safeColor("#DDD6FE"), true).apply {
                    background = tintBadgeBg(accentHex, dpf(ctx, 6f), 175, 220)
                    setPadding(dp(ctx, 5), dp(ctx, 2), dp(ctx, 5), dp(ctx, 2))
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
                        topMargin = dp(ctx, 6); marginEnd = dp(ctx, 6)
                    }
                })
                if (badgeBottom.isNotBlank()) {
                    box.addView(label(badgeBottom, 8.8f, safeColor("#FDE68A"), true).apply {
                        gravity = Gravity.CENTER
                        isSingleLine = true
                        ellipsize = TextUtils.TruncateAt.END
                        background = GradientDrawable().apply { setColor(alphaColor("#050810", 215)) }
                        setPadding(dp(ctx, 5), dp(ctx, 4), dp(ctx, 5), dp(ctx, 4))
                        layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
                    })
                }
                val targetUrl = previewImageUrl(mediaType, tmdbId, tmdbPath)
                val tmdbFallback = "https://image.tmdb.org/t/p/w342$tmdbPath"
                scope.launch {
                    val bmp = loadBitmapFromUrl(targetUrl) ?: loadBitmapFromUrl(tmdbFallback)
                    if (bmp != null && dialog.isShowing) {
                        iv.setImageBitmap(bmp)
                        fallbackTv.visibility = View.GONE
                    }
                }
                wrap.addView(box)
                if (!hideTitle) {
                    wrap.addView(label(titleTxt, 10.5f, safeColor("#CBD5E1"), true).apply {
                        gravity = Gravity.CENTER
                        setPadding(0, dp(ctx, 5), 0, 0)
                    })
                }
                return wrap
            }
            val b1 = when (style) {
                "Ratings bar" -> "IMDb 8.8 • 🍅 87% • LB 4.2"
                "Rating boxes" -> "[8.8]  [4.2]  [87%]"
                "Critics" -> "★ 8.8 • MC 74 • 🍅 87%"
                "Year, genre and score" -> "2010 • Sci-Fi • ★ 8.8"
                "Age rating" -> "PG-13 • ★ 8.8 • 4K"
                "Custom" -> "Custom Rated Poster"
                else -> ""
            }
            val b2 = when (style) {
                "Ratings bar" -> "IMDb 9.5 • 🍅 96% • MC 87"
                "Rating boxes" -> "[9.5]  [96%]  [87]"
                "Critics" -> "★ 9.5 • 🍅 96% • MC 87"
                "Year, genre and score" -> "2008 • Crime • ★ 9.5"
                "Age rating" -> "TV-MA • ★ 9.5 • 4K"
                "Custom" -> "Custom Rated Poster"
                else -> ""
            }
            row.addView(miniCard("INCEPTION", b1, "movie", 27205, "/oYuLEt3zVCKq57qu2F8dT7NIa6f.jpg", "#163554", "#0C1829"))
            row.addView(miniCard("BREAKING BAD", b2, "series", 1396, "/ztkUQFLlC19CCMYHW9o1zWhJRNq.jpg", "#153D2C", "#0A1E17").apply {
                (layoutParams as LinearLayout.LayoutParams).marginEnd = 0
            })
            return row
        }

        private fun posters() {
            val p = scrollPage()
            p.addView(buildUniquePosterHeroCard(showQuickBar = false))

            section(p, "Live Poster Preview", "#38BDF8")
            p.addView(buildPosterStylePreviewRow())

            section(p, "Titles & Anime Styling", "#F59E0B")
            toggle(p, "Hide titles under posters", "Keep home rows ultra-clean (search still shows titles)", isHidePosterTitles(ctx)) { setHidePosterTitles(ctx, it); navigate("posters") }
            toggle(p, "Style anime posters too", "Apply selected poster style to Anime rows as well", isStyleAnimePosters(ctx)) { setStyleAnimePosters(ctx, it) }

            section(p, "Poster Style", "#EC4899")
            val styleDescs = mapOf(
                "Original" to "Clean TMDB theatrical posters (default)",
                "Ratings bar" to "IMDb, Letterboxd & Rotten Tomatoes bar (OpenPosterDB / TOP)",
                "Rating boxes" to "Crisp IMDb & RT rating boxes (aioratings / RPDB)",
                "Critics" to "IMDb, Metacritic & Rotten Tomatoes badges (RPDB)",
                "Year, genre and score" to "With award banners & release metadata (Posters+)",
                "Age rating" to "Clean artwork with age certification badge",
                "Custom" to "Use your custom RPDB / TOP Posters / OMDb key below"
            )
            POSTER_STYLE_OPTIONS.forEach { st ->
                radioCard(p, st, styleDescs[st].orEmpty(), getPosterStyle(ctx) == st) {
                    setPosterStyle(ctx, st)
                    navigate("posters")
                }
            }

            section(p, "Unique Studio Poster & API Keys", "#F43F5E")
            val badgeIn = input("Top badge text", getUiPosterBadge(ctx))
            val titleIn = input("Unique poster headline", getUiPosterTitle(ctx))
            val subIn = input("Unique poster tagline", getUiPosterSubtitle(ctx))
            val urlIn = input("Custom studio poster URL (Direct / Photos / Drive)", getCustomBannerThumbnailUrl(ctx))
            val topKeyIn = input("TOP Posters API key (TP-...)", getTopPostersKey(ctx))
            val rpdbKeyIn = input("RPDB API key (t0-free-rpdb or your key)", getRpdbKey(ctx))
            val omdbKeyIn = input("OMDb API key", getOmdbKey(ctx))
            val customTmplIn = input("Custom poster URL template ({type}, {tmdb_id}, {imdb_id})", getCustomPosterTemplate(ctx))
            p.addView(badgeIn)
            p.addView(titleIn)
            p.addView(subIn)
            p.addView(urlIn)
            p.addView(topKeyIn)
            p.addView(rpdbKeyIn)
            p.addView(omdbKeyIn)
            p.addView(customTmplIn)
            val btnRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            btnRow.addView(action("Apply Poster Settings", tintHex = accentHex) {
                setUiPosterBadge(ctx, badgeIn.text.toString())
                setUiPosterTitle(ctx, titleIn.text.toString())
                setUiPosterSubtitle(ctx, subIn.text.toString())
                setCustomBannerThumbnailUrl(ctx, urlIn.text.toString())
                setTopPostersKey(ctx, topKeyIn.text.toString())
                setRpdbKey(ctx, rpdbKeyIn.text.toString())
                setOmdbKey(ctx, omdbKeyIn.text.toString())
                setCustomPosterTemplate(ctx, customTmplIn.text.toString())
                safeToast(ctx, "Poster settings updated")
                navigate("posters")
            }.apply { layoutParams = LinearLayout.LayoutParams(0, dp(ctx, 44), 1.3f).apply { marginEnd = dp(ctx, 8) } })
            btnRow.addView(action("Reset") {
                setUiPosterBadge(ctx, DEFAULT_POSTER_BADGE)
                setUiPosterTitle(ctx, DEFAULT_POSTER_TITLE)
                setUiPosterSubtitle(ctx, DEFAULT_POSTER_SUBTITLE)
                setCustomBannerThumbnailUrl(ctx, "")
                setPosterStyle(ctx, "Original")
                setHidePosterTitles(ctx, false)
                navigate("posters")
            }.apply { layoutParams = LinearLayout.LayoutParams(0, dp(ctx, 44), 0.7f) })
            p.addView(btnRow)

            section(p, "Catalog Thumbnail Source", "#38BDF8")
            nav(p, "Poster provider", getPosterProvider(ctx), "▣", "#38BDF8") {
                choose("Poster provider", POSTER_PROVIDERS, getPosterProvider(ctx)) { setPosterProvider(ctx, it) }
            }
            section(p, "Premium Thumbnail Resolution", "#10B981")
            POSTER_QUALITIES.forEach { quality ->
                val detail = when (quality) {
                    "Low (w342)" -> "Faster loading on low-bandwidth networks."
                    "Medium (w500)" -> "Balanced crispness and loading speed."
                    "High (w780)" -> "Recommended • Premium HD posters & crisp backdrops."
                    else -> "Ultra-sharp uncompressed original theatrical artwork."
                }
                radioCard(p, quality, detail, getPosterQuality(ctx) == quality) { setPosterQuality(ctx, quality); navigate("posters") }
            }
            note(p, "Refresh the home page to load updated premium thumbnails.")
        }

        private fun homeSections() {
            val p = scrollPage()
            note(p, "${HOME_SECTIONS.size} clean, zero-duplicate categories including Indian Live TV, ZEE5, SonyLIV/SAB and Hotstar.")
            val sections = getOrderedHomeSections(ctx)
            sections.forEachIndexed { index, entry ->
                val row = card().apply { setPadding(dp(ctx, 8), dp(ctx, 4), dp(ctx, 8), dp(ctx, 4)) }
                val cb = check(isHomeSectionEnabled(ctx, entry.first), "Show ${entry.second}") { checked ->
                    if (!checked && getHomeSections(ctx).size <= 1) {
                        safeToast(ctx, "Keep at least one home category enabled"); navigate("sections")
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
                        minWidth = dp(ctx, 38)
                        isEnabled = index + delta in sections.indices
                        alpha = if (isEnabled) 1f else 0.25f
                    })
                }
                row.setOnClickListener { cb.isChecked = !cb.isChecked }; p.addView(row)
            }
            section(p, "Order within rows", "#FB923C")
            toggle(p, "Shuffle titles", "Randomize title order inside each category row", isShuffleHomeCategories(ctx)) { setShuffleHomeCategories(ctx, it) }
            p.addView(action("Reset to Default Categories") {
                prefs(ctx).edit().remove(KEY_HOME_ORDER).remove(KEY_HOME_DISABLED).apply(); navigate("sections")
            }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 42)).apply { topMargin = dp(ctx, 6) }
            })
        }

        private fun speed() {
            val p = scrollPage()
            val ramGb = runCatching {
                val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
                val mi = android.app.ActivityManager.MemoryInfo()
                am?.getMemoryInfo(mi)
                String.format(Locale.US, "%.1f GB memory", mi.totalMem / (1024.0 * 1024.0 * 1024.0))
            }.getOrDefault("Android device")
            val cores = Runtime.getRuntime().availableProcessors()
            val devCard = column().apply {
                background = bg("#102235", 16)
                setPadding(dp(ctx, 13), dp(ctx, 11), dp(ctx, 13), dp(ctx, 11))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(ctx, 6); bottomMargin = dp(ctx, 4)
                }
            }
            devCard.addView(label("SMART LOADING HARDWARE PROFILE", 10f, safeColor("#38BDF8"), true))
            devCard.addView(label("Detected: $ramGb • $cores CPU cores. Links appear in the player as soon as any server responds.", 11.4f, safeColor("#CBD5E1")).apply {
                setPadding(0, dp(ctx, 4), 0, 0)
            })
            p.addView(devCard)

            section(p, "Failing Providers", "#F59E0B")
            toggle(p, "Pause failing providers", "Temporarily skip a provider for 30m if it fails 5 times in a row (resume anytime)", isPauseFailingProviders(ctx)) { setPauseFailingProviders(ctx, it) }
            toggle(p, "Auto-disable dead servers", "Permanently toggle OFF servers that error or time out", isAutoOffDeadServers(ctx)) { setAutoOffDeadServers(ctx, it) }

            section(p, "Parallel Requests & Time Limits", "#38BDF8")
            sliderCard(
                p, "Providers at once", "Higher finds links faster across all servers; lower is gentler on weak networks",
                6, 50, 2, getConcurrency(ctx), "x", "#818CF8"
            ) { setConcurrency(ctx, it) }
            sliderCard(
                p, "Per provider timeout", "How long each server may search before stopping (no premature timeouts)",
                15, 60, 5, getTimeoutSeconds(ctx), "s", "#38BDF8"
            ) { setTimeoutSeconds(ctx, it) }
            toggle(p, "Prioritize fast sources", "Try fast direct/HLS & multi-audio servers first", isLowBufferMode(ctx)) { setLowBufferMode(ctx, it) }

            section(p, "Sflix & FliXtended Backends", "#34D399")
            nav(p, "Sflix host", getSflixHost(ctx), "⊞", "#34D399") { choose("Sflix host", SFLIX_HOSTS, getSflixHost(ctx)) { setSflixHost(ctx, it) } }
            val flixtendedUrl = getFlixtendedApiUrl(ctx)
            nav(
                p,
                "FliXtended Scraper API",
                flixtendedUrl.ifBlank { "Not configured • direct sources stay separate" },
                "FQ",
                "#FBBF24"
            ) { editFlixtendedApi() }
        }

        private fun debridAccount() {
            val p = scrollPage()
            note(p, "Save your Febbox UI cookie or Debrid API token for faster high-bitrate streams on supported hosts.")
            section(p, "Account Token / Cookie", "#F59E0B")
            val tokIn = input("Paste Febbox ui cookie or Debrid token", getDebridToken(ctx))
            p.addView(tokIn)
            p.addView(action("Save Token", tintHex = accentHex) {
                setDebridToken(ctx, tokIn.text.toString())
                safeToast(ctx, "Token saved")
                navigate("debrid")
            }.apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 44)).apply { bottomMargin = dp(ctx, 8) } })
            p.addView(action("Clear Token") {
                setDebridToken(ctx, "")
                safeToast(ctx, "Token cleared")
                navigate("debrid")
            }.apply {
                setTextColor(safeColor("#FCA5A5"))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 42))
            })
        }

        private fun providerInsights() {
            val p = scrollPage()
            val statsMap = getProviderInsights(ctx)
            val allRows = SERVERS.map { srv -> srv to (statsMap[srv.key.lowercase(Locale.US)] ?: ProviderInsightStat(srv.key)) }
            val triedCount = allRows.count { it.second.tries > 0 }
            val totalHits = allRows.sumOf { it.second.hits }
            val totalLinks = allRows.sumOf { it.second.totalLinks }
            val reliableCount = allRows.count { it.second.hits > 0 && it.second.hitRatePct >= 50 }
            val timeoutCount = allRows.sumOf { it.second.timeouts }

            // Summary KPI card
            val kpiCard = column().apply {
                background = glassRowBg(highlightAccent = totalHits > 0)
                setPadding(dp(ctx, 13), dp(ctx, 12), dp(ctx, 13), dp(ctx, 12))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(ctx, 6); bottomMargin = dp(ctx, 10)
                }
            }
            val kpiHead = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            kpiHead.addView(label("LIVE SERVER HIT SUMMARY", 10f, safeColor("#38BDF8"), true).apply {
                letterSpacing = 0.08f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            kpiHead.addView(label("↻ Refresh", 10.5f, safeColor(accentHex), true).apply {
                setPadding(dp(ctx, 8), dp(ctx, 2), dp(ctx, 4), dp(ctx, 2))
                setOnClickListener { navigate("insights") }
            })
            kpiCard.addView(kpiHead)
            kpiCard.addView(label(
                if (triedCount == 0) "Play any movie or episode — hits & link counts record live even if you pick a stream early."
                else "$totalHits hits • $totalLinks links delivered across $triedCount tried servers",
                12.5f, fg, true
            ).apply { setPadding(0, dp(ctx, 5), 0, dp(ctx, 8)) })

            val kpiPills = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            fun kPill(txt: String, hex: String) = label(txt, 9.5f, safeColor(hex), true).apply {
                isSingleLine = true
                background = tintBadgeBg(hex, dpf(ctx, 8f), 45, 115)
                setPadding(dp(ctx, 7), dp(ctx, 3), dp(ctx, 7), dp(ctx, 3))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(ctx, 6) }
            }
            kpiPills.addView(kPill("🎯 $totalHits Hits", "#10B981"))
            kpiPills.addView(kPill("🔗 $totalLinks Links", "#38BDF8"))
            kpiPills.addView(kPill("✓ $reliableCount Reliable", "#A78BFA"))
            kpiPills.addView(kPill("⏱ $timeoutCount Timeouts", "#F43F5E"))
            kpiCard.addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(kpiPills) })
            p.addView(kpiCard)

            // Crisp single-line filter tabs (no vertical wrapping or clipping!)
            val tabRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(ctx, 10)
                }
            }
            val tabs = listOf("Best", "Most Hits", "Fastest", "Problems")
            tabs.forEachIndexed { idx, tab ->
                val active = insightTab == tab || (insightTab == "Most links" && tab == "Most Hits")
                tabRow.addView(label(tab, 10.5f, if (active) Color.WHITE else safeColor("#D6D3FF"), true).apply {
                    gravity = Gravity.CENTER
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(dp(ctx, 6), dp(ctx, 8), dp(ctx, 6), dp(ctx, 8))
                    background = if (active) neonGradBtn(accentHex, dpf(ctx, 12f)) else GradientDrawable().apply {
                        setColor(safeColor("#1E2338"))
                        cornerRadius = dpf(ctx, 12f)
                        setStroke(1, alphaColor(accentHex, 85))
                    }
                    layoutParams = LinearLayout.LayoutParams(0, dp(ctx, 38), 1f).apply {
                        marginEnd = if (idx < tabs.lastIndex) dp(ctx, 5) else 0
                    }
                    interactive(this)
                    attachPressAnim(this)
                    setOnClickListener {
                        insightTab = tab
                        navigate("insights")
                    }
                })
            }
            p.addView(tabRow)

            val sorted = when (insightTab) {
                "Most Hits", "Most links" -> allRows.sortedWith(
                    compareByDescending<Pair<ServerItem, ProviderInsightStat>> { it.second.totalLinks }
                        .thenByDescending { it.second.hits }
                        .thenByDescending { it.second.tries }
                        .thenBy { it.first.name.lowercase(Locale.US) }
                )
                "Fastest" -> allRows.sortedWith(
                    compareBy<Pair<ServerItem, ProviderInsightStat>> { if (it.second.firstLinkMs > 0) 0 else 1 }
                        .thenBy { if (it.second.firstLinkMs > 0) it.second.firstLinkMs else Long.MAX_VALUE }
                        .thenByDescending { it.second.hits }
                        .thenBy { it.first.name.lowercase(Locale.US) }
                )
                "Problems" -> allRows.filter { it.second.timeouts > 0 || (it.second.tries > 0 && it.second.hits == 0) }
                    .sortedWith(compareByDescending<Pair<ServerItem, ProviderInsightStat>> { it.second.timeouts }
                        .thenByDescending { it.second.tries }
                        .thenBy { it.first.name.lowercase(Locale.US) })
                else -> allRows.sortedWith(
                    compareByDescending<Pair<ServerItem, ProviderInsightStat>> { if (it.second.hits > 0) 2 else if (it.second.tries > 0) 1 else 0 }
                        .thenByDescending { it.second.hits }
                        .thenByDescending { it.second.totalLinks }
                        .thenByDescending { it.second.hitRatePct }
                        .thenBy { if (it.second.firstLinkMs > 0) it.second.firstLinkMs else Long.MAX_VALUE }
                        .thenBy { it.first.name.lowercase(Locale.US) }
                )
            }

            if (sorted.isEmpty()) {
                note(p, if (insightTab == "Problems") "Zero problem providers recorded yet!" else "Play a movie or episode to populate real Provider Insights.")
            } else {
                sorted.forEachIndexed { idx, (srv, st) ->
                    val (badgeTxt, badgeHex, dotHex) = when {
                        st.tries == 0 -> Triple("Not used yet", "#64748B", "#64748B")
                        st.hits > 0 && st.hitRatePct >= 50 -> Triple("🔥 ${st.hits} hit • ${st.totalLinks} links", "#10B981", "#10B981")
                        st.hits > 0 -> Triple("⚡ ${st.hits} hit • ${st.totalLinks} links", "#F59E0B", "#F59E0B")
                        st.timeouts > 0 -> Triple("⏱ Timed out", "#F43F5E", "#F43F5E")
                        else -> Triple("0 links", "#94A3B8", "#F59E0B")
                    }
                    val detail = buildString {
                        append("${st.hitRatePct}% hit • ${st.hits}/${st.tries} tries")
                        if (st.totalLinks > 0) append(" • ${st.totalLinks} links")
                        if (st.firstLinkMs > 0) append(" • ${String.format(Locale.US, "%.1fs", st.firstLinkMs / 1000.0)}")
                        if (st.timeouts > 0) append(" • ${st.timeouts} timeout${if (st.timeouts > 1) "s" else ""}")
                        if (st.lastUsedMs > 0) append(" • ${formatTimeAgo(st.lastUsedMs)}")
                    }
                    val row = card(highlightAccent = st.hits > 0)
                    row.addView(label("${idx + 1}", 11f, muted, true).apply {
                        layoutParams = LinearLayout.LayoutParams(dp(ctx, 26), ViewGroup.LayoutParams.WRAP_CONTENT)
                    })
                    row.addView(label("●", 10.5f, safeColor(dotHex), true).apply {
                        layoutParams = LinearLayout.LayoutParams(dp(ctx, 15), ViewGroup.LayoutParams.WRAP_CONTENT)
                    })
                    copyColumn(row, srv.name, detail)
                    row.addView(label(badgeTxt, 9.2f, safeColor(badgeHex), true).apply {
                        isSingleLine = true
                        background = tintBadgeBg(badgeHex, dpf(ctx, 8f), 42, 110)
                        setPadding(dp(ctx, 7), dp(ctx, 4), dp(ctx, 7), dp(ctx, 4))
                    })
                    p.addView(row)
                }
            }

            val actRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            actRow.addView(action("Resume Paused") {
                resumeAllPausedProviders(ctx)
                safeToast(ctx, "All paused providers resumed")
                navigate("insights")
            }.apply { layoutParams = LinearLayout.LayoutParams(0, dp(ctx, 42), 1f).apply { marginEnd = dp(ctx, 8) } })
            actRow.addView(action("Reset Stats") {
                clearProviderInsights(ctx)
                safeToast(ctx, "Provider insights cleared")
                navigate("insights")
            }.apply {
                setTextColor(safeColor("#FCA5A5"))
                layoutParams = LinearLayout.LayoutParams(0, dp(ctx, 42), 1f)
            })
            p.addView(actRow.apply { setPadding(0, dp(ctx, 8), 0, 0) })
        }

        private fun recentSearches() {
            val p = scrollPage()
            note(p, "Newest first. \"First link\" shows how fast the player had a stream ready to play.")
            val list = getRecentLinkSearches(ctx)
            if (list.isEmpty()) {
                note(p, "No recent link searches yet. Open any movie or episode to record live timings.")
            } else {
                list.forEach { item ->
                    val box = column().apply {
                        background = glassRowBg(false)
                        setPadding(dp(ctx, 13), dp(ctx, 12), dp(ctx, 13), dp(ctx, 12))
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            bottomMargin = dp(ctx, 8)
                        }
                    }
                    val top = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                    top.addView(label(item.title, 14.5f, fg, true).apply {
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    top.addView(label(formatTimeAgo(item.timestampMs), 10.5f, muted))
                    box.addView(top)

                    val pills = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(0, dp(ctx, 8), 0, dp(ctx, 8))
                    }
                    fun pill(txt: String, hex: String) = label(txt, 10f, safeColor(hex), true).apply {
                        background = tintBadgeBg(hex, dpf(ctx, 8f), 45, 115)
                        setPadding(dp(ctx, 8), dp(ctx, 3), dp(ctx, 8), dp(ctx, 3))
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(ctx, 6) }
                    }
                    pills.addView(pill("${item.totalLinks} links", if (item.totalLinks > 0) "#10B981" else "#F43F5E"))
                    if (item.firstLinkMs > 0) pills.addView(pill("first ${String.format(Locale.US, "%.1fs", item.firstLinkMs / 1000.0)}", "#818CF8"))
                    pills.addView(pill("all ${String.format(Locale.US, "%.1fs", item.totalMs / 1000.0)}", "#94A3B8"))
                    box.addView(pills)

                    box.addView(label("${item.providersAsked} providers asked • ${item.timedOutCount} timed out", 11f, muted))
                    if (item.topServers.isNotBlank()) {
                        box.addView(label("Best: ${item.topServers}", 11.2f, safeColor("#CBD5E1")).apply {
                            setPadding(0, dp(ctx, 3), 0, 0)
                        })
                    }
                    p.addView(box)
                }
                p.addView(action("Clear history") {
                    clearRecentLinkSearches(ctx)
                    safeToast(ctx, "Recent search history cleared")
                    navigate("recent")
                }.apply {
                    setTextColor(safeColor("#FCA5A5"))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 42)).apply { topMargin = dp(ctx, 6) }
                })
            }
        }

        private fun backupRestore() {
            val p = scrollPage()
            note(p, "Export your entire MovieFox Studio configuration (themes, servers, audio, link appearance, posters & filters) to clipboard or restore it anytime.")

            section(p, "Export Settings", "#38BDF8")
            p.addView(action("📋 Copy Full Settings Backup (JSON)", tintHex = accentHex) {
                val json = exportSettingsJson(ctx)
                copyToClipboard(ctx, "MovieFox Settings Backup", json)
            }.apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 46)).apply { bottomMargin = dp(ctx, 8) } })

            section(p, "Restore From Backup", "#10B981")
            val jsonIn = EditText(ctx).apply {
                hint = "Paste MovieFox JSON backup here..."
                textSize = 11.5f
                setTextColor(fg)
                setHintTextColor(muted)
                minLines = 4
                maxLines = 6
                gravity = Gravity.TOP or Gravity.START
                background = GradientDrawable().apply {
                    setColor(safeColor("#0F1320"))
                    cornerRadius = dpf(ctx, 12f)
                    setStroke(dp(ctx, 1), safeColor("#29324D"))
                }
                setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(ctx, 10)
                }
            }
            p.addView(jsonIn)
            p.addView(action("📥 Restore Backup", tintHex = "#059669") {
                val pasted = jsonIn.text.toString().trim().ifBlank {
                    val cb = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cb?.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
                }
                val n = importSettingsJson(ctx, pasted)
                safeToast(ctx, if (n > 0) "Restored $n MovieFox settings!" else "Invalid backup JSON")
                if (n > 0) navigate("home")
            }.apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 44)).apply { bottomMargin = dp(ctx, 8) } })

            section(p, "Danger Zone", "#F43F5E")
            p.addView(action("Reset All MovieFox Settings") {
                confirm("Reset all settings?", "This restores every MovieFox option back to factory defaults.", "Reset All") {
                    resetAllSettings(ctx)
                    safeToast(ctx, "MovieFox settings reset to default")
                    navigate("home")
                }
            }.apply {
                setTextColor(safeColor("#FCA5A5"))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 44))
            })
        }

        private fun themes() {
            val p = scrollPage()
            section(p, "Luxury Neon Accent", "#C084FC")
            UI_THEMES.forEach { pal ->
                radioCard(p, pal.name, pal.primaryHex, getSelectedTheme(ctx).id == pal.id, "●") {
                    setSelectedTheme(ctx, pal.id); navigate("theme")
                }
            }
        }

        private fun repositories() {
            val p = scrollPage()
            note(p, "Add working Nuvio or Stremio manifest.json stream addons. GitHub .cs3 repo links are blocked so only playable stream sources load.")
            p.addView(action(if (syncing) "Syncing…" else "Sync manifest addons", tintHex = accentHex) { syncRepos() }.apply {
                isEnabled = !syncing
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 44)).apply { bottomMargin = dp(ctx, 8) }
            })
            p.addView(action("+ Add manifest.json addon") { addRepository() }.apply {
                isEnabled = !syncing
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 44))
            })
            section(p, "Saved manifest addons", "#6C63FF")
            val saved = getCs3Repos(ctx)
            if (saved.isEmpty()) {
                note(p, "No manifest addons are active. The canonical smali provider set (${SERVERS.size} providers) is active instead.")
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
            box.addView(action("Add & fetch", tintHex = accentHex) {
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
            }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 42)).apply { bottomMargin = dp(ctx, 8) }
            })
            box.addView(action("Cancel") { popup.dismiss() }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 42))
            })
            popup = presentPopup(box)
            popup.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }

        private fun editFlixtendedApi() {
            val box = popupBox("FliXtended Scraper API v2")
            val url = input("https://your-flixquest-api.example", getFlixtendedApiUrl(ctx)).apply {
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            }
            box.addView(url)
            lateinit var popup: AlertDialog
            box.addView(action("Save API URL", tintHex = "#FBBF24") {
                val raw = url.text.toString().trim()
                if (raw.isBlank()) {
                    setFlixtendedApiUrl(ctx, "")
                    popup.dismiss()
                    navigate("speed")
                } else {
                    val parsed = runCatching { URL(raw) }.getOrNull()
                    if (parsed == null || parsed.protocol !in listOf("http", "https") || parsed.host.isBlank()) {
                        url.error = "Enter a valid http or https API URL"
                    } else {
                        setFlixtendedApiUrl(ctx, raw)
                        popup.dismiss()
                        navigate("speed")
                    }
                }
            }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 42)).apply { bottomMargin = dp(ctx, 8) }
            })
            box.addView(action("Clear / Cancel") { popup.dismiss() }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 42))
            })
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

        private fun cloudflare() {
            val p = scrollPage()
            val cfServers = getCfProtectedServers(ctx)
            note(p, "Only websites protected by Cloudflare are listed here (${cfServers.size} sites). Non-CF APIs and GitHub repos are excluded.")
            section(p, "Browser verification", "#10B981")
            toggle(p, "Use Cloudflare cookies", "Reuse browser verification when requesting CF-protected sites", isUseWebViewCf(ctx)) { setUseWebViewCf(ctx, it) }
            p.addView(action("Verify enabled CF sites (${cfServers.count { isServerEnabled(ctx, it.key) }})", tintHex = "#059669") {
                val targets = cfServers.filter { isServerEnabled(ctx, it.key) }.ifEmpty { cfServers }
                openCfBypassQueue(ctx, targets) {
                    if (dialog.isShowing && screen == "cloudflare") navigate("cloudflare")
                }
            }.apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 44)).apply { bottomMargin = dp(ctx, 8) } })
            p.addView(action("Sync browser cookies") {
                safeToast(ctx, "Synced ${syncCookiesFromWebView(ctx)} CF cookies"); navigate("cloudflare")
            }.apply { layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 44)) })

            section(p, "Cloudflare-Protected Websites", "#38BDF8")
            cfServers.forEach { srv ->
                val dom = getEffectiveDomain(ctx, srv)
                val host = runCatching { URL(dom).host }.getOrDefault(dom)
                val verified = isDomainCfVerified(ctx, dom)
                val statusText = if (verified) "$host • ✓ Verified" else "$host • Tap to solve Cloudflare"
                nav(p, srv.name, statusText, if (verified) "✓" else "🛡", if (verified) "#10B981" else "#F59E0B") {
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
            note(p, "Health checks probe each provider's saved main URL. Automatic mirror switching is disabled; use Details to pin a verified replacement manually.")
            val healthSnapshot = SERVERS.map { getServerHealth(it.key) }
            val liveCount = healthSnapshot.count { it?.isHealthy == true }
            val pendingCount = healthSnapshot.count { it?.status == "PLAYBACK TEST NEEDED" }
            val timeoutCount = healthSnapshot.count { it?.status == "TIMEOUT" }
            val errorCount = healthSnapshot.count { it != null && !it.isHealthy && it.status != "PLAYBACK TEST NEEDED" && it.status != "TIMEOUT" }
            val healthCard = card(highlightAccent = errorCount == 0 && timeoutCount == 0).apply {
                setPadding(dp(ctx, 12), dp(ctx, 12), dp(ctx, 12), dp(ctx, 12))
            }
            copyColumn(healthCard, "$liveCount reachable • ${SERVERS.size} total",
                "$pendingCount playback unverified • $timeoutCount timeouts • $errorCount errors")
            healthCard.addView(label("Reachable means homepage/API responded; playback needs a title test.", 10f, safeColor("#93C5FD"), true))
            p.addView(healthCard)
            testAllButton = action(if (testingAll) "Testing fixed domains…" else "Test all fixed domains", tintHex = accentHex) { testAll() }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 44)).apply { bottomMargin = dp(ctx, 8) }
            }
            p.addView(testAllButton)
            nav(p, "Sort by", healthSort, "≡", "#38BDF8") { choose("Sort providers", listOf("A-Z", "Healthy first", "Fastest", "Needs attention"), healthSort) { healthSort = it } }
            val sorted = when (healthSort) {
                "Fastest" -> SERVERS.sortedBy { getServerHealth(it.key)?.latencyMs?.takeIf { ms -> ms >= 0 } ?: Long.MAX_VALUE }
                "Healthy first" -> SERVERS.sortedBy { if (getServerHealth(it.key)?.isHealthy == true) 0 else 1 }
                "Needs attention" -> SERVERS.sortedWith(compareBy<ServerItem> { getServerHealth(it.key)?.isHealthy == true }.thenBy { it.name.lowercase(Locale.US) })
                else -> SERVERS.sortedBy { it.name.lowercase(Locale.US) }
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
            val summary = getDiagnosticSummary()
            section(p, "Parsing & Playback Health", "#38BDF8")
            val summaryCard = card(highlightAccent = summary.parsingErrors == 0 && summary.timeouts == 0).apply {
                setPadding(dp(ctx, 12), dp(ctx, 12), dp(ctx, 12), dp(ctx, 12))
            }
            copyColumn(summaryCard, "${summary.linksReturned} links returned",
                "${summary.zeroLinkRuns} zero-link runs • ${summary.parsingErrors} parse errors • ${summary.timeouts} timeouts • ${summary.cfErrors} CF signals")
            summaryCard.addView(label("${summary.total} events", 10f, safeColor("#93C5FD"), true))
            p.addView(summaryCard)
            if (summary.topIssues.isNotEmpty()) {
                val issues = summary.topIssues.joinToString("   ") { "${it.first}: ${it.second}" }
                note(p, "Top issue types: $issues")
            }
            nav(p, "Filter", logFilter, "≡", "#38BDF8") {
                choose("Activity filter", listOf("ALL", "SEARCH", "LOADLINK", "PARSING", "TIMEOUT", "ERROR", "INFO"), logFilter) { logFilter = it }
            }
            val entries = getDiagnosticLogs(logFilter)
            if (entries.isEmpty()) note(p, "No activity yet. Search for a title or test a provider to see results here.")
            else p.addView(label(entries.takeLast(100).reversed().joinToString("\n\n"), 11f, safeColor("#CBD5E1")).apply {
                typeface = Typeface.MONOSPACE; setTextIsSelectable(true)
                background = bg("#0D101B", 12)
                setPadding(dp(ctx, 10), dp(ctx, 10), dp(ctx, 10), dp(ctx, 10))
            })
            p.addView(action("Refresh", tintHex = accentHex) { navigate("logs") }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 42)).apply { topMargin = dp(ctx, 10); bottomMargin = dp(ctx, 6) }
            })
            p.addView(action("Import clipboard log") {
                val count = importClipboardDiagnostics(ctx)
                safeToast(ctx, if (count > 0) "Imported $count diagnostic events" else "Copy MovieFox log text first")
                navigate("logs")
            }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 42)).apply { bottomMargin = dp(ctx, 6) }
            })
            p.addView(action("Copy logs") { copyToClipboard(ctx, "MovieFox activity", entries.joinToString("\n")) }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 42)).apply { bottomMargin = dp(ctx, 6) }
            })
            p.addView(action("Clear logs") { clearDiagnosticLogs(); navigate("logs") }.apply {
                setTextColor(safeColor("#FCA5A5"))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 42))
            })
        }
    }
}

