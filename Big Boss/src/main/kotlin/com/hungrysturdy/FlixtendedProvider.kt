package com.hungrysturdy

import kotlin.text.isBlank
import kotlin.text.isNotBlank
import kotlinx.coroutines.async
import org.json.JSONTokener

import android.net.Uri
import android.util.Base64
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.LoadResponse.Companion.addActors
import com.lagradost.cloudstream3.LoadResponse.Companion.addImdbId
import com.lagradost.cloudstream3.LoadResponse.Companion.addTMDbId
import com.lagradost.cloudstream3.LoadResponse.Companion.addTrailer
import com.lagradost.cloudstream3.network.CloudflareKiller
import com.lagradost.cloudstream3.utils.*
import com.lagradost.nicehttp.NiceResponse
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

// ============================================================
// MAIN PROVIDER — FlixtendedProvider
// ============================================================
class FlixtendedProvider : MainAPI() {
    private val tmdbBase = "https://api.themoviedb.org/3"
    // Do not send credentials to arbitrary detail links or follow an authenticated redirect.
    internal suspend fun tmdbGet(url: String): NiceResponse {
        if (!url.startsWith("$tmdbBase/") || url.contains("api_key=", ignoreCase = true)) {
            throw ErrorLoadingException("Invalid TMDB address. Refresh the catalogue.")
        }
        val auth = TmdbAccess.current()
        if (!auth.configured) throw ErrorLoadingException(
            "Set a TMDB token or API key in Flixtended Settings → Posters & Metadata."
        )
        val response = try {
            val bearer = auth.token.takeIf { it.isNotEmpty() }?.let { token ->
                app.get(url, headers = mapOf("Authorization" to "Bearer $token"), allowRedirects = false)
            }
            if (bearer != null && (bearer.code != 401 || auth.key.isEmpty())) bearer
            else {
                val separator = if ('?' in url) "&" else "?"
                app.get("$url${separator}api_key=${auth.key}", allowRedirects = false)
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            throw ErrorLoadingException("Could not reach TMDB. Check your connection.")
        }
        if (response.code == 401) throw ErrorLoadingException("TMDB rejected the credentials. Check Posters & Metadata.")
        return response
    }

    private val imgBase: String
        get() = FlixtendedSettingsStore.getPosterBaseUrl().trimEnd('/')

    private val scraperBaseUrl: String
        get() = FlixtendedSettingsStore.getScraperBaseUrl().trimEnd('/')

    private val sflixMain = "https://sflix.film"
    private val sflixPlayerDomain = "https://mzfi.me"
    private val sflixTokenBootstrapUrl =
        "https://apig.inmoviebox.com/wefeed-mobile-bff/tab/ranking-list?tabId=0&categoryType=4516404531735022304&page=1&perPage=1"
    private val sflixSecretB64 = "NzZpUmwwN3MweFNOOWpxbUVXQXQ3OUVCSlp1bElRSXNWNjRGWnIyTw=="

    @Volatile
    private var sflixBearerToken: String? = null

    private val sflixWebUa =
        "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/154.0.0.0 Mobile Safari/537.36"
    private val sflixApiDomains = listOf("https://h5-api.aoneroom.com", sflixMain)
    private val sflixReqHeaders = mapOf(
        "Referer" to "$sflixMain/",
        "User-Agent" to sflixWebUa,
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
    )
    private val sflixPosterHeaders = mapOf(
        "Referer" to "$sflixMain/",
        "User-Agent" to sflixWebUa,
        "Accept" to "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8"
    )

    private val rawM3uPlaylist = """
#EXTM3U
#EXTINF:-1 tvg-id="DDNational.in@HD" tvg-logo="https://ltsk-cdn.s3.eu-west-1.amazonaws.com/jumpstart/Temp_Live/cdn/HLS/Channel/transparentImages/DD%20National.png" group-title="Entertainment",DD National HD
https://fta.ektv.in/live/15/master.m3u8
#EXTINF:-1 tvg-id="DDIndia.in@SD" tvg-logo="https://dtil.tmsimg.com/assets/s158251_ld_h15_aa.png?lock=720x540" group-title="General",DD India
https://fta.ektv.in/live/119/119_0.m3u8
#EXTINF:-1 tvg-id="DDNews.in@SD" tvg-logo="https://ltsk-cdn.s3.eu-west-1.amazonaws.com/jumpstart/Temp_Live/cdn/HLS/Channel/transparentImages/DD%20News%20HD.png" group-title="News",DD News
https://mumbai-edge.smartplaytv.in/DDNews/index.m3u8
#EXTINF:-1 tvg-id="DDBharati.in@SD" tvg-logo="https://i.imgur.com/4tfUIEo.png" group-title="Culture",DD Bharati
https://cdn.pishow.tv/ott/live/10/master.m3u8
#EXTINF:-1 tvg-id="DDUrdu.in@SD" tvg-logo="https://xstreamcp-assets-msp.streamready.in/assets/LIVETV/LIVECHANNEL/LIVETV_LIVETVCHANNEL_DD_URDU/images/LOGO_HD/image.png" group-title="General",DD Urdu
https://cdn.pishow.tv/ott/live/8/master.m3u8
#EXTINF:-1 tvg-id="DDSports.in@SD" tvg-logo="https://dtil.tmsimg.com/assets/s158255_ld_h15_aa.png?lock=720x540" group-title="Sports",DD Sports
https://d3qs3d2rkhfqrt.cloudfront.net/out/v1/b17adfe543354fdd8d189b110617cddd/index.m3u8
#EXTINF:-1 tvg-id="DDSports.in@HD" tvg-logo="https://dtil.tmsimg.com/assets/s158255_ld_h15_aa.png?lock=720x540" group-title="Sports",DD Sports HD
https://cdn.pishow.tv/ott/live/1161/master.m3u8
#EXTINF:-1 tvg-id="ABPNews.in@SD" tvg-logo="https://dtil.tmsimg.com/assets/s158138_ld_h15_aa.png?lock=720x540" group-title="News",ABP News
https://abpmitv.akamaized.net/hls/live/2042842/abpnews/master.m3u8
#EXTINF:-1 tvg-id="CNNNews18.in@SD" tvg-logo="https://dtil.tmsimg.com/assets/s142747_ld_h15_aa.png?lock=720x540" group-title="News",CNN News18
https://n18syndication.akamaized.net/bpk-tv/CNN_News18_NW18_MOB/output01/master.m3u8
#EXTINF:-1 tvg-id="IndiaToday.in@SD" tvg-logo="https://xstreamcp-assets-msp.streamready.in/assets/LIVETV/LIVECHANNEL/LIVETV_LIVETVCHANNEL_INDIA_TODAY/images/LOGO_HD/image.png" group-title="News",India Today
https://d2lk5u59tns74c.cloudfront.net/out/v1/d4435039c7d1433d9b9d0b6cdc9dd4ff/index.m3u8
#EXTINF:-1 tvg-id="NDTV24x7.in@SD" tvg-logo="https://dtil.tmsimg.com/assets/s154895_ld_h15_aa.png?lock=720x540" group-title="News",NDTV 24x7
https://raw.githubusercontent.com/amazeyourself/adaptive-streams/refs/heads/main/streams/in/YuppTV/NDTV24x7.m3u8
#EXTINF:-1 tvg-id="ManoramaNews.in@SD" tvg-logo="https://i.imgur.com/adjRrVx.png" group-title="News",Manorama News
https://mmtvlive3.akamaized.net/v1/master/673630b269b766886555eebfddd4f27f3de3ab50/mmtvAdCampaign3/index.m3u8
#EXTINF:-1 tvg-id="MathrubhumiNews.in@SD" tvg-logo="https://i.imgur.com/diQftzP.png" group-title="News",Mathrubhumi News
https://dn5yap910rvbg.cloudfront.net/live/mbnews/master.m3u8
#EXTINF:-1 tvg-id="B4UMovies.in@India" tvg-logo="https://i.imgur.com/M9kMFJl.png" group-title="Movies",B4U Movies
https://amg00877-b4unew-amg00877c2-xiaomi-in-5489.playouts.now.amagi.tv/playlist.m3u8
#EXTINF:-1 tvg-id="B4UKadak.in@SD" tvg-logo="https://dtil.tmsimg.com/assets/s142695_ld_h15_aa.png?lock=720x540" group-title="Movies",B4U Kadak
https://amg00877-b4unew-amg00877c4-xiaomi-in-5473.playouts.now.amagi.tv/playlist.m3u8
#EXTINF:-1 tvg-id="B4UBhojpuri.in@SD" tvg-logo="https://i.imgur.com/NwOQUDp.png" group-title="Movies",B4U Bhojpuri
https://cdnb4u.wiseplayout.com/B4U_Bhojpuri/master.m3u8
#EXTINF:-1 tvg-id="ShemarooJosh.in@SD" tvg-logo="https://dtil.tmsimg.com/assets/GNLZZGG00297P3E.png?lock=720x540" group-title="Movies",Shemaroo Josh
https://cdn.pishow.tv/ott/live/337/master.m3u8
#EXTINF:-1 tvg-id="TheMovieClub.in@HD" tvg-logo="https://tvpnlogopus.samsungcloud.tv/platform/image/sourcelogo/vc/00/02/34/IN38000072R_20260325T012318SQUARE.png" group-title="Movies",The Movie Club
https://mumbai-edge.smartplaytv.in/TheMovieClub/index.m3u8
#EXTINF:-1 tvg-id="Pitaara.in@SD" tvg-logo="https://xstreamcp-assets-msp.streamready.in/assets/LIVETV/LIVECHANNEL/LIVETV_LIVETVCHANNEL_PITAARA/images/LOGO_HD/image.png" group-title="Movies",Pitaara
https://d2lk5u59tns74c.cloudfront.net/out/v1/500a6b45f5ae41dda445d912b59eaa09/index.m3u8
#EXTINF:-1 tvg-id="MahaMovie.in@SD" tvg-logo="https://jiotvimages.cdn.jio.com/dare_images/images/Maha_Movies.png" group-title="Movies",Maha Movie
https://fta.ektv.in/live/48/48_0.m3u8
#EXTINF:-1 tvg-id="9XJalwa.in@SD" tvg-logo="https://xstreamcp-assets-msp.streamready.in/assets/LIVETV/LIVECHANNEL/LIVETV_LIVETVCHANNEL_9X_JALWA/images/LOGO_HD/image.png" group-title="Music",9X Jalwa
https://wiselp.wiseplayout.com/9X_Jalwa/master.m3u8
#EXTINF:-1 tvg-id="9XTashan.in@SD" tvg-logo="https://xstreamcp-assets-msp.streamready.in/assets/LIVETV/LIVECHANNEL/LIVETV_LIVETVCHANNEL_9X_TASHAN/images/LOGO_HD/image.png" group-title="Music",9X Tashan
https://amg01281-9xmediapvtltd-9xtashan-samsungin-xz1sd.amagi.tv/playlist/amg01281-9xmediapvtltd-9xtashan-samsungin/playlist.m3u8
#EXTINF:-1 tvg-id="9XJhakaas.in@SD" tvg-logo="https://dtil.tmsimg.com/assets/s90012_ld_h15_aa.png?lock=720x540" group-title="Music",9X Jhakaas
https://amg01281-9xmediapvtltd-9xjhakaas-samsungin-ci2cs.amagi.tv/playlist/amg01281-9xmediapvtltd-9xjhakaas-samsungin/playlist.m3u8
#EXTINF:-1 tvg-id="7SMusic.in@SD" tvg-logo="https://i.imgur.com/zDiIhdN.png" group-title="Music",7S Music
https://cdn.pishow.tv/ott/live/1257/master.m3u8
#EXTINF:-1 tvg-id="Kabaddi24x7.in@SD" tvg-logo="https://papaji.freetvindia.com/media/kabaddi_24x7.png" group-title="Sports",Kabaddi 24x7
https://samitaorigin.tangotv.in/KABADDI24X7/SAMITAORIGIN/index.m3u8
#EXTINF:-1 tvg-id="News18Kerala.in@SD" tvg-logo="https://xstreamcp-assets-msp.streamready.in/assets/LIVETV/LIVECHANNEL/LIVETV_LIVETVCHANNEL_NEWS18_KERALA/images/LOGO_HD/image.png" group-title="News",News18 Kerala
https://n18syndication.akamaized.net/bpk-tv/News18_Kerala_NW18_MOB/output01/master.m3u8
#EXTINF:-1 tvg-id="AsianetNews.in@SD" tvg-logo="https://xstreamcp-assets-msp.streamready.in/assets/LIVETV/LIVECHANNEL/LIVETV_LIVETVCHANNEL_ASIANET_NEWS/images/LOGO_HD/image.png" group-title="News",Asianet News
https://amg13737-amg13737c1-amgplt0016.playout.now3.amagi.tv/playlist/amg13737-amg13737c1-amgplt0016/playlist.m3u8
#EXTINF:-1 tvg-id="AsianetSuvarnaNews.in@SD" tvg-logo="https://dtil.tmsimg.com/assets/s142682_ld_h15_aa.png?lock=720x540" group-title="News",Asianet Suvarna News
https://asianet-prasarbharati.vgcdn.net/out/v1/bd05c931d9d94d288bbe455cc0f7e229/playlist.m3u8
#EXTINF:-1 tvg-id="KappaTV.in@SD" tvg-logo="https://jiotvimages.cdn.jio.com/dare_images/images/Kappa_TV.png" group-title="Lifestyle",Kappa TV
https://d1msejlow1t3l4.cloudfront.net/fta/kappatv/playlist.m3u8
#EXTINF:-1 tvg-id="KaumudyTV.in@SD" tvg-logo="https://dtil.tmsimg.com/assets/s143259_ld_h15_aa.png?lock=720x540" group-title="General",Kaumudy TV
https://oqgdrkxby4rm-hls-live.5centscdn.com/kaumudytv/live.stream/playlist.m3u8
#EXTINF:-1 tvg-id="AmritaTV.in@SD" tvg-logo="https://i.imgur.com/WdSjlPl.png" group-title="Entertainment",Amrita TV
https://ddash74r36xqp.cloudfront.net/master.m3u8
#EXTINF:-1 tvg-id="MediaOne.in@SD" tvg-logo="https://xstreamcp-assets-msp.streamready.in/assets/LIVETV/LIVECHANNEL/LIVETV_LIVETVCHANNEL_MEDIA_ONE/images/LOGO_HD/image.png" group-title="News",Media One
https://cdn.pishow.tv/ott/live/1481/master.m3u8
#EXTINF:-1 tvg-id="ReporterTV.in@SD" tvg-logo="https://dtil.tmsimg.com/assets/s85096_ld_h15_aa.png?lock=720x540" group-title="News",Reporter TV
https://cdn.pishow.tv/ott/live/1510/master.m3u8
#EXTINF:-1 tvg-id="SafariTV.in@SD" tvg-logo="https://xstreamcp-assets-msp.streamready.in/assets/LIVETV/LIVECHANNEL/LIVETV_LIVETVCHANNEL_SAFARI_TV/images/LOGO_HD/image.png" group-title="Documentary",Safari TV
https://fta.ektv.in/live/410/master.m3u8
#EXTINF:-1 tvg-id="Asianet.in@HD" tvg-logo="https://i.imgur.com/Wv7MOzg.png" group-title="Entertainment",Asianet HD
https://da86m1sqpm3o0.cloudfront.net/28072023/smil:starasianet.smil/chunklist_b1928000.m3u8
#EXTINF:-1 tvg-id="AsianetMovies.in@SD" tvg-logo="https://i.imgur.com/cps67hs.png" group-title="Movies",Asianet Movies
https://da86m1sqpm3o0.cloudfront.net/28072023/smil:asianetmovies.smil/chunklist_b1928000.m3u8
#EXTINF:-1 tvg-id="SunSurya.in@HD" tvg-logo="https://jiotvimages.cdn.jio.com/dare_images/images/Surya_HD.png" group-title="Entertainment",Sun Surya HD
https://d3dt6rg724ecr3.cloudfront.net/SuryaTv/SuryaTV-HDR10-IN-index.m3u8
#EXTINF:-1 tvg-id="MazhavilManorama.in@SD" tvg-logo="https://i.imgur.com/fjgzW20.png" group-title="Entertainment",Mazhavil Manorama SD
https://cdn.pishow.tv/ott/live/1479/master.m3u8
#EXTINF:-1 tvg-id="KairaliTV.in@SD" tvg-logo="https://upload.wikimedia.org/wikipedia/en/thumb/6/6e/Kairali_TV.svg/500px-Kairali_TV.svg.png" group-title="General",Kairali TV
https://mumt01.tangotv.in/O5aw8Zn3KAIRALI/index.m3u8
#EXTINF:-1 tvg-id="KairaliWe.in@SD" tvg-logo="https://xstreamcp-assets-msp.streamready.in/assets/LIVETV/LIVECHANNEL/LIVETV_LIVETVCHANNEL_KAIRALI_WE/images/LOGO_HD/image.png" group-title="Movies",Kairali We
https://mumt01.tangotv.in/O5aw8Zn3WETV/index.m3u8
#EXTINF:-1 tvg-id="JeevanTV.in@SD" tvg-logo="https://jiotvimages.cdn.jio.com/dare_images/images/Jeevan_TV.png" group-title="General",Jeevan TV
https://raw.githubusercontent.com/amazeyourself/adaptive-streams/refs/heads/main/streams/in/YuppTV/JeevanTV.m3u8
#EXTINF:-1 tvg-id="FlowersTVUSA.in@SD" group-title="Entertainment",Flowers TV USA
https://yuppmedtaorire.akamaized.net/v1/master/a0d007312bfd99c47f76b77ae26b1ccdaae76cb1/flowers_nim_https/050522/flowers/playlist.m3u8
#EXTINF:-1 tvg-id="SuriyaTV.in@SD" tvg-logo="https://jiotvimages.cdn.jio.com/dare_images/images/suryatvtamil.png" group-title="Entertainment",Suriya TV
https://stream.ottlive.co.in/suryatvtamil/index.m3u8
#EXTINF:-1 tvg-id="SuriyanTV.in@SD" tvg-logo="https://ltsk-cdn.s3.eu-west-1.amazonaws.com/jumpstart/Temp_Live/cdn/HLS/Channel/transparentImages/Suriyan-tv-logo_2000_X_1125_Transpharent.png" group-title="Movies",Suriyan TV
https://hlslive.olidigital.in/suriyantv/suriyantv/index.m3u8
#EXTINF:-1 tvg-id="MakkalTV.in@SD" tvg-logo="https://xstreamcp-assets-msp.streamready.in/assets/LIVETV/LIVECHANNEL/LIVETV_LIVETVCHANNEL_MAKKAL_TV/images/LOGO_HD/image.png" group-title="General",Makkal TV
https://5k8q87azdy4v-hls-live.wmncdn.net/MAKKAL/271ddf829afeece44d8732757fba1a66.sdp/playlist.m3u8
#EXTINF:-1 tvg-id="ColorsTamil.in@HD" tvg-logo="https://xstreamcp-assets-msp.streamready.in/assets/LIVETV/LIVECHANNEL/LIVETV_LIVETVCHANNEL_COLORS_TAMIL/images/LOGO_HD/image.png" group-title="Entertainment",Colors Tamil HD
https://da86m1sqpm3o0.cloudfront.net/28072023/smil:colorstamilhd11.smil/playlist.m3u8
#EXTINF:-1 tvg-id="StarVijayUK.in@SD" group-title="Entertainment",Star Vijay UK
https://da86m1sqpm3o0.cloudfront.net/28072023/smil:starvijayuk.smil/playlist.m3u8
#EXTINF:-1 tvg-id="KalaignarTV.in@SD" tvg-logo="https://ltsk-cdn.s3.eu-west-1.amazonaws.com/jumpstart/Temp_Live/cdn/HLS/Channel/transparentImages/Kalaignar%20TV.png" group-title="General",Kalaignar TV
https://segment.yuppcdn.net/240122/kalaignartv/playlist.m3u8
#EXTINF:-1 tvg-id="PolimerTV.in@SD" tvg-logo="https://dtil.tmsimg.com/assets/s143665_ld_h15_aa.png?lock=720x540" group-title="Entertainment",Polimer TV
https://cdn.pishow.tv/ott/live/1241/master.m3u8
#EXTINF:-1 tvg-id="PolimerNews.in@SD" tvg-logo="https://dtil.tmsimg.com/assets/s143664_ld_h9_aa.png?lock=720x540" group-title="News",Polimer News
https://cdn.pishow.tv/ott/live/1245/master.m3u8
#EXTINF:-1 tvg-id="StarMaa.in@HD" tvg-logo="https://i.imgur.com/5c9PVS0.png" group-title="Entertainment",Star Maa HD
https://da86m1sqpm3o0.cloudfront.net/28072023/smil:starmaa1.smil/chunklist_b2628000.m3u8
#EXTINF:-1 tvg-id="StarMaaMovies.in@HD" tvg-logo="https://dtil.tmsimg.com/assets/s143826_ld_h15_aa.png?lock=720x540" group-title="Movies",Star Maa Movies HD
https://da86m1sqpm3o0.cloudfront.net/28072023/smil:maamovies.smil/chunklist_b2628000.m3u8
#EXTINF:-1 tvg-id="ZeeTelugu.in@HD" tvg-logo="https://xstreamcp-assets-msp.streamready.in/assets/LIVETV/LIVECHANNEL/LIVETV_LIVETVCHANNEL_ZEE_TELUGU/images/LOGO_HD/LOGO_HD_image.png" group-title="Entertainment",Zee Telugu HD
https://listas-m3u8.github.io/iptv/128.19.173.10:8888/ZEETELUGUHD.m3u8
#EXTINF:-1 tvg-id="SunGemini.in@SD" tvg-logo="https://sund-images.sunnxt.com/194396/300x300_SunGemini_194396_22c18c1e-7eb9-4855-9c4e-12e109911559.png" group-title="General",Sun Gemini
http://ptuf.ridsys.in/riptv/live/GEMINI_TV/index.m3u8
#EXTINF:-1 tvg-id="TV9Telugu.te@SD" group-title="News",TV9 Telugu
https://amg01106-amg01106c4-amgplt0747.playout.now3.amagi.tv/amg01106c4/hls.m3u8
#EXTINF:-1 tvg-id="SakshiTV.te@SD" group-title="News",Sakshi TV
https://stream.ottlive.co.in/sakshitv/index.m3u8
#EXTINF:-1 tvg-id="NTVTelugu.te@SD" group-title="News",NTV Telugu
https://cdn.pishow.tv/ott/live/383/master.m3u8
#EXTINF:-1 tvg-id="ETVTeluguHD.te@HD" group-title="Entertainment",ETV Telugu HD
https://d1qkhu31k9gfli.cloudfront.net/v1/a801314f85894ba289029d23aae579a7/airt16KSW.m3u8
#EXTINF:-1 tvg-id="ETVCinemaHD.te@HD" group-title="Movies",ETV Cinema HD
https://d1z9okhs5q5o80.cloudfront.net/e8903f8e970841deb594cc7c7f11bc8a/etv6N316.m3u8
#EXTINF:-1 tvg-id="SonyYay.in@SD" tvg-logo="https://dtil.tmsimg.com/assets/s159100_ld_h15_aa.png?lock=720x540" group-title="Animation",Sony Yay!
https://r2.amml.in/sony-yay/live.m3u8
#EXTINF:-1 tvg-id="StarBharatUK.gb@SD" group-title="Entertainment",Star Bharat UK
https://raw.githubusercontent.com/amazeyourself/adaptive-streams/refs/heads/main/streams/gb/YuppTV/UtsavBharat.m3u8
#EXTINF:-1 tvg-id="StarPlusUK.gb@SD" group-title="Entertainment",Star Plus UK
https://d1rc86nwwc9fag.cloudfront.net/260723/starplusuk_2500/chunks.m3u8
#EXTINF:-1 tvg-id="StarJalsha.in@SD" group-title="Entertainment",Star Jalsha
https://da86m1sqpm3o0.cloudfront.net/28072023/smil:starjalsha.smil/chunklist_b1928000.m3u8
#EXTINF:-1 tvg-id="StarPravahHD.in@HD" group-title="Entertainment",Star Pravah HD
https://da86m1sqpm3o0.cloudfront.net/28072023/smil:starpravah.smil/chunklist_b1928000.m3u8
#EXTINF:-1 tvg-id="SonySETHD.in@HD" group-title="Entertainment",Sony SET HD
http://38.96.178.205/SONYHD/index.m3u8
#EXTINF:-1 tvg-id="SonyKALHindi.hi@SD" group-title="Movies",Sony KAL Hindi
https://wurlsonypicturestv.global.transmit.live/hls/68deeb1c0238cda82df543dd/v1/spt_sonykal_1/lg_us/latest/main/hls/playlist.m3u8
#EXTINF:-1 tvg-id="SonySportsTen3Hindi.hi@SD" group-title="Sports",Sony Sports Ten 3 Hindi
https://r2.amml.in/sony-ten-3-hd/live.m3u8
#EXTINF:-1 tvg-id="SonyMax.hi@SD" group-title="Movies",Sony Max
https://drk6xq0vhn.gpcdn.net/hls/set_max_m4fb8dz2wp6kr9s_720/index.m3u8
#EXTINF:-1 tvg-id="GoldminesAction.hi@SD" group-title="Movies",Goldmines Action
https://fta.ektv.in/live/584/master.m3u8
#EXTINF:-1 tvg-id="AajTak.hi@SD" group-title="News",Aaj Tak
https://d1rc86nwwc9fag.cloudfront.net/vglive-sk-791258/master.m3u8
#EXTINF:-1 tvg-id="AajTakHD.hi@HD" group-title="News",Aaj Tak HD
https://feeds.intoday.in/aajtak/api/aajtakhd/master.m3u8
#EXTINF:-1 tvg-id="ZeeNews.hi@SD" group-title="News",Zee News
https://dknttpxmr0dwf.cloudfront.net/index_57.m3u8
#EXTINF:-1 tvg-id="NDTVIndia.hi@SD" group-title="News",NDTV India
https://backupndtvindiaelemarchana.akamaized.net/hls/live/2004134/ndtvindia/master_1.m3u8
#EXTINF:-1 tvg-id="IndiaTV.hi@SD" group-title="News",India TV
https://vg-indiatv-waves.vgcdn.net/vglive-sk-394591/playlist.m3u8
#EXTINF:-1 tvg-id="News18India.hi@SD" group-title="News",News18 India
https://n18syndication.akamaized.net/bpk-tv/News18_India_NW18_MOB/output01/master.m3u8
#EXTINF:-1 tvg-id="TCMEastUS.us@SD" group-title="Movies",TCM East US
https://turnerlive.warnermediacdn.com/hls/live/2023186/tcmeast/noslate/VIDEO_1_5128000.m3u8
#EXTINF:-1 tvg-id="TCMWestUS.us@SD" group-title="Movies",TCM West US
https://turnerlive.warnermediacdn.com/hls/live/2023187/tcmwest/noslate/VIDEO_1_5128000.m3u8
#EXTINF:-1 tvg-id="PBSKidsUS.us@SD" group-title="Kids",PBS Kids US
https://livestream.pbskids.org/out/v1/14507d931bbe48a69287e4850e53443c/est.m3u8
#EXTINF:-1 tvg-id="MrBeanAnimated.gb@SD" group-title="Animation",Mr Bean Animated
https://amg00627-amg00627c23-samsung-gb-3927.playouts.now.amagi.tv/playlist.m3u8
#EXTINF:-1 tvg-id="MoonbugKids.int@SD" group-title="Kids",Moonbug Kids
https://moonbug-rokuus.amagi.tv/playlist.m3u8
#EXTINF:-1 tvg-id="GreenGoldTV.int@SD" group-title="Animation",Green Gold TV
https://cc-szrmqvu8zkg16.akamaized.net/v1/master/3722c60a815c199d9c0ef36c5b73da68a62b09d1/cc-szrmqvu8zkg16/greengold/stream/grngld/playlist.m3u8
#EXTINF:-1 tvg-id="TheJungleBook.int@SD" group-title="Animation",The Jungle Book
https://cc-4bhi5osabejc9.akamaized.net/v1/master/3722c60a815c199d9c0ef36c5b73da68a62b09d1/cc-4bhi5osabejc9/junglebook.m3u8
#EXTINF:-1 tvg-id="SonicTV.int@SD" group-title="Animation",Sonic TV
https://stream-us-east-1.getpublica.com/playlist.m3u8?network_id=2260
#EXTINF:-1 tvg-id="CartoonNetworkCEEUkraine.ua@SD" group-title="Animation",Cartoon Network CEE Ukraine
http://45.132.87.69:8080/cartoon_network/index.m3u8
#EXTINF:-1 tvg-id="DisneyChannelLatinAmerica.latam@SD" group-title="Kids",Disney Channel Latin America
http://45.134.141.161:2200/ARG/Disney_Channel/index.m3u8
#EXTINF:-1 tvg-id="NicktoonsFrance.fr@SD" group-title="Animation",Nicktoons France
https://r.eu.cdn-redge.media/livehls/oeu/mt/live/nicktoons/live.livx/playlist.m3u8
#EXTINF:-1 tvg-id="BabyTV.int@SD" group-title="Kids",BabyTV
http://138.121.15.230:9002/BABY-TV/index.m3u8
""".trimIndent()

    private val parsedPlaylistChannels: List<Triple<String, String, String?>> by lazy {
        val result = mutableListOf<Triple<String, String, String?>>()
        var pendingName: String? = null
        var pendingLogo: String? = null
        for (rawLine in rawM3uPlaylist.lines()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                pendingLogo = Regex("""tvg-logo="([^"]+)"""").find(line)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }
                pendingName = line.substringAfterLast(",", "").trim().takeIf { it.isNotBlank() }
            } else if (!line.startsWith("#") && pendingName != null) {
                if (line.startsWith("http://", ignoreCase = true) || line.startsWith("https://", ignoreCase = true)) {
                    result.add(Triple(pendingName, line, pendingLogo))
                }
                pendingName = null
                pendingLogo = null
            }
        }
        result
    }

    override var mainUrl = "https://www.themoviedb.org"
    override var name = "Flixtended"
    override val hasMainPage = true
    override val hasQuickSearch = true
    override val hasDownloadSupport = true
    override var lang = "en"
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.AsianDrama,
        TvType.Anime,
        TvType.AnimeMovie,
        TvType.OVA,
        TvType.Live
    )

    private val mapper = jacksonObjectMapper()
    private val random = SecureRandom()
    private val deviceId: String = ByteArray(16).apply { random.nextBytes(this) }
        .joinToString("") { String.format("%02x", it) }

    private val allHomePages = mainPageOf(
        "iptv://indian" to "Live TV · Indian",
        "iptv://international" to "Live TV · International",
        "$sflixMain/" to "Featured",
        "$sflixMain/ranking-list?id=5692654647815587592&page_from=more_SUBJECTS_MOVIE" to "Cinema",
        "$tmdbBase/trending/tv/day?language=en-US" to "Top 10 series today",
        "$tmdbBase/trending/tv/week?language=en-US" to "Trending series",
        "$tmdbBase/trending/movie/week?language=en-US" to "Trending movies",
        "$tmdbBase/movie/now_playing?language=en-US" to "New movies",
        "$tmdbBase/tv/on_the_air?language=en-US" to "New episodes",
        "$tmdbBase/tv/popular?language=en-US" to "Popular series",
        "$sflixMain/ranking-list?id=6843072545655603600&page_from=more_SUBJECTS_MOVIE" to "Popular Movies",
        "$sflixMain/ranking-list?id=8019599703232971616&page_from=more_SUBJECTS_MOVIE" to "Hollywood",
        "$sflixMain/ranking-list?id=414907768299210008&page_from=more_SUBJECTS_MOVIE" to "Bollywood",
        "$sflixMain/ranking-list?id=3859721901924910512&page_from=more_SUBJECTS_MOVIE" to "South Indian",
        "$sflixMain/ranking-list?id=4903182713986896328&page_from=more_SUBJECTS_MOVIE" to "Indian Drama",
        "$sflixMain/ranking-list?id=2602566563471442096&page_from=more_SUBJECTS_MOVIE" to "Trending Punjabi",
        "$sflixMain/ranking-list?id=4380734070238626200&page_from=more_SUBJECTS_MOVIE" to "K-Drama",
        "$sflixMain/ranking-list?id=8624142774394406504&page_from=more_SUBJECTS_MOVIE" to "C-Drama",
        "$sflixMain/ranking-list?id=8434602210994128512&page_from=more_SUBJECTS_MOVIE" to "Top Anime",
        "$sflixMain/ranking-list?id=5177200225164885656&page_from=more_SUBJECTS_MOVIE" to "Turkish Drama",
        "$sflixMain/ranking-list?id=1440506765396822800&page_from=more_SUBJECTS_MOVIE" to "Western TV",
        "$sflixMain/ranking-list?id=537172945375056936&page_from=more_SUBJECTS_MOVIE" to "Hot Short TV",
        "$tmdbBase/discover/movie?language=en-US&sort_by=popularity.desc&with_original_language=hi" to "Top 10 Hindi movies",
        "$tmdbBase/discover/movie?language=en-US&sort_by=popularity.desc&with_original_language=ta" to "Top 10 Tamil movies",
        "$tmdbBase/discover/movie?language=en-US&sort_by=popularity.desc&with_original_language=ml" to "Top 10 Malayalam movies",
        "$tmdbBase/discover/tv?language=en-US&sort_by=popularity.desc&with_original_language=hi" to "Top 10 Hindi series",
        "$tmdbBase/discover/tv?language=en-US&sort_by=popularity.desc&with_original_language=ta" to "Top 10 Tamil series",
        "$tmdbBase/discover/tv?language=en-US&sort_by=popularity.desc&with_original_language=te" to "Top 10 Telugu series",
        "$tmdbBase/discover/tv?language=en-US&sort_by=popularity.desc&with_original_language=ml" to "Top 10 Malayalam series",
        "$tmdbBase/discover/movie?language=en-US&sort_by=popularity.desc&with_watch_providers=337&watch_region=US" to "Popular movies on Disney+",
        "$tmdbBase/discover/tv?language=en-US&sort_by=popularity.desc&with_watch_providers=8&watch_region=US" to "Popular series on Netflix",
        "$tmdbBase/movie/top_rated?language=en-US" to "Top rated movies",
        "$tmdbBase/tv/top_rated?language=en-US" to "Top rated series",
        "$tmdbBase/movie/upcoming?language=en-US" to "Upcoming movies",
        "$tmdbBase/discover/movie?language=en-US&sort_by=popularity.desc&with_genres=28" to "Action",
        "$tmdbBase/discover/movie?language=en-US&sort_by=popularity.desc&with_genres=18" to "Drama",
        "$tmdbBase/discover/movie?language=en-US&sort_by=popularity.desc&with_genres=14" to "Fantasy",
        "$tmdbBase/discover/movie?language=en-US&sort_by=popularity.desc&with_genres=10751" to "Family",
        "$tmdbBase/discover/movie?language=en-US&sort_by=popularity.desc&with_genres=99" to "Documentary"
    )

    override val mainPage: List<MainPageData>
        get() {
            val settings = FlixtendedSettingsStore.load()
            val order = settings.homeSections.mapIndexed { index, section -> section.title to index }.toMap()
            return allHomePages.filter { FlixtendedSettingsStore.isHomeSectionEnabled(it.name, settings) }
                .sortedBy { order[it.name] ?: Int.MAX_VALUE }
        }

    private data class StreamPayload(
        val mediaType: String,
        val tmdbId: Int,
        val title: String,
        val season: Int? = null,
        val episode: Int? = null,
        val releaseYear: Int? = null,
        val runtimeMinutes: Int? = null,
        val countries: List<String> = emptyList(),
        val genres: List<String> = emptyList(),
        val languages: List<String> = emptyList(),
        val directUrl: String? = null,
        val dlhdId: String? = null,
        val poster: String? = null,
        val playerUrl: String? = null,
        val sflixSubjectId: String? = null,
        val sflixDetailPath: String? = null,
        val sflixDubsJson: String? = null,
        val sflixNeedsUnlock: Boolean = false
    ) {
        fun encode(): String {
            val json = JSONObject().apply {
                put("mediaType", mediaType)
                put("tmdbId", tmdbId)
                put("title", title)
                season?.let { put("season", it) }
                episode?.let { put("episode", it) }
                releaseYear?.let { put("releaseYear", it) }
                runtimeMinutes?.let { put("runtimeMinutes", it) }
                put("countries", countries.joinToString(","))
                put("genres", genres.joinToString(","))
                put("languages", languages.joinToString(","))
                directUrl?.let { put("directUrl", it) }
                dlhdId?.let { put("dlhdId", it) }
                poster?.let { put("poster", it) }
                playerUrl?.let { put("playerUrl", it) }
                sflixSubjectId?.let { put("sflixSubjectId", it) }
                sflixDetailPath?.let { put("sflixDetailPath", it) }
                if (sflixNeedsUnlock) put("sflixNeedsUnlock", true)
                sflixDubsJson?.let { put("sflixDubsJson", it) }
            }.toString()
            return "flixtended://" + Base64.encodeToString(
                json.toByteArray(Charsets.UTF_8),
                Base64.URL_SAFE or Base64.NO_WRAP
            )
        }

        companion object {
            fun decode(raw: String): StreamPayload? {
                return try {
                    val trimmed = if (raw.trim().startsWith('"')) {
                        (JSONTokener(raw).nextValue() as? String)?.trim() ?: return null
                    } else raw.trim()
                    if (trimmed.startsWith("tmdb:", ignoreCase = true)) {
                        val parts = trimmed.split(":")
                        if (parts.size >= 3) {
                            val type = if (parts[1].equals("tv", true)) "tv" else "movie"
                            val id = parts[2].toIntOrNull() ?: return null
                            return StreamPayload(
                                mediaType = type,
                                tmdbId = id,
                                title = "TMDB $id",
                                season = parts.getOrNull(3)?.toIntOrNull(),
                                episode = parts.getOrNull(4)?.toIntOrNull()
                            )
                        }
                    }
                    val jsonStr = when {
                        trimmed.contains("flixtended://") -> {
                            val b64 = trimmed.substringAfter("flixtended://")
                                .substringBefore("?")
                                .substringBefore("#")
                                .trim()
                            String(
                                Base64.decode(b64, Base64.URL_SAFE or Base64.NO_WRAP),
                                Charsets.UTF_8
                            )
                        }
                        trimmed.startsWith("{") -> trimmed
                        else -> return null
                    }
                    val obj = JSONObject(jsonStr)
                    val parsedType = when (obj.optString("mediaType", "movie").lowercase()) {
                        "tv", "series", "show" -> "tv"
                        "live", "iptv" -> "live"
                        else -> "movie"
                    }
                    StreamPayload(
                        mediaType = parsedType,
                        tmdbId = obj.optInt("tmdbId", 0),
                        title = obj.optString("title", ""),
                        season = obj.optInt("season", -1).takeIf { it > 0 },
                        episode = obj.optInt("episode", -1).takeIf { it > 0 },
                        releaseYear = obj.optInt("releaseYear", -1).takeIf { it > 0 },
                        runtimeMinutes = obj.optInt("runtimeMinutes", -1).takeIf { it > 0 },
                        countries = obj.optString("countries", "")
                            .split(",").map { it.trim() }.filter { it.isNotEmpty() },
                        genres = obj.optString("genres", "")
                            .split(",").map { it.trim() }.filter { it.isNotEmpty() },
                        languages = obj.optString("languages", "")
                            .split(",").map { it.trim() }.filter { it.isNotEmpty() },
                        directUrl = obj.optString("directUrl", "").takeIf { it.isNotBlank() },
                        dlhdId = obj.optString("dlhdId", "").takeIf { it.isNotBlank() },
                        poster = obj.optString("poster", "").takeIf { it.isNotBlank() },
                        playerUrl = obj.optString("playerUrl", "").takeIf { it.isNotBlank() },
                        sflixSubjectId = obj.optString("sflixSubjectId", "").takeIf { it.isNotBlank() },
                        sflixDetailPath = obj.optString("sflixDetailPath", "").takeIf { it.isNotBlank() },
                        sflixNeedsUnlock = obj.optBoolean("sflixNeedsUnlock", false),
                        sflixDubsJson = obj.optString("sflixDubsJson", "").takeIf { it.isNotBlank() }
                    ).takeIf { it.title.isNotBlank() }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    data class TmdbNamedItem(
        @JsonProperty("name") val name: String? = null,
        @JsonProperty("iso_3166_1") val isoCountry: String? = null,
        @JsonProperty("iso_639_1") val isoLang: String? = null
    )

    data class TmdbItem(
        @JsonProperty("id") val id: Int? = null,
        @JsonProperty("title") val title: String? = null,
        @JsonProperty("name") val name: String? = null,
        @JsonProperty("poster_path") val posterPath: String? = null,
        @JsonProperty("backdrop_path") val backdropPath: String? = null,
        @JsonProperty("overview") val overview: String? = null,
        @JsonProperty("release_date") val releaseDate: String? = null,
        @JsonProperty("first_air_date") val firstAirDate: String? = null,
        @JsonProperty("media_type") val mediaType: String? = null,
        @JsonProperty("runtime") val runtime: Int? = null,
        @JsonProperty("vote_average") val voteAverage: Double? = null,
        @JsonProperty("seasons") val seasons: List<TmdbSeason>? = null,
        @JsonProperty("genres") val genres: List<TmdbNamedItem>? = null,
        @JsonProperty("production_countries") val productionCountries: List<TmdbNamedItem>? = null,
        @JsonProperty("spoken_languages") val spokenLanguages: List<TmdbNamedItem>? = null
    )

    data class TmdbSeason(
        @JsonProperty("season_number") val seasonNumber: Int? = null,
        @JsonProperty("episode_count") val episodeCount: Int? = null
    )

    data class TmdbEpisode(
        @JsonProperty("name") val name: String? = null,
        @JsonProperty("overview") val overview: String? = null,
        @JsonProperty("episode_number") val episodeNumber: Int? = null,
        @JsonProperty("season_number") val seasonNumber: Int? = null,
        @JsonProperty("still_path") val stillPath: String? = null
    )

    data class TmdbSeasonDetails(
        @JsonProperty("episodes") val episodes: List<TmdbEpisode>? = null
    )

    data class TmdbSearchResponse(
        @JsonProperty("results") val results: List<TmdbItem>? = null,
        @JsonProperty("total_pages") val totalPages: Int? = null
    )

    private fun TmdbItem.toSearchResponse(forceType: TvType? = null): SearchResponse? {
        val itemId = id ?: return null
        val itemTitle = (title ?: name)?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val poster = posterPath?.takeIf { it.isNotBlank() }?.let { "$imgBase$it" }
        val isTv = forceType == TvType.TvSeries ||
            mediaType == "tv" ||
            (forceType == null && firstAirDate != null && title == null)
        val itemYear = (releaseDate ?: firstAirDate)?.take(4)?.toIntOrNull()

        val url = if (isTv) "$tmdbBase/tv/$itemId" else "$tmdbBase/movie/$itemId"
        return if (isTv) {
            newTvSeriesSearchResponse(itemTitle, url, TvType.TvSeries) {
                posterUrl = poster
                year = itemYear
            }
        } else {
            newMovieSearchResponse(itemTitle, url, TvType.Movie) {
                posterUrl = poster
                year = itemYear
            }
        }
    }

    private fun normalizeSflixPoster(raw: String?): String? {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() && !it.startsWith("data:", true) } ?: return null
        return runCatching { URI("$sflixMain/").resolve(value).toASCIIString() }.getOrNull()?.takeIf(::isWebUrl)
    }

    internal var transport: suspend (String, Map<String, String>) -> SflixReply = { url, headers ->
        val res = app.get(url, headers = headers, timeout = 10)
        SflixReply(res.code, res.text, res.headers["cf-mitigated"], res.headers["Retry-After"])
    }

    internal suspend fun checkSite(target: String = SFLIX_HOME): SflixStatus {
        val url = siteUrl(target)?.takeIf { it.startsWith("${SFLIX_HOME}detail/") } ?: SFLIX_HOME
        return try {
            val reply = transport(url, sflixReqHeaders)
            reply.problem(url)?.let { return it }
            val page = Jsoup.parse(reply.body, url)
            if (page.selectFirst("a[href*='/detail/'], script#__NUXT_DATA__") != null)
                SflixStatus("Site reachable", if (url == SFLIX_HOME) "The catalogue responded." else "The title page responded.", url, true)
            else SflixStatus("Unexpected page", "The site responded without a catalogue. Open it to check.", url)
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { SflixStatus("Check failed", "Check your network connection and retry.", url) }
    }

    private suspend fun fetchSflixDocument(url: String): Document {
        val target = siteUrl(url) ?: throw ErrorLoadingException("Invalid Sflix page address.")
        val reply = try { transport(target, sflixReqHeaders) }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) {
            SflixHealth.fail(SflixStatus("Network error", "Sflix did not respond. Check your connection and retry.", target))
        }
        reply.problem(target)?.let { SflixHealth.fail(it) }
        if (reply.body.trim().isEmpty()) SflixHealth.fail(SflixStatus("Empty page", "Sflix returned no content. Try again later.", target))
        return Jsoup.parse(reply.body, target)
    }

    private data class Card(val title: String, val path: String, val id: String, val type: TvType, val poster: String?, val year: Int?)
    private fun nuxt(document: Document): JSONArray? =
        document.selectFirst("script#__NUXT_DATA__, script[data-nuxt-data]")?.data()?.let {
            runCatching { JSONArray(it) }.getOrNull()
        }

    private fun cards(document: Document): Map<String, Card> {
        val arr = nuxt(document) ?: return emptyMap()
        val result = linkedMapOf<String, Card>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            if (!obj.has("detailPath") || !obj.has("title")) continue
            fun field(key: String): String {
                val v = obj.opt(key)
                return (if (v is Number) arr.opt(v.toInt()) else v)?.toString()?.trim().orEmpty()
                    .takeUnless { it == "null" || it.contains("{movietitle}") }.orEmpty()
            }
            val path = slug(field("detailPath")) ?: continue
            val title = field("title").takeIf { it.isNotEmpty() } ?: continue
            val cover = arr.optJSONObject(obj.optInt("cover", -1)) ?: obj.optJSONObject("cover")
            val poster = cover?.let { normalizeSflixPoster(arr.optString(it.optInt("url", -1), "").ifEmpty { it.optString("url", "") }) }
            val id = field("subjectId").takeIf(::validId).orEmpty()
            val type = if (field("subjectType") == "2") TvType.TvSeries else TvType.Movie
            if (path !in result || (result[path]?.id.isNullOrEmpty() && id.isNotEmpty()))
                result[path] = Card(title, path, id, type, poster, field("releaseDate").take(4).toIntOrNull())
        }
        return result
    }

    private fun result(item: Card): SearchResponse {
        val href = "$sflixMain/detail/${item.path}"
        return if (item.type == TvType.TvSeries) {
            newTvSeriesSearchResponse(item.title, href, item.type) {
                this.year = item.year
                posterUrl = item.poster
                posterHeaders = sflixPosterHeaders
            }
        } else newMovieSearchResponse(item.title, href, item.type) {
            this.year = item.year
                posterUrl = item.poster
            posterHeaders = sflixPosterHeaders
        }
    }

    private fun Element.toSflixSearchResult(index: Map<String, Card>): SearchResponse? {
        val anchor = if (tagName() == "a") this else selectFirst("a[href]") ?: return null
        val path = slug(anchor.attr("href")) ?: return null
        val known = index[path]
        val image = anchor.selectFirst("img.banner, .video-item-cover img, img")
        val title = listOfNotNull(known?.title,
            anchor.attr("title").replace(Regex("""(?i)^go to\s+|\s+detail page$"""), ""),
            anchor.selectFirst(".subject-card-bottom h2, .video-name h3, h3.text, .video-name")?.text(),
            image?.attr("alt")).map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.contains("{movietitle}") }
            ?: return null
        val poster = known?.poster ?: normalizeSflixPoster(image?.let { it.attr("data-src").ifEmpty { it.attr("src") } })
        return result(Card(title, path, known?.id.orEmpty(), known?.type ?: TvType.Movie, poster, known?.year))
    }

    private fun rankingId(url: String): String? {
        if (url.substringBefore('?') != "$sflixMain/ranking-list" && url.substringBefore('?') != "/ranking-list") return null
        return url.substringAfter('?', "").split('&').firstOrNull { it.startsWith("id=") }
            ?.substringAfter('=')?.takeIf(::validId)
    }

    private val rankingRows = allHomePages.mapNotNull { row ->
        rankingId(row.data)?.let { it to row.name }
    }.toMap()

    // The HTML ranking page always renders the same preview, even with ?page=2.
    private suspend fun rankingPage(id: String, page: Int, request: MainPageRequest): HomePageResponse? {
        val url = "${sflixApiDomains.first()}/wefeed-h5api-bff/ranking-list/content?id=$id&page=$page&perPage=48"
        val headers = mapOf("Accept" to "application/json", "Origin" to sflixMain,
            "Referer" to "$sflixMain/", "x-request-lang" to "en")
        val reply = try {
            transport(url, headers)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            return null
        }
        reply.problem(request.data)?.let { issue ->
            if (issue.challenge || reply.code in listOf(401, 403, 429, 451)) SflixHealth.fail(issue)
            return null
        }
        val data = runCatching { JSONObject(reply.body).optJSONObject("data") }.getOrNull() ?: return null
        val subjects = data.optJSONArray("subjectList") ?: return null
        val pager = data.optJSONObject("pager")
        if (pager != null && pager.optInt("page", page) != page) return null
        val items = (0 until subjects.length()).mapNotNull { index ->
            val item = subjects.optJSONObject(index) ?: return@mapNotNull null
            val path = slug(item.optString("detailPath")) ?: return@mapNotNull null
            val title = item.optString("title", "").trim()
            if (title.isEmpty() || title == "null" || title.contains("{movietitle}")) return@mapNotNull null
            val cover = item.optJSONObject("cover")
            val poster = normalizeSflixPoster(cover?.optString("url")?.takeUnless { it == "null" })
                ?: normalizeSflixPoster(cover?.optString("thumbnail")?.takeUnless { it == "null" })
            val type = if (item.optInt("subjectType") == 2) TvType.TvSeries else TvType.Movie
            result(Card(title, path, item.optString("subjectId"), type, poster,
                item.optString("releaseDate").take(4).toIntOrNull()))
        }.distinctBy { it.url }
        if (items.isEmpty() && page == 1) return null
        // The catalogue can return a partial page while more titles are still available.
        val more = items.isNotEmpty() && pager?.optBoolean("hasMore") == true &&
            pager.optInt("nextPage", page + 1) == page + 1
        return newHomePageResponse(request.name, items, hasNext = more)
    }

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
        if (page == 1) com.lagradost.cloudstream3.CloudStreamApp.context?.let {
            com.hungrysturdy.support.CommunitySupport.onProviderOpened(it, "Flixtended")
        }
        val settings = FlixtendedSettingsStore.load()
        if (!FlixtendedSettingsStore.isHomeSectionEnabled(request.name, settings)) {
            return newHomePageResponse(request.name, emptyList(), hasNext = false)
        }
        if (request.data == "iptv://indian") {
            val channels = fetchIptvChannels(mode = "indian")
            return newHomePageResponse(
                list = HomePageList(name = request.name, list = channels, isHorizontalImages = true),
                hasNext = false
            )
        }
        if (request.data == "iptv://international") {
            val channels = fetchIptvChannels(mode = "international")
            return newHomePageResponse(
                list = HomePageList(name = request.name, list = channels, isHorizontalImages = true),
                hasNext = false
            )
        }
        if (request.data.startsWith(sflixMain, ignoreCase = true)) {
            rankingId(request.data)?.let { id ->
                rankingPage(id, page.coerceAtLeast(1), request)?.let { return it }
            }
            // A preview is useful on a failed first request, never as a later page.
            if (page > 1) return newHomePageResponse(request.name, emptyList(), hasNext = false)
            val document = fetchSflixDocument(request.data)
            val nuxtPosters = cards(document)

            if (request.data.trimEnd('/') == sflixMain) {
                val sections = document.select("section.comp-box")
                val previewUrls = mutableSetOf<String>()
                val shelves = linkedMapOf<String, MutableList<SearchResponse>>()
                for (section in sections) {
                    val items = section.select("a.video-item, a.subject-card, a[href*='/detail/']")
                        .mapNotNull { it.toSflixSearchResult(nuxtPosters) }
                    val sectionTitle = section.selectFirst("h2.action-title")?.text()?.trim()
                        ?.dropWhile { !it.isLetterOrDigit() }?.ifEmpty { null } ?: continue
                    items.mapTo(previewUrls) { it.url }
                    // A short preview with the same name can replace the full paginated row in the host.
                    val id = section.selectFirst("a[href*='/ranking-list?']")?.attr("href")?.let(::rankingId)
                    if (id in rankingRows || rankingRows.values.any { it.equals(sectionTitle, true) }) continue
                    if (items.isEmpty() || !FlixtendedSettingsStore.isHomeSectionEnabled(sectionTitle, settings)) continue
                    val name = shelves.keys.firstOrNull { it.equals(sectionTitle, true) }
                        ?: if (sectionTitle.equals(request.name, true)) request.name else sectionTitle
                    shelves.getOrPut(name) { mutableListOf() }.addAll(items)
                }
                if (sections.isNotEmpty()) {
                    val extra = nuxtPosters.values.filter { it.id.isNotEmpty() && it.poster != null }
                        .map { result(it) }.filterNot { it.url in previewUrls }
                    // Keep the full selection accessible through Featured, including titles beyond
                    // the visible previews. Only include shelves that survived the user's filters.
                    val featured = (extra + shelves.values.flatten()).distinctBy { it.url }
                    if (featured.isNotEmpty()) shelves[request.name] = featured.toMutableList()
                    val homeLists = shelves.map { (title, items) ->
                        HomePageList(title, items.distinctBy { it.url })
                    }
                    val order = settings.homeSections.mapIndexed { i, section -> section.title to i }.toMap()
                    return newHomePageResponse(homeLists.sortedBy { order[it.name] ?: Int.MAX_VALUE }, hasNext = false)
                }
            }

            val rendered = document.select("a.video-item, a.subject-card, a[href*='/detail/']")
                .mapNotNull { it.toSflixSearchResult(nuxtPosters) }
            val items = (rendered + nuxtPosters.values.map { result(it) }).distinctBy { it.url }
            return newHomePageResponse(request.name, items, hasNext = false)
        }

        val sep = if (request.data.contains("?")) "&" else "?"
        val url = "${request.data}${sep}page=$page"
        val res = tmdbGet(url).parsedSafe<TmdbSearchResponse>()
        val isTv = request.data.contains("/tv")

        val items = res?.results.orEmpty().mapNotNull { item ->
            item.toSearchResponse(if (isTv) TvType.TvSeries else TvType.Movie)
        }

        val hasNext = items.isNotEmpty() && (res?.totalPages?.let { page < it } ?: true)
        return newHomePageResponse(request.name, items, hasNext = hasNext)
    }

    private suspend fun searchSflix(query: String): List<SearchResponse> {
        val document = fetchSflixDocument("$sflixMain/search-result?keyword=${urlEncode(query)}")
        val index = cards(document)
        return document.select("a.video-item, a.subject-card, a[href*='/detail/']")
            .mapNotNull { it.toSflixSearchResult(index) }.distinctBy { it.url }
            .ifEmpty { index.values.map { result(it) } }
    }

    override suspend fun search(query: String): List<SearchResponse> = coroutineScope {
        val q = query.trim()
        if (q.isEmpty()) return@coroutineScope emptyList()
        val settings = FlixtendedSettingsStore.load()
        fun branch(block: suspend () -> List<SearchResponse>) = async {
            withTimeoutOrNull(8_000L) { runCatchingCancellable { block() }.getOrNull() }.orEmpty()
        }
        val live = branch { fetchIptvChannels(searchQuery = q, mode = "all") }
        val titles = branch { if ("sflix_api" in settings.disabledProviders) emptyList() else searchSflix(q) }
        fun tmdb(kind: String, type: TvType) = branch {
            val url = "$tmdbBase/search/$kind?query=${urlEncode(q)}&include_adult=false"
            tmdbGet(url).parsedSafe<TmdbSearchResponse>()?.results.orEmpty().mapNotNull { it.toSearchResponse(type) }
        }
        val movies = tmdb("movie", TvType.Movie)
        val shows = tmdb("tv", TvType.TvSeries)
        (titles.await() + movies.await() + shows.await() + live.await()).distinctBy { it.url }
    }

    override suspend fun load(url: String): LoadResponse? {
        if (url.contains("flixtended://")) {
            val payload = StreamPayload.decode(url) ?: return null
            return newLiveStreamLoadResponse(payload.title, url, payload.encode()) {
                posterUrl = payload.poster
                plot = "Live TV Channel · ${payload.title}"
            }
        }

        if (url.contains("/detail/") && (siteUrl(url) != null || url.startsWith("http://sflix.film/"))) {
            return loadSflixDetail(url)
        }

        val normalizedTmdbUrl = if (url.startsWith("tmdb:", ignoreCase = true)) {
            val parts = url.split(":")
            if (parts.size < 3) return null
            val type = if (parts[1].equals("tv", true)) "tv" else "movie"
            val id = parts[2].toIntOrNull() ?: return null
            "$tmdbBase/$type/$id"
        } else {
            url
        }

        val isTv = normalizedTmdbUrl.contains("/tv/")
        val extraMetadata = if (FlixtendedSettingsStore.load().enableTmdbEnrichment)
            "external_ids,credits,videos,recommendations" else "external_ids"
        val detailsUrl = "$normalizedTmdbUrl?language=en-US&append_to_response=$extraMetadata"
        val rawText = tmdbGet(detailsUrl).text
        val rootNode = runCatchingCancellable { mapper.readTree(rawText) }.getOrNull() ?: return null
        val details = runCatchingCancellable { mapper.readerFor(TmdbItem::class.java).without(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue<TmdbItem>(rootNode) }.getOrNull() ?: return null
        val tmdbId = details.id ?: return null

        val itemTitle = (details.title ?: details.name)?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val poster = details.posterPath?.takeIf { it.isNotBlank() }?.let { "$imgBase$it" }
        val backdrop = details.backdropPath?.takeIf { it.isNotBlank() }?.let { "$imgBase$it" }
        val dateStr = details.releaseDate ?: details.firstAirDate
        val year = dateStr?.take(4)?.toIntOrNull()
        val imdbId = rootNode.path("external_ids").path("imdb_id").asText("").takeIf { it.isNotBlank() }
        val trailerKey = rootNode.path("videos").path("results")
            .firstOrNull { it.path("site").asText("").equals("YouTube", true) }
            ?.path("key")?.asText("")?.takeIf { it.isNotBlank() }
        val trailerUrl = trailerKey?.let { "https://www.youtube.com/watch?v=$it" }

        val actors = rootNode.path("credits").path("cast").take(12).mapNotNull { actor ->
            val actorName = actor.path("name").asText("").trim()
            if (actorName.isBlank()) return@mapNotNull null
            val profile = actor.path("profile_path").asText("").takeIf { it.isNotBlank() }?.let { "$imgBase$it" }
            Actor(actorName, profile)
        }

        val recommendations = rootNode.path("recommendations").path("results").mapNotNull { rec ->
            val recId = rec.path("id").asInt(0)
            if (recId <= 0) return@mapNotNull null
            val recIsTv = rec.path("media_type").asText(if (isTv) "tv" else "movie") == "tv"
            val recTitle = rec.path(if (recIsTv) "name" else "title").asText("").trim()
            if (recTitle.isBlank()) return@mapNotNull null
            val recPoster = rec.path("poster_path").asText("").takeIf { it.isNotBlank() }?.let { "$imgBase$it" }
            val recUrl = if (recIsTv) "$tmdbBase/tv/$recId" else "$tmdbBase/movie/$recId"
            if (recIsTv) {
                newTvSeriesSearchResponse(recTitle, recUrl, TvType.TvSeries) { posterUrl = recPoster }
            } else {
                newMovieSearchResponse(recTitle, recUrl, TvType.Movie) { posterUrl = recPoster }
            }
        }

        val countries = details.productionCountries.orEmpty().mapNotNull {
            it.name?.takeIf { s -> s.isNotBlank() } ?: it.isoCountry
        }
        val genres = details.genres.orEmpty().mapNotNull { it.name?.takeIf { s -> s.isNotBlank() } }
        val languages = details.spokenLanguages.orEmpty().mapNotNull {
            it.name?.takeIf { s -> s.isNotBlank() } ?: it.isoLang
        }

        return if (isTv) {
            val episodes = mutableListOf<Episode>()
            val validSeasons = details.seasons.orEmpty().filter { (it.seasonNumber ?: 0) > 0 }

            for (season in validSeasons) {
                val sNum = season.seasonNumber ?: continue
                val seasonUrl = "$normalizedTmdbUrl/season/$sNum?language=en-US"
                val seasonData = runCatchingCancellable { tmdbGet(seasonUrl).parsedSafe<TmdbSeasonDetails>() }.getOrNull()
                val epList = seasonData?.episodes.orEmpty()

                if (epList.isNotEmpty()) {
                    for (ep in epList) {
                        val epNum = ep.episodeNumber ?: continue
                        val payloadData = StreamPayload(
                            mediaType = "tv",
                            tmdbId = tmdbId,
                            title = itemTitle,
                            season = sNum,
                            episode = epNum,
                            releaseYear = year,
                            countries = countries,
                            genres = genres,
                            languages = languages
                        ).encode()

                        episodes.add(
                            newEpisode(payloadData) {
                                name = ep.name?.takeIf { it.isNotBlank() } ?: "Episode $epNum"
                                this.season = sNum
                                this.episode = epNum
                                this.description = ep.overview?.takeIf { it.isNotBlank() }
                                posterUrl = ep.stillPath?.takeIf { it.isNotBlank() }?.let { "$imgBase$it" }
                            }
                        )
                    }
                } else {
                    val count = (season.episodeCount ?: 1).coerceAtLeast(1)
                    for (epNum in 1..count) {
                        val payloadData = StreamPayload(
                            mediaType = "tv",
                            tmdbId = tmdbId,
                            title = itemTitle,
                            season = sNum,
                            episode = epNum,
                            releaseYear = year,
                            countries = countries,
                            genres = genres,
                            languages = languages
                        ).encode()

                        episodes.add(
                            newEpisode(payloadData) {
                                name = "Episode $epNum"
                                this.season = sNum
                                this.episode = epNum
                            }
                        )
                    }
                }
            }

            if (episodes.isEmpty()) {
                val fallbackData = StreamPayload(
                    mediaType = "tv",
                    tmdbId = tmdbId,
                    title = itemTitle,
                    season = 1,
                    episode = 1,
                    releaseYear = year,
                    countries = countries,
                    genres = genres,
                    languages = languages
                ).encode()
                episodes.add(
                    newEpisode(fallbackData) {
                        name = "Episode 1"
                        this.season = 1
                        this.episode = 1
                    }
                )
            }

            newTvSeriesLoadResponse(itemTitle, url, TvType.TvSeries, episodes) {
                posterUrl = poster
                backgroundPosterUrl = backdrop
                plot = details.overview
                this.year = year
                this.tags = genres
                this.score = details.voteAverage?.let { Score.from10(it) }
                this.recommendations = recommendations
                if (actors.isNotEmpty()) addActors(actors.map { it.name })
                addImdbId(imdbId)
                addTMDbId(tmdbId.toString())
                addTrailer(trailerUrl)
            }
        } else {
            val payloadData = StreamPayload(
                mediaType = "movie",
                tmdbId = tmdbId,
                title = itemTitle,
                releaseYear = year,
                runtimeMinutes = details.runtime,
                countries = countries,
                genres = genres,
                languages = languages
            ).encode()

            newMovieLoadResponse(itemTitle, url, TvType.Movie, payloadData) {
                posterUrl = poster
                backgroundPosterUrl = backdrop
                plot = details.overview
                this.year = year
                this.duration = details.runtime
                this.tags = genres
                this.score = details.voteAverage?.let { Score.from10(it) }
                this.recommendations = recommendations
                if (actors.isNotEmpty()) addActors(actors.map { it.name })
                addImdbId(imdbId)
                addTMDbId(tmdbId.toString())
                addTrailer(trailerUrl)
            }
        }
    }

    private suspend fun lookupTmdbMatch(title: String, isTv: Boolean, year: Int?): Int {
        return runCatchingCancellable {
            val endpoint = if (isTv) "tv" else "movie"
            val qUrl = "$tmdbBase/search/$endpoint?query=${urlEncode(title)}&include_adult=false"
            val results = tmdbGet(qUrl).parsedSafe<TmdbSearchResponse>()?.results.orEmpty()
            var bestId = 0
            var bestScore = 0.0
            for (item in results) {
                val cTitle = (item.title ?: item.name)?.trim().orEmpty()
                if (cTitle.isBlank()) continue
                var score = matchTitleScore(title, cTitle)
                val cYear = (item.releaseDate ?: item.firstAirDate)?.take(4)?.toIntOrNull()
                if (year != null && cYear != null && year == cYear) score += 15.0
                if (score > bestScore) {
                    bestScore = score
                    bestId = item.id ?: 0
                }
            }
            if (bestScore >= 35.0) bestId else 0
        }.getOrDefault(0)
    }

    private data class SflixDetails(
        val pageUrl: String, val title: String, val poster: String?, val description: String?,
        val ratingStr: String?, val year: Int?, val genres: List<String>, val actors: List<String>,
        val recommendations: List<SearchResponse>, val subjectId: String, val path: String, val type: Int,
        val trailer: String?, val dubs: JSONArray, val seasons: List<Pair<Int, Int>>, val unlock: Boolean
    )

    private suspend fun parseSflixDetail(url: String): SflixDetails {
        val path = slug(url) ?: throw ErrorLoadingException("Open the title from Sflix search again.")
        val pageUrl = "$sflixMain/detail/$path"
        val document = fetchSflixDocument(pageUrl)
        val nuxtPosters = cards(document)
        val known = nuxtPosters[path]

        var title = known?.title ?: document.selectFirst("h1.content-title, h1[itemprop=name], h2.title")?.text()?.trim().orEmpty()
        if (title.isEmpty()) title = document.selectFirst("meta[property=og:title]")?.attr("content")
            ?.removePrefix("SFlix | Watch ")?.removeSuffix(" Free Online in HD")?.trim().orEmpty()
        var poster = document.selectFirst("div.info-image img")?.let { normalizeSflixPoster(it.attr("data-src").ifEmpty { it.attr("src") }) }
            ?: normalizeSflixPoster(document.selectFirst("meta[property=og:image]")?.attr("content"))
        var description = document.selectFirst("p.content-desc")?.text()?.trim() ?: document.selectFirst("meta[property=og:description]")?.attr("content")
        var ratingStr = document.selectFirst("div.rate-num")?.text()?.let { Regex("""(\d+(\.\d+)?)""").find(it)?.groupValues?.get(1) }

        val labelTexts = document.select("div.content-label-desc > div").map { it.text().trim() }.filter { it.isNotEmpty() }
        var year = labelTexts.firstOrNull { it.matches(Regex("""\d{4}""")) }?.toIntOrNull()
        var genres = labelTexts.dropWhile { !it.matches(Regex("""\d{4}""")) }.drop(1).filter { it.length > 2 && it != "United States" && it != "United Kingdom" }

        val actors = document.select("section.top-cast-warp a.star-item").mapNotNull { star -> star.selectFirst(".star-name")?.text()?.trim() }.distinct()
        val recommendations = document.select("section.more-like-warp a.video-item").mapNotNull { it.toSflixSearchResult(nuxtPosters) }

        var subjectId = known?.id.orEmpty().ifEmpty { idFrom(url) }
        var needsUnlock = false
        var detailPath = path
        var subjectType = if (known?.type == TvType.TvSeries) 2 else 1
        var trailerUrl: String? = null
        val dubServers = JSONArray()
        val seasonDefs = mutableListOf<Pair<Int, Int>>()

        val nuxtArr = nuxt(document)
        if (nuxtArr != null) {
            val rootObj = (0 until nuxtArr.length()).asSequence().mapNotNull { nuxtArr.optJSONObject(it) }
                .firstOrNull { obj ->
                    val subject = nuxtArr.optJSONObject(obj.optInt("subject", -1))
                    val candidate = subject?.let { slug(nuxtArr.optString(it.optInt("detailPath", -1), "")) }
                    subject != null && (candidate == path || (candidate == null && obj.has("resource")))
                }
            val subjectObj = rootObj?.let { nuxtArr.optJSONObject(it.optInt("subject", -1)) }
            needsUnlock = rootObj?.let { nuxtArr.optBoolean(it.optInt("adUnlockRequired", -1), false) } ?: false
            if (rootObj != null && nuxtArr.optBoolean(rootObj.optInt("isForbid", -1), false))
                SflixHealth.fail(SflixStatus("Title restricted", "This title is restricted by the site.", pageUrl))
            if (subjectId.isEmpty()) subjectId = idFrom(document.selectFirst("link[rel=canonical]")?.attr("href").orEmpty())
            if (subjectObj != null) {
                subjectObj.optInt("subjectId", -1).takeIf { it >= 0 }?.let {
                    val idVal = nuxtArr.optString(it)
                    if (validId(idVal)) subjectId = idVal
                }
                subjectObj.optInt("subjectType", -1).takeIf { it >= 0 }?.let {
                    subjectType = nuxtArr.optInt(it, subjectType)
                }
                subjectObj.optInt("detailPath", -1).takeIf { it >= 0 }?.let {
                    val dp = nuxtArr.optString(it)
                    slug(dp)?.let { detailPath = it }
                }
                subjectObj.optInt("title", -1).takeIf { it >= 0 }?.let {
                    val t = nuxtArr.optString(it)
                    if (t.isNotEmpty() && !t.contains("{movietitle}")) title = t
                }
                subjectObj.optInt("description", -1).takeIf { it >= 0 }?.let {
                    val d = nuxtArr.optString(it)
                    if (d.isNotEmpty()) description = d
                }
                subjectObj.optInt("imdbRatingValue", -1).takeIf { it >= 0 }?.let {
                    val r = nuxtArr.optString(it)
                    if (r.isNotEmpty()) ratingStr = r
                }
                subjectObj.optInt("genre", -1).takeIf { it >= 0 }?.let { idx ->
                    val g = nuxtArr.optString(idx)
                    if (g.isNotEmpty()) genres = g.split(",").map { it.trim() }
                }
                subjectObj.optInt("releaseDate", -1).takeIf { it >= 0 }?.let { idx ->
                    val rd = nuxtArr.optString(idx)
                    if (rd.length >= 4) year = rd.take(4).toIntOrNull() ?: year
                }
                subjectObj.optInt("cover", -1).takeIf { it >= 0 }?.let { coverIdx ->
                    val coverObj = nuxtArr.optJSONObject(coverIdx)
                    val urlIdx = coverObj?.optInt("url", -1) ?: -1
                    if (urlIdx >= 0) poster = normalizeSflixPoster(nuxtArr.optString(urlIdx)) ?: poster
                }

                val trailerObj = subjectObj.optInt("trailer", -1).takeIf { it >= 0 }?.let { nuxtArr.optJSONObject(it) }
                val videoAddrObj = trailerObj?.optInt("videoAddress", -1)?.takeIf { it >= 0 }?.let { nuxtArr.optJSONObject(it) }
                trailerUrl = videoAddrObj?.optInt("url", -1)?.takeIf { it >= 0 }?.let { nuxtArr.optString(it) }?.takeIf { it.startsWith("http") }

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

            val resourceObj = rootObj?.optInt("resource", -1)?.takeIf { it >= 0 }?.let { nuxtArr.optJSONObject(it) }
            val seasonsArr = resourceObj?.optInt("seasons", -1)?.takeIf { it >= 0 }?.let { nuxtArr.optJSONArray(it) }

            if (seasonsArr != null) {
                for (s in 0 until seasonsArr.length()) {
                    val seObj = nuxtArr.optJSONObject(seasonsArr.optInt(s, -1)) ?: continue
                    val seasonNum = seObj.optInt("se", -1).takeIf { it >= 0 }?.let { nuxtArr.optInt(it, s + 1) } ?: (s + 1)
                    val maxEp = nuxtArr.optInt(seObj.optInt("maxEp", -1), 1).coerceIn(0, 2000)

                    if (subjectType == 2 || maxEp > 1 || seasonsArr.length() > 1) {
                        seasonDefs.add(seasonNum.coerceAtLeast(1) to maxEp)
                    }
                }
            }
        }
        if (title.isEmpty()) SflixHealth.fail(SflixStatus("Title unavailable", "No matching title metadata was returned. Reopen the title from search.", pageUrl))
        if (poster.isNullOrEmpty()) poster = known?.poster
        SflixHealth.record(when {
            subjectId.isEmpty() -> SflixStatus("Missing title ID", "Open the title on Sflix or refresh its details.", pageUrl)
            needsUnlock -> SflixStatus("Details loaded", "The website may ask you to unlock this title. Try playback first.", pageUrl, true)
            else -> SflixStatus("Details loaded", "Title metadata is available. Playback has not been checked.", pageUrl, true)
        })
        return SflixDetails(pageUrl, title, poster, description, ratingStr, year, genres, actors,
            recommendations, subjectId, detailPath, subjectType, trailerUrl, dubServers, seasonDefs, needsUnlock)
    }

    private suspend fun loadSflixDetail(url: String): LoadResponse {
        val (pageUrl, title, poster, description, ratingStr, year, genres, actors, recommendations,
            subjectId, detailPath, subjectType, trailerUrl, dubServers, seasonDefs, needsUnlock) = parseSflixDetail(url)
        val isSeries = subjectType == 2 || seasonDefs.isNotEmpty()
        val resolvedTmdbId = if (FlixtendedSettingsStore.load().enableTmdbEnrichment) {
            withTimeoutOrNull(3_000L) { lookupTmdbMatch(title.substringBefore(" ["), isSeries, year) } ?: 0
        } else 0
        val dubsStr = dubServers.takeIf { it.length() > 0 }?.toString()

        return if (isSeries) {
            val episodes = mutableListOf<Episode>()
            val activeSeasons = if (seasonDefs.isNotEmpty()) seasonDefs else listOf(1 to 1)
            for ((sNum, maxEp) in activeSeasons) {
                for (ep in 1..maxEp.coerceAtLeast(1)) {
                    if (episodes.size >= 5000) break
                    val payloadData = StreamPayload(
                        mediaType = "tv",
                        tmdbId = resolvedTmdbId,
                        title = title,
                        season = sNum,
                        episode = ep,
                        releaseYear = year,
                        genres = genres,
                        sflixSubjectId = subjectId.takeIf { it.isNotBlank() },
                        sflixDetailPath = detailPath.takeIf { it.isNotBlank() },
                        sflixNeedsUnlock = needsUnlock,
                        sflixDubsJson = dubsStr
                    ).encode()
                    episodes.add(newEpisode(payloadData) {
                        this.name = "Episode $ep"
                        this.season = sNum
                        this.episode = ep
                    })
                }
            }
            newTvSeriesLoadResponse(title, pageUrl, TvType.TvSeries, episodes) {
                this.posterUrl = poster
                this.posterHeaders = sflixPosterHeaders
                this.year = year
                this.plot = description
                this.tags = genres
                this.score = Score.from10(ratingStr)
                this.recommendations = recommendations
                if (resolvedTmdbId > 0) addTMDbId(resolvedTmdbId.toString())
                addActors(actors)
                addTrailer(trailerUrl)
            }
        } else {
            val moviePayloadData = StreamPayload(
                mediaType = "movie",
                tmdbId = resolvedTmdbId,
                title = title,
                releaseYear = year,
                genres = genres,
                sflixSubjectId = subjectId.takeIf { it.isNotBlank() },
                sflixDetailPath = detailPath.takeIf { it.isNotBlank() },
                sflixNeedsUnlock = needsUnlock,
                sflixDubsJson = dubsStr
            ).encode()
            newMovieLoadResponse(title, pageUrl, TvType.Movie, moviePayloadData) {
                this.posterUrl = poster
                this.posterHeaders = sflixPosterHeaders
                this.year = year
                this.plot = description
                this.tags = genres
                this.score = Score.from10(ratingStr)
                this.recommendations = recommendations
                if (resolvedTmdbId > 0) addTMDbId(resolvedTmdbId.toString())
                addActors(actors)
                addTrailer(trailerUrl)
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val payload = StreamPayload.decode(data)
        if (payload == null) {
            val trimmed = data.trim()
            if ((trimmed.startsWith("http://") || trimmed.startsWith("https://")) &&
                !trimmed.contains("themoviedb.org", ignoreCase = true)
            ) {
                return emitLink(
                    callback = callback,
                    sourceName = "Live",
                    streamName = "Live",
                    url = trimmed,
                    isM3u8 = trimmed.contains(".m3u8", ignoreCase = true)
                )
            }
            return false
        }

        if (payload.mediaType == "live") {
            var liveFound = false
            if (!payload.directUrl.isNullOrBlank()) {
                if (emitLink(
                        callback = callback,
                        sourceName = "Live",
                        streamName = "Live · ${payload.title}",
                        url = payload.directUrl,
                        isM3u8 = payload.directUrl.contains(".m3u8", ignoreCase = true)
                    )
                ) {
                    liveFound = true
                }
            }
            if (!payload.dlhdId.isNullOrBlank()) {
                if (resolveDlhdChannelStream(payload.dlhdId, payload.title, callback, payload.playerUrl)) {
                    liveFound = true
                }
            }
            if (!liveFound) {
                val matched = fetchIptvRawChannels(searchQuery = payload.title, mode = "all")
                for (ch in matched) {
                    if (ch.directUrl != null && emitLink(
                            callback = callback,
                            sourceName = "Live",
                            streamName = "Live · ${ch.name}",
                            url = ch.directUrl,
                            isM3u8 = ch.directUrl.contains(".m3u8", ignoreCase = true)
                        )
                    ) {
                        liveFound = true
                    } else if (ch.dlhdId != null && resolveDlhdChannelStream(ch.dlhdId, ch.name, callback, ch.playerUrl)) {
                        liveFound = true
                    }
                }
            }
            return liveFound
        }

        val settings = FlixtendedSettingsStore.load()
        val startedAt = SystemClock.elapsedRealtime()
        var firstLinkMs = 0L
        var accepted = 0
        var filtered = 0
        val sources = linkedSetOf<String>()
        val sourceCounts = mutableMapOf<String, Int>()
        val seen = mutableSetOf<List<Any>>()
        val subtitleSeen = ConcurrentHashMap.newKeySet<String>()
        val subtitleLock = Any()
        val safeSubtitle: (SubtitleFile) -> Unit = { sub ->
            synchronized(subtitleLock) {
                if (subtitleSeen.add("${sub.lang}|${sub.url}")) subtitleCallback(sub)
            }
        }

        coroutineScope {
            // Serial delivery keeps per-source limits, deduplication and UI callbacks consistent.
            val queue = Channel<ExtractorLink>(Channel.UNLIMITED)
            val consumer = launch {
                for (link in queue) {
                    if (!FlixtendedSettingsStore.shouldEmitLink(link.name, link.url, link.quality, settings)) {
                        filtered++
                        continue
                    }
                    val key = listOf<Any>(link.url, link.referer, link.headers, link.quality, link.type, link.name)
                    if (!seen.add(key)) continue
                    val source = link.source.ifBlank { "Unknown" }
                    val count = sourceCounts[source] ?: 0
                    if (settings.linksPerSource > 0 && count >= settings.linksPerSource) continue
                    val formatted = if (settings.appearanceFormat == "Classic" && settings.appearancePreset == "Original") {
                        link
                    } else if (link.javaClass != ExtractorLink::class.java) {
                        // Keep specialized links (including DRM and playlists) intact.
                        link
                    } else {
                        val langTag = Regex("""\[(HI|EN|TA|TE|ML|KN|KO|JA|MULTI|DUAL)]""", RegexOption.IGNORE_CASE)
                            .find(link.name)?.groupValues?.get(1).orEmpty()
                        val qualityLabel = link.quality.takeIf { it > 0 && it != Qualities.Unknown.value }?.let { "${it}p" }.orEmpty()
                        val extra = link.name.removePrefix(link.source)
                            .replace(Regex("""\[(HI|EN|TA|TE|ML|KN|KO|JA|MULTI|DUAL)]""", RegexOption.IGNORE_CASE), "")
                            .replace(Regex("""\b\d{3,4}p\b""", RegexOption.IGNORE_CASE), "").trim(' ', '·', '|', '-')
                        newExtractorLink(source, FlixtendedSettingsStore.formatLinkName(source, langTag, qualityLabel, extra, settings), link.url, link.type) {
                            referer = link.referer
                            headers = link.headers
                            quality = link.quality
                            extractorData = link.extractorData
                            audioTracks = link.audioTracks
                        }
                    }
                    callback(formatted)
                    sourceCounts[source] = count + 1
                    if (accepted == 0) firstLinkMs = (SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(1)
                    accepted++
                    sources.add(source)
                }
            }
            val permits = Semaphore(settings.providersAtOnce.coerceIn(1, 25))
            val jobs = mutableListOf<kotlinx.coroutines.Job>()
            fun provider(id: String, resolve: suspend ((ExtractorLink) -> Unit) -> Unit) {
                if (!FlixtendedSettingsStore.isProviderEnabled(id, settings)) return
                jobs += launch {
                    permits.withPermit {
                        val start = SystemClock.elapsedRealtime()
                        val rawLinks = AtomicInteger(0)
                        try {
                            withTimeoutOrNull(FlixtendedSettingsStore.getProviderTimeoutMs(id, settings)) {
                                val taskContext = coroutineContext
                                resolve { link ->
                                    taskContext.ensureActive()
                                    rawLinks.incrementAndGet()
                                    queue.trySend(link)
                                }
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            android.util.Log.w("Flixtended", "Provider $id failed: ${error.javaClass.simpleName}")
                        } finally {
                            if (coroutineContext.isActive) {
                                FlixtendedSettingsStore.recordProviderRun(id, rawLinks.get(), SystemClock.elapsedRealtime() - start)
                            }
                        }
                    }
                }
            }
            provider("scraper") {
                resolveScraperApi(payload, safeSubtitle, it)
                fetchScraperSubtitles(payload, safeSubtitle)
            }
            provider("castle") { resolveCastle(payload, safeSubtitle, it) }
            provider("netmirror") { resolveNetMirror(payload, safeSubtitle, it) }
            provider("mxplayer") { resolveMxPlayer(payload, it) }
            provider("dramacool") { resolveDramacool(payload, safeSubtitle, it) }
            provider("vixsrc") { resolveVixSrc(payload, safeSubtitle, it) }
            provider("rkmovies") { resolveRKMoviesByTitle(payload, safeSubtitle, it) }
            provider("sflix_api") { resolveSflixByTitle(payload, safeSubtitle, it) }
            provider("prmovies") { resolvePrmoviesByTitle(payload, safeSubtitle, it) }
            if (payload.mediaType == "movie") provider("youtube") { resolveYouTube(payload, safeSubtitle, it) }
            try {
                jobs.joinAll()
            } finally {
                queue.close()
            }
            consumer.join()
        }
        if (accepted == 0 && filtered > 0 && SflixHealth.last.ok &&
            payload.sflixDetailPath?.let(::slug) == slug(SflixHealth.last.page) && payload.sflixDetailPath != null) {
            SflixHealth.record(SflixStatus("Sources filtered", "Check your language, quality and file size filters in Link Filters.", SflixHealth.last.page))
        }
        FlixtendedSettingsStore.recordRecentSearch(FlixtendedRecentSearch(
            title = payload.title, mediaType = payload.mediaType, firstLinkMs = firstLinkMs,
            totalLinks = accepted, sources = sources.toList()
        ))
        return accepted > 0
    }

    private suspend fun emitLink(
        callback: (ExtractorLink) -> Unit,
        sourceName: String,
        streamName: String,
        url: String,
        isM3u8: Boolean,
        isDash: Boolean = false,
        headers: Map<String, String> = emptyMap(),
        quality: Int = Qualities.Unknown.value
    ): Boolean {
        val cleanUrl = url.trim().replace("\\/", "/")
        if (cleanUrl.isBlank()) return false
        val linkType = when {
            isDash || cleanUrl.contains(".mpd", ignoreCase = true) -> ExtractorLinkType.DASH
            isM3u8 || cleanUrl.contains(".m3u8", ignoreCase = true) -> ExtractorLinkType.M3U8
            else -> ExtractorLinkType.VIDEO
        }
        callback.invoke(
            newExtractorLink(
                source = sourceName,
                name = streamName,
                url = cleanUrl,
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
        return buildString {
            append(server.trim())
            if (langTag.isNotEmpty()) append(" [$langTag]")
            if (qTag.isNotEmpty()) append(" $qTag")
        }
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
            v.contains("multi") || v.contains("dual") -> "MULTI"
            v.length <= 4 -> v.uppercase()
            else -> v.take(3).uppercase()
        }
    }

    private fun normalizeQualityLabel(raw: String?): String {
        val clean = raw?.trim()?.lowercase().orEmpty()
        return when {
            clean.contains("2160") || clean.contains("4k") || clean.contains("uhd") -> "2160p"
            clean.contains("1080") || clean.contains("fhd") -> "1080p"
            clean.contains("720") || clean.contains("hd") -> "720p"
            clean.contains("480") || clean.contains("sd") -> "480p"
            else -> "720p"
        }
    }

    // =================================================================
    // SERVER GROUP A: RKMovies
    // =================================================================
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
        payload: StreamPayload,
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
        val searchRes = runCatchingCancellable {
            app.post(
                "$rkBase/subject/search",
                headers = rkHeaders,
                json = mapOf("keyword" to payload.title, "page" to 1, "perPage" to 24, "subjectType" to wantType)
            ).parsedSafe<RKListResponse>()
        }.getOrNull() ?: runCatchingCancellable {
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

        val detailRes = runCatchingCancellable {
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
        val se = if (payload.mediaType == "tv") (payload.season ?: 1) else 0
        val ep = if (payload.mediaType == "tv") (payload.episode ?: 1) else 0

        val usedSubs = mutableSetOf<String>()
        val usedUrls = mutableSetOf<String>()
        var emitted = false

        for (target in sortedTargets) {
            val sid = target.subjectId?.takeIf { it.isNotBlank() } ?: runCatchingCancellable {
                app.get("$rkBase/detail?detailPath=${urlEncode(target.detailPath)}", headers = rkHeaders)
                    .parsedSafe<RKDetailResponse>()?.data?.subject?.subjectId
            }.getOrNull() ?: continue

            val playHeaders = rkHeaders + mapOf("Referer" to "https://movie-box.co/movies/${target.detailPath}")
            val playUrl = "$rkBase/subject/play?subjectId=${urlEncode(sid)}&se=$se&ep=$ep&detailPath=${urlEncode(target.detailPath)}"
            val playRes = runCatchingCancellable {
                app.get(playUrl, headers = playHeaders).parsedSafe<RKPlayResponse>()
            }.getOrNull() ?: continue

            val playData = playRes.data ?: continue
            val streams = (playData.streams.orEmpty() + playData.hls.orEmpty())
                .filter { it.vipLocked != true && !it.url.isNullOrBlank() }
                .distinctBy { it.url }

            if (streams.isEmpty()) continue

            streams.firstOrNull()?.id?.takeIf { it.isNotBlank() }?.let { streamId ->
                val capUrl = "$rkBase/subject/caption?id=${urlEncode(streamId)}&subjectId=${urlEncode(sid)}&detailPath=${urlEncode(target.detailPath)}"
                runCatchingCancellable {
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
                        sourceName = "RK",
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

    // =================================================================
    // SERVER GROUP B: Sflix (Title: Flixtended)
    // =================================================================
    private fun decodeSflixJwtExpiry(token: String): Long {
        return try {
            val payload = token.split(".").getOrNull(1) ?: return 0L
            val std = payload.replace("-", "+").replace("_", "/")
            val padded = std + "=".repeat((4 - (std.length % 4)) % 4)
            val json = String(java.util.Base64.getUrlDecoder().decode(padded))
            JSONObject(json).getLong("exp")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            0L
        }
    }

    private fun isSflixTokenValid(token: String?): Boolean {
        if (token.isNullOrBlank()) return false
        return decodeSflixJwtExpiry(token) > (System.currentTimeMillis() / 1000) + 3600
    }

    private fun md5Bytes(input: ByteArray): String {
        return MessageDigest.getInstance("MD5").digest(input)
            .joinToString("") { String.format("%02x", it) }
    }

    private fun buildSflixCanonical(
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
            val bodyHash = if (body != null) md5Bytes(body.toByteArray()) else ""
            val bodyLength = body?.toByteArray()?.size?.toString() ?: ""
            method.uppercase(Locale.ROOT) + "\n" + (accept ?: "") + "\n" + (contentType ?: "") + "\n" +
                bodyLength + "\n" + timestamp + "\n" + bodyHash + "\n" + canonicalUrl
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            method.uppercase(Locale.ROOT) + "\n" + (accept ?: "") + "\n" + (contentType ?: "") + "\n\n" + timestamp + "\n\n"
        }
    }

    private fun generateSflixSignature(
        method: String,
        accept: String?,
        contentType: String?,
        url: String,
        body: String?,
        timestamp: Long = System.currentTimeMillis()
    ): String {
        val canonical = buildSflixCanonical(method, accept, contentType, url, body, timestamp)
        val secretBytes = java.util.Base64.getDecoder().decode(String(java.util.Base64.getDecoder().decode(sflixSecretB64)))
        val mac = Mac.getInstance("HmacMD5").apply { init(SecretKeySpec(secretBytes, "HmacMD5")) }
        val signature = java.util.Base64.getEncoder().encodeToString(mac.doFinal(canonical.toByteArray()))
        return "$timestamp|2|$signature"
    }

    private suspend fun fetchSflixAnonymousToken(forceRefresh: Boolean = false): String {
        if (!forceRefresh && isSflixTokenValid(sflixBearerToken)) return sflixBearerToken!!
        val modernUa = "com.community.mbox.in/50020130 (Linux; U; Android 14; en_IN; Pixel 8; Build/UD1A.230803.041; Cronet/145.0.7582.0)"
        val clientInfo = """{"package_name":"com.community.mbox.in","version_name":"4.0.03.0920.03","version_code":50020130,"os":"android","os_version":"14","device_id":"$deviceId","install_store":"official","gaid":"1b2212c1-dadf-43c3-a0c8-bd6ce48ae22d","brand":"Google","model":"Pixel 8","system_language":"en","net":"NETWORK_WIFI","region":"IN","timezone":"Asia/Calcutta","sp_code":""}"""
        return try {
            val ts = System.currentTimeMillis()
            val headers = mapOf(
                "user-agent" to modernUa,
                "accept" to "application/json",
                "content-type" to "application/json",
                "x-client-token" to "$ts,${md5Bytes(ts.toString().reversed().toByteArray())}",
                "x-tr-signature" to generateSflixSignature("GET", "application/json", "application/json", sflixTokenBootstrapUrl, null, ts),
                "x-client-info" to clientInfo,
                "x-client-status" to "0"
            )
            val resp = app.get(sflixTokenBootstrapUrl, headers = headers)
            val token = resp.headers["x-user"]?.let { runCatchingCancellable { JSONObject(it).optString("token") }.getOrNull() }
            if (!token.isNullOrBlank()) {
                sflixBearerToken = token
                token
            } else {
                sflixBearerToken ?: ""
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            sflixBearerToken ?: ""
        }
    }

    private suspend fun resolveSflixByTitle(
        payload: StreamPayload,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val isSeries = payload.mediaType == "tv"
        val season = if (isSeries) (payload.season ?: 1).coerceAtLeast(1) else 0
        val episode = if (isSeries) (payload.episode ?: 1).coerceAtLeast(1) else 0
        val existing = payload.sflixDetailPath?.let(::slug)
        var defaultPath = existing.orEmpty()
        var defaultId = payload.sflixSubjectId?.takeIf(::validId).orEmpty()
        var dubsArr = payload.sflixDubsJson?.let { runCatching { JSONArray(it) }.getOrNull() }
        var needsUnlock = payload.sflixNeedsUnlock
        if (defaultPath.isEmpty() || defaultId.isEmpty()) {
            val url = existing?.let { "$sflixMain/detail/$it" } ?: run {
                val matches = searchSflix(payload.title)
                val hit = matches.mapNotNull { item ->
                    if ((item.type == TvType.TvSeries) != isSeries) return@mapNotNull null
                    val year = (item as? MovieSearchResponse)?.year ?: (item as? TvSeriesSearchResponse)?.year
                    if (payload.releaseYear != null && year != null && payload.releaseYear != year) return@mapNotNull null
                    val score = matchTitleScore(payload.title, item.name.substringBefore(" ["))
                    if (score < 65.0) return@mapNotNull null
                    item.url to (score + (if (year != null && year == payload.releaseYear) 15 else 0) +
                        (if (item.name.equals(payload.title, true)) 5 else 0))
                }.maxByOrNull { it.second } ?: return false
                hit.first
            }
            val details = parseSflixDetail(url)
            defaultId = details.subjectId
            defaultPath = details.path
            dubsArr = details.dubs
            needsUnlock = details.unlock
        }
        val detail = "$sflixMain/detail/$defaultPath"

        data class ServerEntry(val label: String, val id: String, val path: String)

        val servers = mutableListOf<ServerEntry>()
        if (defaultId.isNotEmpty()) {
            val originalLabel = payload.title.substringAfterLast('[', "").removeSuffix("]").trim()
                .takeIf { it.lowercase() in setOf("hindi", "english", "tamil", "telugu", "malayalam", "kannada", "korean", "japanese", "chinese", "spanish", "french", "turkish") }
                ?: "Original"
            servers.add(ServerEntry(originalLabel, defaultId, defaultPath))
        }
        if (dubsArr != null && dubsArr.length() > 0) {
            for (i in 0 until dubsArr.length()) {
                val d = dubsArr.optJSONObject(i) ?: continue
                val dId = d.optString("id").takeIf(::validId) ?: continue
                val dPath = slug(d.optString("path")) ?: defaultPath
                val dName = d.optString("name").ifEmpty { "Dub ${i + 1}" }
                if (dId.isNotEmpty() && servers.none { it.id == dId }) {
                    servers.add(ServerEntry(dName, dId, dPath))
                } else if (dId == defaultId && servers.isNotEmpty()) {
                    servers[0] = ServerEntry(dName, dId, dPath)
                }
            }
        }

        if (servers.isEmpty()) SflixHealth.fail(SflixStatus("Missing title ID", "Reload the title from search or open it on Sflix.", detail))
        val emittedUrls = linkedSetOf<String>()
        val captions = linkedSetOf<Triple<String, String, String>>()
        var issue: SflixStatus? = null
        var hadJson = false
        val unavailable = mutableSetOf<String>()
        val finished = withTimeoutOrNull(22_000L) {
            serversLoop@ for (server in servers) {
                val before = emittedUrls.size
                for (domain in sflixApiDomains) {
                    if (domain in unavailable) continue
                    val playUrl = "$domain/wefeed-h5api-bff/subject/play?subjectId=${server.id}" +
                        "&se=$season&ep=$episode&detailPath=${URLEncoder.encode(server.path, "UTF-8")}" +
                        "&streamSignType=1&supportCodecs%5Bhevc%5D=1&supportCodecs%5Bh264%5D=1"
                    val webHeaders = mapOf("Accept" to "application/json", "Referer" to detail,
                        "Origin" to sflixMain, "x-request-lang" to "en")
                    val reply = try { transport(playUrl, webHeaders) }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) {
                        issue = SflixStatus("Network error", "The playback service did not respond. Try again later.", detail)
                        unavailable.add(domain)
                        continue
                    }
                    val problem = reply.problem(detail)
                    if (problem != null) {
                        issue = problem
                        if (problem.challenge || reply.code in listOf(401, 403, 429, 451)) break@serversLoop
                        if (reply.code >= 500) unavailable.add(domain)
                        continue
                    }
                    val root = runCatching { mapper.readTree(reply.body) }.getOrNull()
                    if (root == null || !root.isObject) {
                        issue = SflixStatus("Unexpected response", "Playback returned a web page instead of source data. Open the title on Sflix.", detail)
                        unavailable.add(domain)
                        continue
                    }
                    hadJson = true
                    if (root.path("code").asInt() == 429) {
                        issue = SflixStatus("Rate limited", "Wait before reloading the sources.", detail)
                        break@serversLoop
                    }
                    if (root.path("code").asInt() in listOf(401, 403, 451)) {
                        issue = SflixStatus("Access restricted", "The playback service requires access on the website.", detail)
                        break@serversLoop
                    }
                    val dataNode = root.get("data")?.takeIf { it.isObject || it.isArray } ?: continue
                    if (dataNode.path("vipLocked").asBoolean(false) || dataNode.path("limited").asBoolean(false)) {
                        issue = SflixStatus("Access restricted", "Check this title's availability on the website.", detail)
                        break@serversLoop
                    }
                    suspend fun emitStream(item: JsonNode, kind: String) {
                        if (item.path("vipLocked").asBoolean(false)) return
                        val streamUrl = (if (item.isTextual) item.asText() else item.path("url").asText("")).trim()
                        if (!isWebUrl(streamUrl) || streamUrl in emittedUrls) return
                        val resolutions = item.path("resolutions").let { if (it.isArray) it.joinToString(",") { n -> n.asText() } else it.asText("") }
                        val streamId = item.path("id").asText("").takeIf(::validId)
                        val isDash = kind == "DASH" || streamUrl.contains(".mpd", true)
                        val isHls = kind == "HLS" || streamUrl.contains(".m3u8", true)
                        val linkType = when {
                            isDash -> ExtractorLinkType.DASH
                            isHls -> ExtractorLinkType.M3U8
                            else -> ExtractorLinkType.VIDEO
                        }

                        val maxRes = Regex("""(?<!\d)(\d{3,4})p?(?!\d)""").findAll(resolutions)
                            .mapNotNull { it.groupValues[1].toIntOrNull() }.filter { it in 144..8640 }
                            .maxOrNull() ?: Qualities.Unknown.value
                        val qualityLabel = if (maxRes == Qualities.Unknown.value) "Auto" else "${maxRes}p"
                        val streamHeaders = mutableMapOf("Origin" to sflixPlayerDomain, "Referer" to "$sflixPlayerDomain/", "Accept" to "*/*")
                        val signCookie = item.path("signCookie").asText("")
                        if (signCookie.isNotEmpty() && signCookie.all { it.code in 32..126 }) {
                            val key = item.path("signHeaderKey").asText("").ifEmpty { "X-MB-Token" }
                            if (key.equals("X-MB-Token", true) || key.equals("Cookie", true)) streamHeaders[key] = signCookie
                        }
                        callback.invoke(
                            newExtractorLink(
                                source = name,
                                name = shortServerTitle(name, server.label, qualityLabel) + " · $kind",
                                url = streamUrl,
                                type = linkType
                            ) {
                                this.referer = "$sflixPlayerDomain/"
                                this.headers = streamHeaders
                                this.quality = maxRes
                            }
                        )

                        emittedUrls.add(streamUrl)
                        if (streamId != null) captions.add(Triple(streamId, server.label, server.id))
                    }
                    if (dataNode.isArray) {
                        for (item in dataNode) emitStream(item, "Video")
                    } else {
                        for ((key, kind) in listOf("hls" to "HLS", "streams" to "MP4", "dash" to "DASH", "sources" to "Video")) {
                            val items = dataNode.get(key) ?: continue
                            if (items.isArray) for (item in items) emitStream(item, kind)
                            else emitStream(items, kind)
                        }
                    }
                    if (emittedUrls.size > before) break
                }
                if (unavailable.size == sflixApiDomains.size) break
            }
            true
        } ?: false
        if (emittedUrls.isNotEmpty()) {
            SflixHealth.record(SflixStatus("Sources returned", "${emittedUrls.size} links received. The player checks availability.", detail, true))
            withTimeoutOrNull(3_000L) {
                for ((id, label, subject) in captions.take(4)) loadSflixCaptions(id, label, subject, subtitleCallback)
            }
            return true
        }
        val status = when {
            issue?.challenge == true || issue?.title in listOf("Rate limited", "Access restricted") -> issue!!
            !finished -> SflixStatus("Playback timed out", "The source check timed out. Retry later or open this title on Sflix.", detail)
            needsUnlock -> SflixStatus("Website unlock", "Sflix requests a website unlock. Open this title on Sflix to continue.", detail)
            hadJson -> SflixStatus("No sources", "The site returned no playable links for this selection.", detail)
            else -> issue ?: SflixStatus("Playback unavailable", "Try again later or open this title on Sflix.", detail)
        }
        SflixHealth.fail(status)
    }

    private suspend fun loadSflixCaptions(
        streamId: String,
        languageLabel: String,
        subjectId: String,
        subtitleCallback: (SubtitleFile) -> Unit
    ) {
        val modernUa = "com.community.mbox.in/50020130 (Linux; U; Android 14; en_IN; Pixel 8; Build/UD1A.230803.041; Cronet/145.0.7582.0)"
        val clientInfo = """{"package_name":"com.community.mbox.in","version_name":"4.0.03.0920.03","version_code":50020130,"os":"android","os_version":"14","device_id":"$deviceId","install_store":"official","gaid":"1b2212c1-dadf-43c3-a0c8-bd6ce48ae22d","brand":"Google","model":"Pixel 8","system_language":"en","net":"NETWORK_WIFI","region":"IN","timezone":"Asia/Calcutta","sp_code":""}"""

        try {
            val subLink = "https://api6.aoneroom.com/wefeed-mobile-bff/subject-api/get-stream-captions?subjectId=$subjectId&streamId=$streamId"
            val ts = System.currentTimeMillis()
            val sig = generateSflixSignature("GET", "application/json", "application/json", subLink, null, ts)
            val clientToken = "$ts,${md5Bytes(ts.toString().reversed().toByteArray())}"

            val headers = mutableMapOf(
                "user-agent" to modernUa,
                "accept" to "application/json",
                "content-type" to "application/json",
                "x-client-token" to clientToken,
                "x-tr-signature" to sig,
                "x-client-info" to clientInfo,
                "x-client-status" to "0"
            )
            val bearer = fetchSflixAnonymousToken()
            if (bearer.isNotBlank()) {
                headers["Authorization"] = "Bearer $bearer"
            }
            val subResponse = app.get(subLink, headers = headers)
            val subRoot = mapper.readTree(subResponse.text).get("data")?.get("extCaptions")
            if (subRoot != null && subRoot.isArray) {
                for (caption in subRoot) {
                    val u = caption.get("url")?.asText()?.takeUnless { it.isBlank() } ?: continue
                    val rawLang = caption.get("lanName")?.asText()?.takeUnless { it.isBlank() }
                        ?: caption.get("language")?.asText()?.takeUnless { it.isBlank() }
                        ?: "English"
                    subtitleCallback.invoke(newSubtitleFile("$rawLang ($languageLabel)", u))
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
        }
    }

    // =================================================================
    // SERVER GROUP C: Prmovies
    // =================================================================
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
                val hostKey = try { Uri.parse(targetUrl).host ?: targetUrl } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) { targetUrl }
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
        } catch (cancelled: CancellationException) {
            throw cancelled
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
        payload: StreamPayload,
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
            val targetSeason = payload.season ?: 1
            val targetEp = payload.episode ?: 1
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
                    runCatchingCancellable {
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
            val host = try { Uri.parse(clean).host ?: "speedostream1.com" } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) { "speedostream1.com" }
            val r = prGetPage(clean, referer = "https://$host/") ?: return false
            val text = r.text
            if (text.contains("Embeds disabled", true)) return false

            val m3u8 = Regex("""file\s*:\s*["']([^"']+\.m3u8[^"']*)["']""").find(text)?.groupValues?.get(1)
                ?: Regex("""sources\s*:\s*\[\s*\{?\s*file\s*:\s*["']([^"']+)["']""").find(text)?.groupValues?.get(1)
            if (m3u8.isNullOrBlank()) return false

            emitLink(
                callback = callback,
                sourceName = "PR",
                streamName = shortServerTitle("PR", "HI", "720p"),
                url = m3u8,
                isM3u8 = true,
                headers = mapOf("User-Agent" to prUa, "Referer" to "https://$host/"),
                quality = Qualities.P720.value
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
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
                sourceName = "PR",
                streamName = shortServerTitle("PR", "HI", "720p"),
                url = m3u8,
                isM3u8 = true,
                headers = mapOf("User-Agent" to prUa, "Referer" to playerUrl),
                quality = Qualities.P720.value
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }

    // =================================================================
    // Live TV / Indian (Ganga) + International (DLHD + Local Proxy)
    // =================================================================
    private val dlhdBrowserUa =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/136.0.0.0 Safari/537.36"

    private data class LiveChannelEntry(
        val name: String,
        val directUrl: String?,
        val dlhdId: String?,
        val poster: String?,
        val playerUrl: String? = null
    )

    private data class DlhdPlayerTarget(
        val label: String,
        val url: String,
        val referer: String? = null
    )

    private fun buildChannelPoster(channelName: String): String {
        val encoded = urlEncode(channelName.take(28))
        return "https://ui-avatars.com/api/?name=$encoded&size=512&background=14141f&color=ffffff&bold=true&length=2&format=png"
    }

    private suspend fun fetchIptvRawChannels(
        searchQuery: String? = null,
        mode: String = "all"
    ): List<LiveChannelEntry> {
        val list = mutableListOf<LiveChannelEntry>()

        if (mode == "all" || mode == "indian") {
            for (channel in parsedPlaylistChannels) {
                val chName = channel.first
                val chUrl = channel.second
                val chLogo = channel.third ?: buildChannelPoster(chName)
                if (searchQuery.isNullOrBlank() || chName.contains(searchQuery, ignoreCase = true)) {
                    list.add(LiveChannelEntry(chName, chUrl, null, chLogo, null))
                }
            }
        }

        if ((mode == "all" || mode == "international") && scraperBaseUrl.isNotBlank()) {
            val cleanBase = scraperBaseUrl.trim().replace(Regex("/+$"), "")
            val root = if (cleanBase.endsWith("/api/v2")) cleanBase else "$cleanBase/api/v2"
            val endpoint = if (!searchQuery.isNullOrBlank()) {
                "$root/dlhd/channels?search=${urlEncode(searchQuery)}"
            } else {
                "$root/dlhd/channels"
            }
            runCatchingCancellable {
                val rootObj = JSONObject(app.get(endpoint, timeout = 25).text)
                val arr: JSONArray = rootObj.optJSONArray("channels") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val ch = arr.optJSONObject(i) ?: continue
                    val chId = ch.optString("id", "").trim()
                    val chName = ch.optString("name", "").trim()
                    if (chName.isBlank()) continue
                    val direct = ch.optString("url", "").ifBlank { ch.optString("streamUrl", "") }.trim().takeIf { it.isNotBlank() }
                    val logo = ch.optString("logo", "").ifBlank { ch.optString("poster", "") }.trim().ifBlank { buildChannelPoster(chName) }
                    val pUrl = ch.optString("watchUrl", "").ifBlank { ch.optString("playerUrl", "") }.trim().takeIf { it.isNotBlank() }
                    if (chId.isNotBlank() || direct != null) {
                        list.add(LiveChannelEntry(chName, direct, chId.takeIf { it.isNotBlank() }, logo, pUrl))
                    }
                }
            }
        }
        return list
    }

    private suspend fun fetchIptvChannels(
        searchQuery: String? = null,
        mode: String = "all"
    ): List<SearchResponse> {
        return fetchIptvRawChannels(searchQuery, mode).map { ch ->
            val encoded = StreamPayload(
                mediaType = "live",
                tmdbId = 0,
                title = ch.name,
                directUrl = ch.directUrl,
                dlhdId = ch.dlhdId,
                poster = ch.poster,
                playerUrl = ch.playerUrl
            ).encode()
            newLiveSearchResponse(ch.name, encoded, TvType.Live) {
                posterUrl = ch.poster
            }
        }
    }

    private suspend fun resolveDlhdChannelStream(
        channelId: String,
        channelName: String,
        callback: (ExtractorLink) -> Unit,
        watchUrlHint: String? = null
    ): Boolean {
        val watchUrl = watchUrlHint?.takeIf { it.isNotBlank() }
            ?: "https://dlhd.st/watch.php?id=${urlEncode(channelId)}"
        val emittedUrls = mutableSetOf<String>()
        var foundAny = false

        val watchPlayers = fetchDlhdWatchPlayers(watchUrl)
        if (watchPlayers.isNotEmpty()) {
            for (player in watchPlayers) {
                if (walkDlhdEmbedChain(player, watchUrl, channelName, emittedUrls, callback)) {
                    foundAny = true
                    break
                }
            }
        }
        if (foundAny) return true

        if (scraperBaseUrl.isNotBlank()) {
            val cleanBase = scraperBaseUrl.trim().replace(Regex("/+$"), "")
            val root = if (cleanBase.endsWith("/api/v2")) cleanBase else "$cleanBase/api/v2"

            val scraperEmbeds = runCatchingCancellable {
                val resObj = JSONObject(app.get("$root/dlhd/channels/${urlEncode(channelId)}/embeds", timeout = 15).text)
                val arr = resObj.optJSONArray("embeds") ?: JSONArray()
                val list = mutableListOf<DlhdPlayerTarget>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val eUrl = obj.optString("embedUrl", "").trim()
                    if (eUrl.isNotBlank()) {
                        list.add(
                            DlhdPlayerTarget(
                                label = "Stream ${list.size + 1}",
                                url = eUrl,
                                referer = obj.optString("referer", "").trim().takeIf { it.isNotBlank() }
                            )
                        )
                    }
                }
                list
            }.getOrDefault(emptyList())

            for (player in scraperEmbeds) {
                if (walkDlhdEmbedChain(player, watchUrl, channelName, emittedUrls, callback)) {
                    foundAny = true
                    break
                }
            }
            if (foundAny) return true

            runCatchingCancellable {
                val resObj = JSONObject(app.get("$root/dlhd/channels/${urlEncode(channelId)}/stream", timeout = 25).text)
                val streamObj = resObj.optJSONObject("stream") ?: resObj.optJSONObject("data") ?: resObj
                val embedUrl = streamObj.optString("embedUrl", "").trim()
                val directUrl = streamObj.optString("url", "")
                    .ifBlank { streamObj.optString("proxyUrl", "") }
                    .trim()

                val apiHeaders = mutableMapOf<String, String>()
                streamObj.optJSONObject("headers")?.let { hObj ->
                    val keys = hObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = hObj.optString(k, "").trim()
                        if (v.isNotBlank()) apiHeaders[k] = v
                    }
                }

                if (embedUrl.isNotBlank()) {
                    if (walkDlhdEmbedChain(
                            DlhdPlayerTarget("Stream 1", embedUrl),
                            watchUrl,
                            channelName,
                            emittedUrls,
                            callback,
                            apiHeaders
                        )
                    ) {
                        foundAny = true
                    }
                }

                if (!foundAny && directUrl.isNotBlank() && emittedUrls.add(directUrl)) {
                    if (emitLink(
                            callback = callback,
                            sourceName = "Live",
                            streamName = "Live · $channelName",
                            url = directUrl,
                            isM3u8 = true,
                            headers = apiHeaders
                        )
                    ) {
                        foundAny = true
                    }
                }
            }
        }

        return foundAny
    }

    private suspend fun fetchDlhdWatchPlayers(watchUrl: String): List<DlhdPlayerTarget> {
        return try {
            val res = app.get(
                watchUrl,
                headers = mapOf(
                    "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                    "Accept-Language" to "en-US,en;q=0.9",
                    "Referer" to "https://dlhd.st/",
                    "User-Agent" to dlhdBrowserUa
                ),
                timeout = 15
            )
            if (res.code !in 200..299) return emptyList()
            val html = res.text
            val finalUrl = res.url.ifBlank { watchUrl }
            val doc = Jsoup.parse(html, finalUrl)

            val players = mutableListOf<DlhdPlayerTarget>()
            for (btn in doc.select("button.player-btn[data-url]")) {
                val rawUrl = btn.attr("data-url").trim()
                val absUrl = resolveAbsoluteHttpUrl(rawUrl, finalUrl) ?: continue
                val rawTitle = btn.attr("title").trim()
                val label = if (rawTitle.isBlank()) {
                    "Stream ${players.size + 1}"
                } else {
                    rawTitle.replaceFirst(Regex("(?i)^player"), "Stream")
                }
                players.add(DlhdPlayerTarget(label, absUrl, finalUrl))
            }
            if (players.isNotEmpty()) return players

            val firstFrame = extractDlhdIframeUrls(html, finalUrl).firstOrNull()
            if (firstFrame != null) listOf(DlhdPlayerTarget("Stream 1", firstFrame, finalUrl)) else emptyList()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
    }

    private suspend fun walkDlhdEmbedChain(
        player: DlhdPlayerTarget,
        defaultReferer: String,
        channelName: String,
        emittedUrls: MutableSet<String>,
        callback: (ExtractorLink) -> Unit,
        fallbackHeaders: Map<String, String> = emptyMap()
    ): Boolean {
        data class QueueItem(val url: String, val referer: String, val depth: Int)
        val queue = ArrayDeque<QueueItem>()
        queue.add(QueueItem(player.url, player.referer ?: defaultReferer, 0))
        val visited = mutableSetOf<String>()
        var emitted = false

        while (queue.isNotEmpty() && visited.size < 16) {
            val page = queue.removeFirst()
            if (!visited.add(page.url)) continue

            val res = try {
                app.get(
                    page.url,
                    headers = mapOf(
                        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                        "Accept-Language" to "en-US,en;q=0.9",
                        "Referer" to page.referer,
                        "User-Agent" to dlhdBrowserUa
                    ),
                    timeout = 15
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                continue
            }
            if (res.code !in 200..299) continue

            val finalUrl = res.url.ifBlank { page.url }
            val html = res.text
            val embedHeaders = buildDlhdEmbedHeaders(finalUrl, fallbackHeaders)

            val localProxyUrl = DlhdLocalProxy.startFromEmbed(html, finalUrl, embedHeaders)
            if (!localProxyUrl.isNullOrBlank()) {
                if (emitLink(
                        callback = callback,
                        sourceName = "Live",
                        streamName = "Live · $channelName (${player.label})",
                        url = localProxyUrl,
                        isM3u8 = true,
                        headers = emptyMap()
                    )
                ) {
                    return true
                }
            }

            val m3u8Candidates = extractDlhdM3u8Urls(html, finalUrl)
            for (candidate in m3u8Candidates) {
                if (!emittedUrls.add(candidate)) continue
                if (emitLink(
                        callback = callback,
                        sourceName = "Live",
                        streamName = "Live · $channelName (${player.label})",
                        url = candidate,
                        isM3u8 = true,
                        headers = embedHeaders
                    )
                ) {
                    emitted = true
                }
            }
            if (emitted) return true

            if (page.depth < 3) {
                val frames = extractDlhdIframeUrls(html, finalUrl).sortedBy {
                    if (it.contains("/premiumtv/", ignoreCase = true)) 0 else 1
                }
                for (frameUrl in frames) {
                    queue.add(QueueItem(frameUrl, finalUrl, page.depth + 1))
                }
            }
        }
        return emitted
    }

    private fun buildDlhdEmbedHeaders(
        embedUrl: String,
        fallback: Map<String, String>
    ): Map<String, String> {
        val origin = try {
            val u = URI(embedUrl)
            "${u.scheme}://${u.authority}"
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            "https://dlhd.st"
        }
        return fallback + mapOf(
            "Accept" to "*/*",
            "Origin" to origin,
            "Referer" to embedUrl,
            "User-Agent" to (fallback["User-Agent"] ?: dlhdBrowserUa)
        )
    }

    private fun decodeDlhdEconfig(encoded: String): List<String> {
        return try {
            val raw = String(Base64.decode(encoded.trim(), Base64.DEFAULT), Charsets.ISO_8859_1)
            val partLen = raw.length / 4
            if (partLen < 4 || raw.length % 4 != 0) return emptyList()
            val order = intArrayOf(2, 0, 3, 1)
            val parts = Array(4) { "" }
            for (i in 0 until 4) {
                val part = raw.substring(i * partLen, (i + 1) * partLen)
                val stripped = part.substring(0, 3) + part.substring(4)
                parts[order[i]] = String(Base64.decode(stripped, Base64.DEFAULT), Charsets.ISO_8859_1)
            }
            val jsonStr = String(Base64.decode(parts.joinToString(""), Base64.DEFAULT), Charsets.UTF_8)
            val obj = JSONObject(jsonStr)
            listOf(obj.optString("stream_url", ""), obj.optString("stream_url_nop2p", ""))
                .map { it.trim() }
                .filter { it.isNotBlank() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun extractDlhdM3u8Urls(html: String, pageUrl: String): List<String> {
        val candidates = mutableListOf<String>()

        val econfigRegex = Regex("""window(?:\._econfig|\[['"]_econfig['"]\])\s*=\s*['"]([^'"]+)['"]""", RegexOption.IGNORE_CASE)
        for (m in econfigRegex.findAll(html)) {
            candidates.addAll(decodeDlhdEconfig(m.groupValues[1]))
        }

        val atobRegex = Regex("""atob\(\s*['"]([^'"]+)['"]\s*\)""", RegexOption.IGNORE_CASE)
        for (m in atobRegex.findAll(html)) {
            runCatchingCancellable {
                val decoded = String(Base64.decode(m.groupValues[1], Base64.DEFAULT), Charsets.UTF_8).trim()
                if (decoded.isNotBlank()) candidates.add(decoded)
            }
        }

        val unescaped = html
            .replace("\\/", "/")
            .replace("&amp;", "&")
            .replace("\\u0026", "&")
        val rawUrlRegex = Regex("""(?:https?:)?//[^\s'"<>]+\.m3u8(?:\?[^\s'"<>]*)?""", RegexOption.IGNORE_CASE)
        for (m in rawUrlRegex.findAll(unescaped)) {
            candidates.add(m.value)
        }

        val m3u8Check = Regex("""\.m3u8(?:$|[?#])""", RegexOption.IGNORE_CASE)
        return candidates
            .mapNotNull { resolveAbsoluteHttpUrl(it, pageUrl) }
            .filter { m3u8Check.containsMatchIn(it) }
            .distinct()
    }

    private fun extractDlhdIframeUrls(html: String, pageUrl: String): List<String> {
        val doc = Jsoup.parse(html, pageUrl)
        return doc.select("iframe[src]")
            .mapNotNull { resolveAbsoluteHttpUrl(it.attr("src"), pageUrl) }
            .distinct()
    }

    private fun resolveAbsoluteHttpUrl(raw: String, baseUrl: String): String? {
        return try {
            val clean = raw.trim()
                .replace("&amp;", "&")
                .replace("&#x2F;", "/")
            if (clean.isBlank()) return null
            val resolved = URI(baseUrl).resolve(clean)
            if ((resolved.scheme == "http" || resolved.scheme == "https") && !resolved.host.isNullOrBlank()) {
                resolved.toString()
            } else {
                null
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    // =================================================================
    // Scraper API + Subtitles (Short Titles: Server [LANG] Quality)
    // =================================================================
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
        payload: StreamPayload,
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
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }

        if (providers.isEmpty()) return false
        val emittedAny = AtomicBoolean(false)

        coroutineScope {
            for ((provId, provLabel) in providers) {
                launch {
                    withTimeoutOrNull(14_000L) {
                        val isTvEpisode = payload.mediaType == "tv" && payload.season != null && payload.episode != null
                        val baseParams = if (isTvEpisode) {
                            "tmdbId=${payload.tmdbId}&season=${payload.season}&episode=${payload.episode}&provider=${urlEncode(provId)}"
                        } else {
                            "tmdbId=${payload.tmdbId}&provider=${urlEncode(provId)}"
                        }
                        val path = if (isTvEpisode) "stream-tv" else "stream-movie"

                        var body = runCatchingCancellable {
                            JSONObject(app.get("$root/$path?$baseParams").text)
                        }.getOrNull() ?: return@withTimeoutOrNull

                        var linksArr = extractScraperLinksArray(body)
                        if (!body.optBoolean("success", false) || linksArr == null || linksArr.length() == 0) {
                            body = runCatchingCancellable {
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
                                    sourceName = provLabel,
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
        payload: StreamPayload,
        subtitleCallback: (SubtitleFile) -> Unit
    ) {
        if (scraperBaseUrl.isBlank() || payload.tmdbId <= 0) return
        val cleanBase = scraperBaseUrl.trim().replace(Regex("/+$"), "")
        val root = if (cleanBase.endsWith("/api/v2")) cleanBase else "$cleanBase/api/v2"
        val subUrl = if (payload.mediaType == "tv" && payload.season != null && payload.episode != null) {
            "$root/subtitles/search?tmdbId=${payload.tmdbId}&season=${payload.season}&episode=${payload.episode}"
        } else {
            "$root/subtitles/search?tmdbId=${payload.tmdbId}"
        }

        runCatchingCancellable {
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

    // =================================================================
    // Direct 1: Hampi (Castle)
    // =================================================================
    private suspend fun resolveCastle(
        payload: StreamPayload,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val base = "https://api.fstcy.com"
        val pkg = "com.external.castle"
        val channel = "IndiaA"
        val apkSignKey = "ED0955EB04E67A1D9F3305B95454FED485261475"
        val pepper = "T!BgJB"
        val ua = "okhttp/4.9.3"
        val headers = mapOf(
            "User-Agent" to ua,
            "Accept" to "application/json",
            "Accept-Language" to "en-US,en;q=0.9",
            "Referer" to "$base/"
        )

        val secKey = try {
            val secUrl = "$base/v0.1/system/getSecurityKey/1?channel=$channel&clientType=1&lang=en-US"
            val secObj = JSONObject(app.get(secUrl, headers = headers).text)
            secObj.optString("data", "").takeIf { it.isNotBlank() } ?: return false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return false
        }

        fun decryptCastle(blobB64: String, keyB64: String): JSONObject? {
            return try {
                val keyBytes = Base64.decode(keyB64, Base64.DEFAULT)
                val material = keyBytes + pepper.toByteArray(Charsets.UTF_8)
                val aesBytes = material.copyOfRange(0, 16)
                val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(aesBytes, "AES"), IvParameterSpec(aesBytes))
                val plain = String(cipher.doFinal(Base64.decode(blobB64.trim(), Base64.DEFAULT)), Charsets.UTF_8)
                val outer = JSONObject(plain)
                outer.optJSONObject("data") ?: outer
            } catch (cancelled: CancellationException) {
                throw cancelled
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
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
            }
            return decryptCastle(blob, keyB64)
        }

        suspend fun castleGet(url: String): JSONObject? {
            return try {
                unwrapCastle(app.get(url, headers = headers).text, secKey)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }

        suspend fun castlePost(url: String, body: JSONObject): JSONObject? {
            return try {
                val postHeaders = headers + mapOf("Content-Type" to "application/json; charset=utf-8")
                unwrapCastle(app.post(url, headers = postHeaders, json = body.toString()).text, secKey)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }

        val searchUrl = "$base/film-api/v1.1.0/movie/searchByKeyword" +
            "?channel=$channel&clientType=1&keyword=${urlEncode(payload.title).replace("+", "%20")}" +
            "&lang=en-US&mode=1&packageName=$pkg&page=1&size=30"
        val searchData = castleGet(searchUrl) ?: return false
        val rows = searchData.optJSONArray("rows") ?: return false

        var bestRow: JSONObject? = null
        var bestScore = 0.0
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val candTitle = row.optString("title", "")
            if (candTitle.isBlank()) continue
            val score = matchTitleScore(payload.title, candTitle)
            if (score > bestScore) {
                bestScore = score
                bestRow = row
                if (score >= 100.0) break
            }
        }
        val match = bestRow ?: return false
        var seriesId = match.optString("id", "").ifBlank { match.optString("redirectId", "") }
        if (seriesId.isBlank()) return false

        var detail = castleGet("$base/film-api/v1.9.9/movie?channel=$channel&clientType=1&lang=en-US&movieId=$seriesId&packageName=$pkg")
            ?: return false

        if (payload.mediaType == "tv" && payload.season != null) {
            val seasons = detail.optJSONArray("seasons")
            if (seasons != null && seasons.length() > 1) {
                for (i in 0 until seasons.length()) {
                    val sObj = seasons.optJSONObject(i) ?: continue
                    if (sObj.optString("number", "") == payload.season.toString()) {
                        val seasonMovieId = sObj.optString("movieId", "")
                        if (seasonMovieId.isNotBlank()) {
                            seriesId = seasonMovieId
                            detail = castleGet("$base/film-api/v1.9.9/movie?channel=$channel&clientType=1&lang=en-US&movieId=$seriesId&packageName=$pkg")
                                ?: return false
                        }
                        break
                    }
                }
            }
        }

        val episodes = detail.optJSONArray("episodes") ?: return false
        if (episodes.length() == 0) return false

        val targetEp: JSONObject? = if (payload.mediaType == "tv" && payload.episode != null) {
            var found: JSONObject? = null
            for (i in 0 until episodes.length()) {
                val ep = episodes.optJSONObject(i) ?: continue
                if (ep.optString("number", "") == payload.episode.toString()) {
                    found = ep
                    break
                }
            }
            found
        } else {
            episodes.optJSONObject(0)
        }

        val epObj = targetEp ?: return false
        val episodeId = epObj.optString("id", "")
        if (episodeId.isBlank()) return false

        val rawTracks = epObj.optJSONArray("tracks")
        val trackPlans = mutableListOf<Pair<String?, String>>()
        if (rawTracks != null && rawTracks.length() > 0) {
            for (i in 0 until rawTracks.length()) {
                val t = rawTracks.optJSONObject(i) ?: continue
                val langId = t.optString("languageId", "").takeIf { it.isNotBlank() }
                val langName = t.optString("languageName", "").trim().ifBlank { t.optString("abbreviate", "").trim() }
                trackPlans.add(langId to langName)
            }
        }
        if (trackPlans.isEmpty()) trackPlans.add(null to "HI")

        val videoEndpoint = "$base/film-api/v2.0.1/movie/getVideo2?clientType=1&packageName=$pkg&channel=$channel&lang=en-US"
        val resolutions = listOf(3 to "1080p", 2 to "720p", 1 to "480p")
        val seenKeys = mutableSetOf<String>()
        var subsCollected = false
        var emitted = false

        for ((langId, langName) in trackPlans) {
            for ((resCode, resLabel) in resolutions) {
                val reqBody = JSONObject().apply {
                    put("mode", "1")
                    put("appMarket", "GuanWang")
                    put("clientType", "1")
                    put("woolUser", "false")
                    put("apkSignKey", apkSignKey)
                    put("androidVersion", "13")
                    put("movieId", seriesId)
                    put("episodeId", episodeId)
                    put("isNewUser", "true")
                    put("resolution", resCode.toString())
                    put("packageName", pkg)
                    if (langId != null) put("languageId", langId)
                }

                val data = castlePost(videoEndpoint, reqBody) ?: continue
                val videoUrl = data.optString("videoUrl", "").ifBlank { data.optString("url", "") }
                if (videoUrl.isBlank()) continue

                if (!subsCollected) {
                    val subs = data.optJSONArray("subtitles")
                    if (subs != null) {
                        for (i in 0 until subs.length()) {
                            val s = subs.optJSONObject(i) ?: continue
                            val subUrl = s.optString("url", "")
                            if (subUrl.isBlank()) continue
                            val subLang = s.optString("abbreviate", "").ifBlank { s.optString("title", "").ifBlank { "Unknown" } }
                            subtitleCallback.invoke(newSubtitleFile(subLang, subUrl))
                        }
                    }
                    subsCollected = true
                }

                val title = shortServerTitle("Hampi", langName, resLabel)
                if (!seenKeys.add("$title|$videoUrl")) continue

                if (emitLink(
                        callback = callback,
                        sourceName = "Hampi",
                        streamName = title,
                        url = videoUrl,
                        isM3u8 = videoUrl.contains("m3u8", ignoreCase = true),
                        headers = mapOf("Referer" to "$base/", "User-Agent" to ua),
                        quality = parseQuality(resLabel)
                    )
                ) {
                    emitted = true
                }
            }
        }

        return emitted
    }

    // =================================================================
    // Direct 2: Nalanda (NetMirror)
    // =================================================================
    private suspend fun resolveNetMirror(
        payload: StreamPayload,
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
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
            }
        }
        val base = workingBase ?: return false

        val endpoint = if (payload.mediaType == "tv" && payload.season != null && payload.episode != null) {
            "$base/api/embed-tmdb/${payload.tmdbId}?type=tv&s=${payload.season}&e=${payload.episode}"
        } else {
            "$base/api/embed-tmdb/${payload.tmdbId}"
        }

        val jsonStr = try {
            app.get(endpoint, headers = headers).text
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return false
        }
        val obj = try {
            JSONObject(jsonStr)
        } catch (cancelled: CancellationException) {
            throw cancelled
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
                        sourceName = "Nalanda",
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
                    sourceName = "Nalanda",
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
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            url
        }
    }

    // =================================================================
    // Direct 3: Dholavira (MX Player)
    // =================================================================
    private suspend fun resolveMxPlayer(
        payload: StreamPayload,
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
        } catch (cancelled: CancellationException) {
            throw cancelled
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

        if (payload.mediaType == "tv" && payload.season != null && payload.episode != null) {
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
        } catch (cancelled: CancellationException) {
            throw cancelled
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
                    sourceName = "MX",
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
        } catch (cancelled: CancellationException) {
            throw cancelled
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

    // =================================================================
    // Direct 4: Madurai (Dramacool — KO)
    // =================================================================
    private suspend fun resolveDramacool(
        payload: StreamPayload,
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
            } catch (cancelled: CancellationException) {
                throw cancelled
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
            } catch (cancelled: CancellationException) {
                throw cancelled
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

        val targetEpUrl: String = if (payload.mediaType == "tv" && payload.episode != null) {
            orderedEps.firstOrNull { it.second == payload.episode }?.first
                ?: orderedEps.getOrNull(payload.episode - 1)?.first
                ?: return false
        } else {
            orderedEps.first().first
        }

        val epHtml = try {
            app.get(targetEpUrl, headers = mapOf("User-Agent" to ua, "Referer" to (detailUrl ?: activeBase))).text
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return false
        }

        val iframeSrc = Regex("""<iframe[^>]*src="([^"]+)"""", RegexOption.IGNORE_CASE)
            .find(epHtml)?.groupValues?.get(1) ?: return false
        val embedUrl = resolveUrl(iframeSrc, vidBasicOrigin)
        val embedHtml = try {
            app.get(embedUrl, headers = mapOf("User-Agent" to ua, "Referer" to targetEpUrl)).text
        } catch (cancelled: CancellationException) {
            throw cancelled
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
                } catch (cancelled: CancellationException) {
                    throw cancelled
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
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                }

                if (emitLink(
                        callback = callback,
                        sourceName = "Madurai",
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
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    ""
                }
                if (lowerPath.endsWith(".m3u8") || lowerPath.endsWith(".mp4")) {
                    if (emitLink(
                            callback = callback,
                            sourceName = "Madurai",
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
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                    }
                }
            }
        }

        return emittedAny
    }

    // =================================================================
    // Direct 5: Travancore (YouTube — Movies only)
    // =================================================================
    private suspend fun resolveYouTube(
        payload: StreamPayload,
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
        } catch (cancelled: CancellationException) {
            throw cancelled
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
        val runtimeSec = payload.runtimeMinutes?.times(60)

        val ranked = candidates.mapNotNull { cand ->
            val candTokens = tokenize(cand.title).toSet()
            if (!wantedTokens.all { candTokens.contains(it) }) return@mapNotNull null
            if (isBlocked("${cand.title} ${cand.description}")) return@mapNotNull null

            if (runtimeSec != null) {
                val diff = kotlin.math.abs(cand.durationSec - runtimeSec)
                if (diff > 30 * 60) return@mapNotNull null
            } else {
                if (cand.durationSec < 3600) return@mapNotNull null
                val isOff = officialChannels.contains(cand.channelId)
                val startsTitle = tokenize(cand.title).joinToString(" ").startsWith(wantedNorm)
                if (!isOff && !startsTitle) return@mapNotNull null
            }

            var rank = 0
            if (officialChannels.contains(cand.channelId)) rank += 100
            if (tokenize(cand.title).joinToString(" ").startsWith(wantedNorm)) rank += 10
            rank -= if (runtimeSec != null) {
                kotlin.math.abs(cand.durationSec - runtimeSec) / 60
            } else {
                kotlin.math.abs(cand.durationSec - 7200) / 60
            }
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
            } catch (cancelled: CancellationException) {
                throw cancelled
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
                    sourceName = "YT",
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

    // =================================================================
    // Direct 6: VixSrc Direct
    // =================================================================
    private suspend fun resolveVixSrc(
        payload: StreamPayload,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        if (payload.tmdbId <= 0) return false
        val baseUrl = "https://vixsrc.to"
        val ua = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36"
        val pageUrl = if (payload.mediaType == "tv" && payload.season != null && payload.episode != null) {
            "$baseUrl/tv/${payload.tmdbId}/${payload.season}/${payload.episode}"
        } else {
            "$baseUrl/movie/${payload.tmdbId}"
        }

        val html = try {
            app.get(pageUrl, headers = mapOf("User-Agent" to ua, "Referer" to "$baseUrl/")).text
        } catch (cancelled: CancellationException) {
            throw cancelled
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
            } catch (cancelled: CancellationException) {
                throw cancelled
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
            sourceName = "VixSrc",
            streamName = shortServerTitle("VixSrc", "EN", "1080p"),
            url = masterUrl,
            isM3u8 = true,
            headers = mapOf("Referer" to pageUrl, "Origin" to baseUrl, "User-Agent" to ua),
            quality = Qualities.P1080.value
        )
    }

    // =================================================================
    // Helpers
    // =================================================================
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
            clean.contains("2160") || clean.contains("4k") -> Qualities.P2160.value
            clean.contains("1080") -> Qualities.P1080.value
            clean.contains("720") -> Qualities.P720.value
            clean.contains("480") -> Qualities.P480.value
            else -> Qualities.P720.value
        }
    }

    private fun urlEncode(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())
}



internal const val SFLIX_HOME = "https://sflix.film/"

internal fun validId(id: String) = id.matches(Regex("[1-9][0-9]{0,24}"))
internal fun idFrom(url: String) = Regex("""[?&](?:id|subjectId)=(\d+)(?:&|#|$)""")
    .find(url)?.groupValues?.get(1)?.takeIf(::validId).orEmpty()

internal fun isWebUrl(url: String): Boolean = runCatching {
    val uri = URI(url)
    uri.scheme in listOf("https", "http") && !uri.host.isNullOrEmpty() && uri.rawUserInfo == null
}.getOrDefault(false)

internal fun siteUrl(raw: String): String? = runCatching {
    val uri = URI(SFLIX_HOME).resolve(raw.trim())
    if (uri.scheme != "https" || !uri.host.equals("sflix.film", true) ||
        uri.port !in listOf(-1, 443) || uri.rawUserInfo != null) null else uri.toASCIIString()
}.getOrNull()

internal fun slug(value: String): String? {
    val path = value.substringBefore('?').substringBefore('#').trim().trimEnd('/')
    return path.substringAfter("/detail/").takeIf {
        it.matches(Regex("""[\p{L}\p{N}_.~-]{1,300}""")) && it != "." && it != ".." && it != "null"
    }
}

internal data class SflixStatus(
    val title: String, val detail: String, val page: String = SFLIX_HOME,
    val ok: Boolean = false, val challenge: Boolean = false,
    val time: Long = System.currentTimeMillis()
)

internal data class SflixReply(
    val code: Int, val body: String, val mitigated: String? = null, val retryAfter: String? = null
) {
    fun problem(page: String): SflixStatus? {
        val head = body.take(20000)
        val challenge = mitigated.equals("challenge", true) ||
            (head.trimStart().startsWith("<") && head.contains("/cdn-cgi/challenge-platform/", true) &&
                (head.contains("_cf_chl_opt") || head.contains("<title>Just a moment", true)))
        val wait = retryAfter?.toIntOrNull()?.takeIf { it > 0 }?.let { "Retry in $it seconds." } ?: "Try again later."
        return when {
            challenge -> SflixStatus("Cloudflare verification", "Complete the check in CloudStream’s browser, then retry. A separate browser may use a different session.", page, challenge = true)
            code == 429 -> SflixStatus("Rate limited", wait, page)
            code in listOf(401, 403, 451) -> SflixStatus("Access restricted", "HTTP $code. Check access on the website.", page)
            code == 404 -> SflixStatus("Page not found", "Refresh search and open the title again.", page)
            code !in 200..299 -> SflixStatus("Service unavailable", "HTTP $code. $wait", page)
            else -> null
        }
    }
}

internal object SflixHealth {
    @Volatile var last = SflixStatus("Ready to check", "Check the catalogue connection or open Sflix to verify manually.")
        private set
    fun record(value: SflixStatus) { last = value }
    fun fail(value: SflixStatus): Nothing {
        record(value)
        throw ErrorLoadingException("${value.title}. ${value.detail} Open Flixtended settings → Cloudflare & access.")
    }
}
