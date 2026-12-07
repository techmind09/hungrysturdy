package com.hungrysturdy

import android.net.Uri
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.CloudStreamApp
import com.lagradost.cloudstream3.LoadResponse.Companion.addActors
import com.lagradost.cloudstream3.LoadResponse.Companion.addImdbId
import com.lagradost.cloudstream3.LoadResponse.Companion.addTMDbId
import com.lagradost.cloudstream3.LoadResponse.Companion.addTrailer
import com.lagradost.cloudstream3.network.CloudflareKiller
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.utils.DataStore.getKey
import com.lagradost.cloudstream3.utils.DataStore.setKey
import com.lagradost.nicehttp.NiceResponse
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Arrays
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class FlixtendedProvider : MainAPI() {
    private val tmdbBase = "https://api.themoviedb.org/3"
    private val tmdbApiKey = "e76d52f346700d0edf06fb2e938f98ad"
    private val imgBase: String
        get() = FlixtendedSettingsStore.getPosterBaseUrl()

    private val scraperBaseUrl: String
        get() = FlixtendedSettingsStore.load().customScraperUrl.trim().ifBlank { "https://scraper.flix.quest" }
    private val anivortexBaseUrl = "https://api.anivortex.in"
    private val flixCfKiller = CloudflareKiller()

    private val sflixMain = "https://sflix.film"
    private val sflixPlayerDomain = "https://mzfi.me"
    private val sflixTokenBootstrapUrl =
        "https://apig.inmoviebox.com/wefeed-mobile-bff/tab/ranking-list?tabId=0&categoryType=4516404531735022304&page=1&perPage=1"
    private val sflixSecretB64 = "NzZpUmwwN3MweFNOOWpxbUVXQXQ3OUVCSlp1bElRSXNWNjRGWnIyTw=="
    @Volatile
    private var sflixBearerToken: String? = null

    private val sflixWebUa =
        "Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/154.0.0.0 Mobile Safari/537.36"
    private val sflixUserCookies =
        "sflix_i18n_lang=en; _ga=GA1.1.622965780.1794742147; " +
            "sflix_token=%22eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJ1aWQiOjE5NjY4NTU1NTcyNzgwNjIyNzYsImF0cCI6MywiZXh0IjoiMTc5NDc0MjE0NyIsImV4cCI6MTgwMjUxODE0NywiaWF0IjoxNzk0NzQxODQ3fQ.8aOIckQOSKyISQdl85SAJvuMlhXfWodHmcPOIvlg0pM%22; " +
            "vrk4n8fqhwc3jzy7pbsmgt6dx5lha2u9=01a1b98c-7aec-7761-b581-b09b7730a724_2; " +
            "dom3ic8zudi28v8lr6fgphwffqoz0j6c=01a1b98c-7aec-7761-b581-b09b7730a724"
    private val sflixReqHeaders = mapOf(
        "Referer" to "$sflixMain/",
        "User-Agent" to sflixWebUa,
        "Cookie" to sflixUserCookies,
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
    )
    private val sflixPosterHeaders = mapOf(
        "Referer" to "$sflixMain/",
        "User-Agent" to sflixWebUa,
        "Cookie" to sflixUserCookies,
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
    override var lang = "en"
    override val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.AsianDrama,
        TvType.Anime,
        TvType.AnimeMovie,
        TvType.Live
    )

    private val mapper = jacksonObjectMapper()
    private val random = SecureRandom()
    private val deviceId: String = ByteArray(16).apply { random.nextBytes(this) }
        .joinToString("") { String.format("%02x", it) }

    private val defaultMainPage = mainPageOf(
        "iptv://indian" to "Live TV · Indian",
        "iptv://international" to "Live TV · International",
        "$sflixMain/" to "Featured",
        "$sflixMain/ranking-list?id=5692654647815587592&page_from=more_SUBJECTS_MOVIE" to "Cinema",
        "$tmdbBase/trending/tv/day?api_key=$tmdbApiKey&language=en-US" to "Top 10 series today",
        "$tmdbBase/trending/tv/week?api_key=$tmdbApiKey&language=en-US" to "Trending series",
        "$tmdbBase/trending/movie/week?api_key=$tmdbApiKey&language=en-US" to "Trending movies",
        "$tmdbBase/movie/now_playing?api_key=$tmdbApiKey&language=en-US" to "New movies",
        "$tmdbBase/tv/on_the_air?api_key=$tmdbApiKey&language=en-US" to "New episodes",
        "$tmdbBase/tv/popular?api_key=$tmdbApiKey&language=en-US" to "Popular series",
        "$tmdbBase/discover/tv?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc" to "Popular TV Series",
        "$tmdbBase/discover/movie?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_genres=28" to "Action Movies",
        "$sflixMain/ranking-list?id=6843072545655603600&page_from=more_SUBJECTS_MOVIE" to "Popular Movies",
        "$sflixMain/ranking-list?id=8019599703232971616&page_from=more_SUBJECTS_MOVIE" to "Hollywood",
        "$sflixMain/ranking-list?id=414907768299210008&page_from=more_SUBJECTS_MOVIE" to "Bollywood",
        "$sflixMain/ranking-list?id=3859721901924910512&page_from=more_SUBJECTS_MOVIE" to "South Indian",
        "$sflixMain/ranking-list?id=4903182713986896328&page_from=more_SUBJECTS_MOVIE" to "Indian Drama",
        "$sflixMain/ranking-list?id=2602566563471442096&page_from=more_SUBJECTS_MOVIE" to "Trending Punjabi",
        "$sflixMain/ranking-list?id=4380734070238626200&page_from=more_SUBJECTS_MOVIE" to "K-Drama",
        "$sflixMain/ranking-list?id=8624142774394406504&page_from=more_SUBJECTS_MOVIE" to "C-Drama",
        "$sflixMain/ranking-list?id=8434602210994128512&page_from=more_SUBJECTS_MOVIE" to "Top Anime",
        "$tmdbBase/discover/tv?api_key=$tmdbApiKey&language=en-US&sort_by=first_air_date.desc&with_genres=16&with_original_language=ja" to "Latest Anime",
        "$tmdbBase/discover/tv?api_key=$tmdbApiKey&language=en-US&sort_by=vote_average.desc&vote_count.gte=150&with_genres=16&with_original_language=ja" to "Top Rated Anime",
        "$tmdbBase/discover/tv?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_genres=16,10759&with_original_language=ja" to "Action Anime",
        "$tmdbBase/discover/tv?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_genres=16,10749&with_original_language=ja" to "Romance Anime",
        "$tmdbBase/discover/tv?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_genres=16,35&with_original_language=ja" to "Comedy Anime",
        "$tmdbBase/discover/movie?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_genres=16&with_original_language=ja" to "Anime Movies",
        "$sflixMain/ranking-list?id=5177200225164885656&page_from=more_SUBJECTS_MOVIE" to "Turkish Drama",
        "$sflixMain/ranking-list?id=1440506765396822800&page_from=more_SUBJECTS_MOVIE" to "Western TV",
        "$sflixMain/ranking-list?id=537172945375056936&page_from=more_SUBJECTS_MOVIE" to "Hot Short TV",
        "$tmdbBase/discover/movie?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_original_language=hi" to "Top 10 Hindi movies",
        "$tmdbBase/discover/movie?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_original_language=ta" to "Top 10 Tamil movies",
        "$tmdbBase/discover/movie?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_original_language=ml" to "Top 10 Malayalam movies",
        "$tmdbBase/discover/tv?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_original_language=hi" to "Top 10 Hindi series",
        "$tmdbBase/discover/tv?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_original_language=ta" to "Top 10 Tamil series",
        "$tmdbBase/discover/tv?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_original_language=te" to "Top 10 Telugu series",
        "$tmdbBase/discover/tv?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_original_language=ml" to "Top 10 Malayalam series",
        "$tmdbBase/discover/movie?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_watch_providers=337&watch_region=US" to "Popular movies on Disney+",
        "$tmdbBase/discover/tv?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_watch_providers=8&watch_region=US" to "Popular series on Netflix",
        "$tmdbBase/discover/tv?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_watch_providers=122&watch_region=IN" to "SonyLiv",
        "$tmdbBase/discover/tv?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_watch_providers=232&watch_region=IN" to "Zee5",
        "$tmdbBase/discover/tv?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_watch_providers=237&watch_region=IN" to "MX Player",
        "$tmdbBase/discover/tv?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_watch_providers=1899&watch_region=ZA" to "Showmax",
        "$tmdbBase/discover/movie?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_watch_providers=539&watch_region=IN" to "Aha",
        "$tmdbBase/movie/top_rated?api_key=$tmdbApiKey&language=en-US" to "Top rated movies",
        "$tmdbBase/tv/top_rated?api_key=$tmdbApiKey&language=en-US" to "Top rated series",
        "$tmdbBase/movie/upcoming?api_key=$tmdbApiKey&language=en-US" to "Upcoming movies",
        "$tmdbBase/discover/movie?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_genres=28" to "Action",
        "$tmdbBase/discover/movie?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_genres=18" to "Drama",
        "$tmdbBase/discover/movie?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_genres=14" to "Fantasy",
        "$tmdbBase/discover/movie?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_genres=10751" to "Family",
        "$tmdbBase/discover/movie?api_key=$tmdbApiKey&language=en-US&sort_by=popularity.desc&with_genres=99" to "Documentary"
    )

    override val mainPage: List<MainPageData>
        get() {
            val settings = FlixtendedSettingsStore.load()
            val byName = defaultMainPage.associateBy { it.name.lowercase(Locale.ROOT) }
            val ordered = mutableListOf<MainPageData>()
            val seen = mutableSetOf<String>()
            for (section in settings.homeSections) {
                val key = section.title.lowercase(Locale.ROOT)
                val item = byName[key] ?: continue
                seen.add(key)
                if (section.enabled && FlixtendedSettingsStore.isHomeSectionEnabled(item.name, settings)) {
                    ordered.add(item)
                }
            }
            for (item in defaultMainPage) {
                val key = item.name.lowercase(Locale.ROOT)
                if (seen.add(key) && FlixtendedSettingsStore.isHomeSectionEnabled(item.name, settings)) {
                    ordered.add(item)
                }
            }
            return ordered.ifEmpty { defaultMainPage }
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
        val anivortexTitleId: Int? = null,
        val anivortexEpisodeId: Int? = null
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
                sflixDubsJson?.let { put("sflixDubsJson", it) }
                anivortexTitleId?.let { put("anivortexTitleId", it) }
                anivortexEpisodeId?.let { put("anivortexEpisodeId", it) }
            }.toString()
            return "flixtended://" + Base64.encodeToString(
                json.toByteArray(Charsets.UTF_8),
                Base64.URL_SAFE or Base64.NO_WRAP
            )
        }

        companion object {
            fun decode(raw: String): StreamPayload? {
                return try {
                    val trimmed = raw.trim()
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
                        sflixDubsJson = obj.optString("sflixDubsJson", "").takeIf { it.isNotBlank() },
                        anivortexTitleId = obj.optInt("anivortexTitleId", -1).takeIf { it > 0 },
                        anivortexEpisodeId = obj.optInt("anivortexEpisodeId", -1).takeIf { it > 0 }
                    ).takeIf { it.title.isNotBlank() }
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
        @JsonProperty("overview") val overview: String? = null,
        @JsonProperty("release_date") val releaseDate: String? = null,
        @JsonProperty("first_air_date") val firstAirDate: String? = null,
        @JsonProperty("media_type") val mediaType: String? = null,
        @JsonProperty("runtime") val runtime: Int? = null,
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
        @JsonProperty("episode_number") val episodeNumber: Int? = null,
        @JsonProperty("season_number") val seasonNumber: Int? = null,
        @JsonProperty("still_path") val stillPath: String? = null
    )

    data class TmdbSeasonDetails(
        @JsonProperty("episodes") val episodes: List<TmdbEpisode>? = null
    )

    data class TmdbSearchResponse(
        @JsonProperty("results") val results: List<TmdbItem>? = null
    )

    data class EnrichedTmdbData(
        val tmdbId: Int? = null,
        val imdbId: String? = null,
        val logoUrl: String? = null,
        val backdropUrl: String? = null,
        val posterUrl: String? = null,
        val overview: String? = null,
        val rating: Double? = null,
        val genres: List<String>? = null,
        val actors: List<Actor>? = null,
        val trailerUrl: String? = null
    )

    private fun TmdbItem.toSearchResponse(forceType: TvType? = null): SearchResponse? {
        val itemId = id ?: return null
        val itemTitle = (title ?: name)?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val poster = posterPath?.takeIf { it.isNotBlank() }?.let { "$imgBase$it" }
        val isTv = forceType == TvType.TvSeries ||
            mediaType == "tv" ||
            (forceType == null && firstAirDate != null && title == null)

        val url = if (isTv) "$tmdbBase/tv/$itemId" else "$tmdbBase/movie/$itemId"
        return if (isTv) {
            newTvSeriesSearchResponse(itemTitle, url, TvType.TvSeries) {
                posterUrl = poster
            }
        } else {
            newMovieSearchResponse(itemTitle, url, TvType.Movie) {
                posterUrl = poster
            }
        }
    }

    // =================================================================
    // AniVortex Auth, Registration & Metadata Helper
    // =================================================================
    private object FlixAniVortexAuth {
        private const val EMPTY_BODY_SHA256 =
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        private const val BASE_URL = "https://api.anivortex.in"
        private const val KEY_ALIAS_DER_CN = "Android Keystore Key"
        private const val REGISTER_PREFIX = "ANIVORTEX-INSTALL-REGISTER-V1"
        private const val KEYSTORE_ALIAS = "anivortex_install_signing_v1"

        private val revokedInstallIds = mutableSetOf(
            "bb318836-f481-4ff9-89ff-8e6f980263b1",
            "b0e13a35-06d9-48ea-a5f2-d86477c79514"
        )
        private val regHeaders = mapOf(
            "user-agent" to "Dart/3.10 (dart:io)",
            "content-type" to "application/json",
            "accept" to "application/json"
        )
        private val mutex = Mutex()
        private val pushSyncMutex = Mutex()

        @Volatile
        private var cachedKeyB64: String? = null

        @Volatile
        private var cachedPrivateKey: PrivateKey? = null

        @Volatile
        private var lastAttemptMs: Long = 0L

        @Volatile
        private var rateLimitUntilMs: Long = 0L

        @Volatile
        var lastFailure: String? = null
            private set

        private val ECDSA_WITH_SHA256 = byteArrayOf(
            0x2a, 0x86.toByte(), 0x48, 0xce.toByte(), 0x3d, 0x04, 0x03, 0x02
        )
        private val ID_EC_PUBLIC_KEY = byteArrayOf(
            0x2a, 0x86.toByte(), 0x48, 0xce.toByte(), 0x3d, 0x02, 0x01
        )
        private val PRIME256V1 = byteArrayOf(
            0x2a, 0x86.toByte(), 0x48, 0xce.toByte(), 0x3d, 0x03, 0x01, 0x07
        )

        private enum class RegOutcome {
            SUCCESS, FAILED, RATE_LIMITED, SERVER_REJECTED
        }

        private fun readStringPref(key: String): String? {
            return try {
                val ctx = CloudStreamApp.context ?: return null
                with(DataStore) {
                    ctx.getKey<String>(key)?.takeIf { it.isNotBlank() }
                }
            } catch (_: Throwable) {
                null
            }
        }

        private fun readBooleanPref(key: String): Boolean {
            return try {
                val ctx = CloudStreamApp.context ?: return false
                with(DataStore) {
                    ctx.getKey<Boolean>(key) ?: false
                }
            } catch (_: Throwable) {
                false
            }
        }

        private fun readLongPref(key: String): Long {
            return try {
                val ctx = CloudStreamApp.context ?: return 0L
                with(DataStore) {
                    ctx.getKey<Long>(key) ?: 0L
                }
            } catch (_: Throwable) {
                0L
            }
        }

        private fun <T : Any> writePref(key: String, value: T) {
            try {
                val ctx = CloudStreamApp.context ?: return
                with(DataStore) {
                    ctx.setKey(key, value)
                }
            } catch (_: Throwable) {
            }
        }

        val installationId: String
            get() = readStringPref("ANIVORTEX_INSTALL_ID")?.takeUnless { it in revokedInstallIds } ?: ""

        val keyId: String
            get() = readStringPref("ANIVORTEX_KEY_ID") ?: ""

        private val privateKeyB64: String
            get() = readStringPref("ANIVORTEX_PRIVATE_KEY") ?: ""

        fun hasValidCredentials(): Boolean {
            return installationId.isNotBlank() &&
                keyId.isNotBlank() &&
                (getKeystorePrivateKey() != null || privateKeyB64.isNotBlank())
        }

        fun invalidateCache() {
            cachedKeyB64 = null
            cachedPrivateKey = null
        }

        fun markCurrentCredentialsInvalid() {
            readStringPref("ANIVORTEX_INSTALL_ID")?.let { revokedInstallIds.add(it) }
            writePref("ANIVORTEX_INSTALL_ID", "")
            writePref("ANIVORTEX_KEY_ID", "")
            writePref("ANIVORTEX_PRIVATE_KEY", "")
            writePref("ANIVORTEX_USE_KEYSTORE", false)
            invalidateCache()
        }

        fun clearKeystoreKey() {
            try {
                val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                if (ks.containsAlias(KEYSTORE_ALIAS)) ks.deleteEntry(KEYSTORE_ALIAS)
                if (ks.containsAlias("anivortex_cs3_v1")) ks.deleteEntry("anivortex_cs3_v1")
            } catch (_: Throwable) {
            }
        }

        fun getKeystorePrivateKey(): PrivateKey? {
            return try {
                if (!readBooleanPref("ANIVORTEX_USE_KEYSTORE")) return null
                val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                if (!ks.containsAlias(KEYSTORE_ALIAS)) return null
                ks.getKey(KEYSTORE_ALIAS, null) as? PrivateKey
            } catch (_: Throwable) {
                null
            }
        }

        private fun getPrivateKey(): PrivateKey {
            getKeystorePrivateKey()?.let { return it }
            val currentB64 = privateKeyB64
            if (currentB64.isBlank()) {
                throw IllegalStateException("AniVortex credentials missing")
            }
            if (cachedKeyB64 == currentB64 && cachedPrivateKey != null) {
                return cachedPrivateKey!!
            }
            val keyBytes = Base64.decode(currentB64, Base64.DEFAULT)
            val spec = PKCS8EncodedKeySpec(keyBytes)
            val key = KeyFactory.getInstance("EC").generatePrivate(spec)
            cachedKeyB64 = currentB64
            cachedPrivateKey = key
            return key
        }

        fun buildHeaders(
            method: String = "GET",
            path: String,
            queryParams: Map<String, String> = emptyMap(),
            body: ByteArray? = null
        ): Pair<String, Map<String, String>> {
            val sortedQuery = if (queryParams.isNotEmpty()) {
                queryParams.entries
                    .sortedBy { it.key }
                    .joinToString("&") { (k, v) ->
                        val encodedVal = URLEncoder.encode(v, "UTF-8").replace("+", "%20")
                        "$k=$encodedVal"
                    }
            } else {
                ""
            }

            val currentInstallId = installationId
            val currentKeyId = keyId
            if (currentInstallId.isBlank() || currentKeyId.isBlank()) {
                throw IllegalStateException("AniVortex install/key id missing")
            }

            val requestId = UUID.randomUUID().toString()
            val timestamp = (System.currentTimeMillis() / 1000L).toString()
            val bodySha256 = if (body != null && body.isNotEmpty()) {
                sha256Hex(body)
            } else {
                EMPTY_BODY_SHA256
            }

            val canonicalMessage = listOf(
                "ANIVORTEX-SIGNED-REQUEST-V1",
                currentInstallId,
                currentKeyId,
                requestId,
                timestamp,
                method.uppercase(Locale.ROOT),
                path,
                sortedQuery,
                bodySha256
            ).joinToString("\n")

            val signer = Signature.getInstance("SHA256withECDSA")
            signer.initSign(getPrivateKey())
            signer.update(canonicalMessage.toByteArray(Charsets.UTF_8))
            val signature = Base64.encodeToString(
                signer.sign(),
                Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
            ).trimEnd('=')

            val headers = mapOf(
                "user-agent" to "Dart/3.10 (dart:io)",
                "x-anivortex-installation-id" to currentInstallId,
                "x-anivortex-key-id" to currentKeyId,
                "x-anivortex-request-id" to requestId,
                "x-anivortex-timestamp" to timestamp,
                "x-anivortex-signature" to signature
            )
            return sortedQuery to headers
        }

        suspend fun ensureRegistered(): Boolean {
            if (hasValidCredentials()) return true
            mutex.withLock {
                if (hasValidCredentials()) return true
                val now = System.currentTimeMillis()
                if (now - lastAttemptMs < 5000L) return false
                lastAttemptMs = now
                return resolveCredentials()
            }
        }

        suspend fun reRegister(): Boolean {
            mutex.withLock {
                lastAttemptMs = 0L
                rateLimitUntilMs = 0L
                markCurrentCredentialsInvalid()
                return resolveCredentials()
            }
        }

        private suspend fun resolveCredentials(): Boolean {
            lastFailure = null
            val now = System.currentTimeMillis()
            if (now < rateLimitUntilMs) return false
            var outcome = performRegistration(attested = false)
            if (outcome == RegOutcome.FAILED) {
                outcome = performRegistration(attested = true)
            }
            return outcome == RegOutcome.SUCCESS
        }

        private fun generateAttestedKey(challengeBytes: ByteArray, strongbox: Boolean): KeyPair {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (ks.containsAlias(KEYSTORE_ALIAS)) {
                try {
                    ks.deleteEntry(KEYSTORE_ALIAS)
                } catch (_: Throwable) {
                }
            }
            val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
            val specBuilder = KeyGenParameterSpec.Builder(KEYSTORE_ALIAS, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .setUserAuthenticationRequired(false)
                .setAttestationChallenge(challengeBytes)
            if (strongbox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                specBuilder.setIsStrongBoxBacked(true)
            }
            kpg.initialize(specBuilder.build())
            return kpg.generateKeyPair()
        }

        private suspend fun performRegistration(attested: Boolean): RegOutcome {
            return try {
                val challengeBody =
                    """{"platform":"android","package_name":"app.anivortex.mobile","version_name":"5.0.1","version_code":503}"""
                val challengeResp = app.post(
                    url = "$BASE_URL/api/v1/install/challenge",
                    headers = regHeaders,
                    json = challengeBody
                )
                if (challengeResp.code == 429) {
                    val retryAfter = challengeResp.headers["retry-after"]?.toLongOrNull() ?: 60L
                    rateLimitUntilMs = System.currentTimeMillis() + (1000L * retryAfter)
                    lastFailure = "Challenge rate-limited"
                    return RegOutcome.RATE_LIMITED
                }
                if (!challengeResp.isSuccessful) {
                    lastFailure = "Challenge failed: ${challengeResp.code}"
                    return RegOutcome.SERVER_REJECTED
                }

                val cObj = JSONObject(challengeResp.text)
                val challengeId = cObj.optString("challenge_id", "")
                val challengeStr = cObj.optString("challenge", "")
                if (challengeId.isBlank() || challengeStr.isBlank()) {
                    lastFailure = "Invalid challenge"
                    return RegOutcome.FAILED
                }

                val challengeBytes = Base64.decode(
                    challengeStr,
                    Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
                )

                val privateKey: PrivateKey
                val chainB64: List<String>

                if (attested) {
                    val keyPair = try {
                        generateAttestedKey(challengeBytes, strongbox = true)
                    } catch (_: Throwable) {
                        generateAttestedKey(challengeBytes, strongbox = false)
                    }
                    privateKey = keyPair.private
                    val ks2 = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                    val chain = ks2.getCertificateChain(KEYSTORE_ALIAS)
                    if (chain == null || chain.isEmpty()) {
                        lastFailure = "No attestation chain"
                        return RegOutcome.FAILED
                    }
                    chainB64 = chain.map { Base64.encodeToString(it.encoded, Base64.NO_WRAP) }
                } else {
                    val kpg = KeyPairGenerator.getInstance("EC")
                    kpg.initialize(ECGenParameterSpec("secp256r1"))
                    val keyPair = kpg.generateKeyPair()
                    privateKey = keyPair.private
                    val publicKey = keyPair.public as? ECPublicKey ?: run {
                        lastFailure = "Software key is not EC"
                        return RegOutcome.FAILED
                    }
                    val leafDer = buildLeafCertificate(privateKey, publicKey)
                    CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(leafDer))
                    val leafB64 = Base64.encodeToString(leafDer, Base64.NO_WRAP)
                    chainB64 = listOf(leafB64, leafB64)
                }

                val canonical = "$REGISTER_PREFIX\n$challengeId\n${b64UrlNoPad(sha256(challengeBytes))}"
                val signer = Signature.getInstance("SHA256withECDSA")
                signer.initSign(privateKey)
                signer.update(canonical.toByteArray(Charsets.UTF_8))
                val proofSig = b64UrlNoPad(signer.sign())

                val chainJson = chainB64.joinToString(",") { "\"$it\"" }
                val registerBody =
                    """{"challenge_id":"$challengeId","certificate_chain":[$chainJson],"proof_signature":"$proofSig"}"""

                val registerResp = app.post(
                    url = "$BASE_URL/api/v1/install/register",
                    headers = regHeaders,
                    json = registerBody
                )
                if (registerResp.code == 429) {
                    val retryAfter = registerResp.headers["retry-after"]?.toLongOrNull() ?: 60L
                    rateLimitUntilMs = System.currentTimeMillis() + (1000L * retryAfter)
                    lastFailure = "Register rate-limited"
                    return RegOutcome.RATE_LIMITED
                }
                if (!registerResp.isSuccessful) {
                    lastFailure = "Register rejected: ${registerResp.code}"
                    return RegOutcome.SERVER_REJECTED
                }

                val rObj = JSONObject(registerResp.text)
                val installId = rObj.optString("installation_id", "")
                val kId = rObj.optString("key_id", "")
                if (installId.isBlank() || kId.isBlank()) {
                    lastFailure = "Missing registration fields"
                    return RegOutcome.FAILED
                }

                writePref("ANIVORTEX_INSTALL_ID", installId)
                writePref("ANIVORTEX_KEY_ID", kId)
                if (attested) {
                    writePref("ANIVORTEX_USE_KEYSTORE", true)
                    writePref("ANIVORTEX_PRIVATE_KEY", "")
                } else {
                    writePref("ANIVORTEX_USE_KEYSTORE", false)
                    writePref("ANIVORTEX_PRIVATE_KEY", Base64.encodeToString(privateKey.encoded, Base64.NO_WRAP))
                    clearKeystoreKey()
                }
                invalidateCache()
                lastFailure = null

                try {
                    syncInstallationPush(force = false)
                } catch (_: Throwable) {
                }

                RegOutcome.SUCCESS
            } catch (e: Throwable) {
                lastFailure = e.message
                Log.w("FlixtendedAV", "Registration error: ${e.message}")
                RegOutcome.FAILED
            }
        }

        suspend fun syncInstallationPush(force: Boolean = false): Boolean {
            if (!hasValidCredentials()) return false
            pushSyncMutex.withLock {
                val now = System.currentTimeMillis()
                val lastSync = readLongPref("ANIVORTEX_LAST_PUSH_SYNC")
                if (!force && now - lastSync < 10_000L) return false
                return try {
                    val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
                        timeZone = TimeZone.getTimeZone("UTC")
                    }
                    val isoTime = sdf.format(Date())
                    val jsonBody =
                        """{"environment":"prod","platform":"android","version_code":503,"notification_status":"authorized","movie_series_subscribed":true,"anime_subscribed":false,"synchronized_at":"$isoTime"}"""
                    val (_, headers) = buildHeaders(
                        method = "PUT",
                        path = "/api/v1/push/installation",
                        body = jsonBody.toByteArray(Charsets.UTF_8)
                    )
                    val resp = app.put(
                        url = "$BASE_URL/api/v1/push/installation",
                        headers = headers,
                        json = jsonBody
                    )
                    if (resp.isSuccessful) {
                        writePref("ANIVORTEX_LAST_PUSH_SYNC", System.currentTimeMillis())
                        true
                    } else {
                        false
                    }
                } catch (_: Throwable) {
                    false
                }
            }
        }

        suspend fun apiGet(url: String): NiceResponse {
            val (query, headers) = buildHeadersFromFullUrl(url)
            val targetUrl = if (query.isNotEmpty()) {
                "${url.substringBefore("?")}?$query"
            } else {
                url.substringBefore("?")
            }
            val resp = app.get(targetUrl, headers = headers)
            if (resp.code == 401 && reRegister()) {
                val (freshQuery, freshHeaders) = buildHeadersFromFullUrl(url)
                val freshUrl = if (freshQuery.isNotEmpty()) {
                    "${url.substringBefore("?")}?$freshQuery"
                } else {
                    url.substringBefore("?")
                }
                return app.get(freshUrl, headers = freshHeaders)
            }
            return resp
        }

        private fun buildHeadersFromFullUrl(url: String): Pair<String, Map<String, String>> {
            val path = url.substringAfter(BASE_URL).substringBefore("?")
            val queryStr = if (url.contains("?")) url.substringAfter("?") else ""
            val queryMap = if (queryStr.isNotEmpty()) {
                queryStr.split("&").mapNotNull { part ->
                    val kv = part.split("=", limit = 2)
                    if (kv.size == 2) kv[0] to URLDecoder.decode(kv[1], "UTF-8") else null
                }.toMap()
            } else {
                emptyMap()
            }
            return buildHeaders(method = "GET", path = path, queryParams = queryMap)
        }

        private fun buildLeafCertificate(privateKey: PrivateKey, publicKey: ECPublicKey): ByteArray {
            val tbs = buildTbsCertificate(publicKey)
            val signer = Signature.getInstance("SHA256withECDSA")
            signer.initSign(privateKey)
            signer.update(tbs)
            val certSig = signer.sign()
            val sigAlg = derSequence(derOid(ECDSA_WITH_SHA256))
            return derSequence(tbs, sigAlg, derBitString(certSig))
        }

        private fun buildTbsCertificate(publicKey: ECPublicKey): ByteArray {
            val point = ByteArray(65)
            point[0] = 0x04
            toFixedLengthBytes(publicKey.w.affineX, point, 1, 32)
            toFixedLengthBytes(publicKey.w.affineY, point, 33, 32)

            val serial = BigInteger(159, SecureRandom()).abs().add(BigInteger.ONE)
            val version = derExplicitContextZero(derInteger(BigInteger.valueOf(2L)))
            val serialDer = derInteger(serial)
            val sigAlg = derSequence(derOid(ECDSA_WITH_SHA256))
            val issuer = derCnName()
            val nowMs = System.currentTimeMillis()
            val validity = derSequence(
                derUtcTime(getUtcTime(nowMs - 86_400_000L)),
                derUtcTime(getUtcTime(nowMs + 31_536_000_000L))
            )
            val subject = derCnName()
            val spki = derSequence(
                derSequence(derOid(ID_EC_PUBLIC_KEY), derOid(PRIME256V1)),
                derBitString(point)
            )
            return derSequence(version, serialDer, sigAlg, issuer, validity, subject, spki)
        }

        private fun derCnName(): ByteArray {
            val cnOid = byteArrayOf(0x06, 0x03, 0x55, 0x04, 0x03)
            val atv = derSequence(cnOid, derUtf8String(KEY_ALIAS_DER_CN))
            return derSequence(derSet(atv))
        }

        private fun derLength(len: Int): ByteArray {
            if (len < 0x80) return byteArrayOf(len.toByte())
            var body = BigInteger.valueOf(len.toLong()).toByteArray()
            if (body.size > 1 && body[0] == 0.toByte()) {
                body = body.copyOfRange(1, body.size)
            }
            return byteArrayOf((0x80 or body.size).toByte()) + body
        }

        private fun derTagged(tag: Byte, content: ByteArray, primitive: Boolean = false): ByteArray {
            val constructed = if (primitive) 0 else 0x20
            val outTag = (tag.toInt() or constructed).toByte()
            return byteArrayOf(outTag) + derLength(content.size) + content
        }

        private fun derSequence(vararg parts: ByteArray): ByteArray {
            val combined = parts.fold(ByteArray(0)) { acc, b -> acc + b }
            return derTagged(0x30, combined, primitive = false)
        }

        private fun derSet(content: ByteArray): ByteArray = derTagged(0x31, content, primitive = false)
        private fun derExplicitContextZero(content: ByteArray): ByteArray =
            derTagged(0xa0.toByte(), content, primitive = false)

        private fun derInteger(value: BigInteger): ByteArray {
            var bytes = value.toByteArray()
            if (bytes.isEmpty()) bytes = byteArrayOf(0)
            if ((bytes[0].toInt() and 0x80) != 0) bytes = byteArrayOf(0) + bytes
            return derTagged(0x02, bytes, primitive = true)
        }

        private fun derOid(oidBytes: ByteArray): ByteArray = derTagged(0x06, oidBytes, primitive = true)
        private fun derUtf8String(value: String): ByteArray =
            derTagged(0x0c, value.toByteArray(Charsets.UTF_8), primitive = true)

        private fun getUtcTime(epochMs: Long): String {
            val sdf = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            return sdf.format(Date(epochMs))
        }

        private fun derUtcTime(value: String): ByteArray =
            derTagged(0x17, value.toByteArray(Charsets.US_ASCII), primitive = true)

        private fun derBitString(content: ByteArray): ByteArray =
            derTagged(0x03, byteArrayOf(0) + content, primitive = true)

        private fun toFixedLengthBytes(value: BigInteger, out: ByteArray, offset: Int, length: Int) {
            val raw = value.toByteArray()
            val rawNoSign = if (raw.size > 1 && raw[0] == 0.toByte()) raw.copyOfRange(1, raw.size) else raw
            Arrays.fill(out, offset, offset + length, 0.toByte())
            if (rawNoSign.size <= length) {
                System.arraycopy(rawNoSign, 0, out, offset + (length - rawNoSign.size), rawNoSign.size)
            } else {
                System.arraycopy(rawNoSign, rawNoSign.size - length, out, offset, length)
            }
        }

        private fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)
        private fun sha256Hex(data: ByteArray): String =
            sha256(data).joinToString("") { String.format("%02x", it) }

        private fun b64UrlNoPad(data: ByteArray): String =
            Base64.encodeToString(data, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun extractLogoFromTmdbImages(imagesObj: JSONObject?): String? {
        val logos = imagesObj?.optJSONArray("logos") ?: return null
        if (logos.length() == 0) return null

        fun pathOf(o: JSONObject): String = o.optString("file_path")
        fun isSvg(o: JSONObject): Boolean = pathOf(o).endsWith(".svg", ignoreCase = true)
        fun urlOf(o: JSONObject): String = "https://image.tmdb.org/t/p/w500${pathOf(o)}"

        for (i in 0 until logos.length()) {
            val logo = logos.optJSONObject(i) ?: continue
            val p = pathOf(logo)
            if (p.isBlank() || isSvg(logo)) continue
            val lang = logo.optString("iso_639_1").trim().lowercase(Locale.ROOT)
            if (lang == "en") return urlOf(logo)
        }
        for (i in 0 until logos.length()) {
            val logo = logos.optJSONObject(i) ?: continue
            val p = pathOf(logo)
            if (p.isBlank()) continue
            val lang = logo.optString("iso_639_1").trim().lowercase(Locale.ROOT)
            if (lang == "en") return urlOf(logo)
        }
        for (i in 0 until logos.length()) {
            val logo = logos.optJSONObject(i) ?: continue
            val p = pathOf(logo)
            if (p.isBlank() || isSvg(logo)) continue
            return urlOf(logo)
        }
        val first = logos.optJSONObject(0) ?: return null
        val p = pathOf(first)
        return if (p.isNotBlank()) urlOf(first) else null
    }

    private suspend fun fetchEnrichedTmdbMetadata(
        title: String,
        year: Int? = null,
        isMovie: Boolean = false,
        explicitTmdbId: Int? = null
    ): EnrichedTmdbData? {
        val tmdbType = if (isMovie) "movie" else "tv"
        val resolvedId = explicitTmdbId?.takeIf { it > 0 } ?: run {
            val clean = title
                .replace(Regex("\\((?:19|20)\\d{2}\\)"), "")
                .replace(Regex("(?i)\\b(?:season|s)\\s*\\d+.*"), "")
                .replace(Regex("\\[.*?]|\\(.*?\\)|\\{.*?\\}"), "")
                .trim()
            if (clean.isBlank()) return null
            val qUrl = "$tmdbBase/search/$tmdbType?api_key=$tmdbApiKey&query=${urlEncode(clean)}&include_adult=false"
            val arr = runCatching { JSONObject(app.get(qUrl).text).optJSONArray("results") }.getOrNull()
            arr?.optJSONObject(0)?.optInt("id", 0)?.takeIf { it > 0 }
        } ?: return null

        val detailUrl =
            "$tmdbBase/$tmdbType/$resolvedId?api_key=$tmdbApiKey&append_to_response=images,credits,external_ids,videos&include_image_language=en,hi,ja,null"
        val text = runCatching { app.get(detailUrl).text }.getOrNull() ?: return null
        val json = JSONObject(text)

        val backdropPath = json.optString("backdrop_path").takeIf { it.isNotBlank() }
        val backdropUrl = backdropPath?.let { "https://image.tmdb.org/t/p/original$it" }
        val posterPath = json.optString("poster_path").takeIf { it.isNotBlank() }
        val posterUrl = posterPath?.let { "$imgBase$it" }
        val logoUrl = extractLogoFromTmdbImages(json.optJSONObject("images"))
        val imdbId = json.optJSONObject("external_ids")?.optString("imdb_id")?.takeIf { it.isNotBlank() }
        val overview = json.optString("overview").takeIf { it.isNotBlank() }
        val rating = json.optDouble("vote_average", 0.0).takeIf { it > 0.0 }

        val genres = json.optJSONArray("genres")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() }
            }
        }

        val actors = json.optJSONObject("credits")?.optJSONArray("cast")?.let { arr ->
            (0 until minOf(arr.length(), 15)).mapNotNull { idx ->
                val actorObj = arr.optJSONObject(idx) ?: return@mapNotNull null
                val name = actorObj.optString("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val profilePath = actorObj.optString("profile_path").takeIf { it.isNotBlank() }
                val profileUrl = profilePath?.let { "https://image.tmdb.org/t/p/w500$it" }
                Actor(name = name, image = profileUrl)
            }
        }

        val trailerUrl = json.optJSONObject("videos")?.optJSONArray("results")?.let { arr ->
            var key: String? = null
            for (i in 0 until arr.length()) {
                val vid = arr.optJSONObject(i) ?: continue
                if (vid.optString("site").equals("YouTube", true) &&
                    vid.optString("type").equals("Trailer", true) &&
                    vid.optString("key").isNotBlank()
                ) {
                    key = vid.optString("key")
                    break
                }
            }
            if (key == null) {
                for (i in 0 until arr.length()) {
                    val vid = arr.optJSONObject(i) ?: continue
                    if (vid.optString("site").equals("YouTube", true) && vid.optString("key").isNotBlank()) {
                        key = vid.optString("key")
                        break
                    }
                }
            }
            key?.let { "https://www.youtube.com/watch?v=$it" }
        }

        return EnrichedTmdbData(
            tmdbId = resolvedId,
            imdbId = imdbId,
            logoUrl = logoUrl,
            backdropUrl = backdropUrl,
            posterUrl = posterUrl,
            overview = overview,
            rating = rating,
            genres = genres,
            actors = actors,
            trailerUrl = trailerUrl
        )
    }

    private fun normalizeSflixPoster(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        if (trimmed.startsWith("data:")) return null
        val clean = trimmed.substringBefore("?x-oss-process=").substringBefore("?")
        return when {
            clean.startsWith("http://") || clean.startsWith("https://") -> clean
            clean.startsWith("//") -> "https:$clean"
            clean.startsWith("/") -> "$sflixMain$clean"
            else -> "$sflixMain/$clean"
        }
    }

    private suspend fun fetchSflixDocument(url: String): Document? {
        return runCatching {
            val res = app.get(url, headers = sflixReqHeaders)
            if (res.code == 429 || res.text.contains("robot", true)) {
                delay(1000L)
                app.get(url, headers = sflixReqHeaders).document
            } else {
                res.document
            }
        }.getOrNull()
    }

    private fun extractSflixNuxtPosterMap(document: Document): Map<String, String> {
        val map = mutableMapOf<String, String>()
        val nuxtRaw = document.selectFirst("script#__NUXT_DATA__")?.data() ?: return map
        runCatching {
            val arr = JSONArray(nuxtRaw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                if (obj.has("detailPath") && obj.has("cover")) {
                    val pathIdx = obj.optInt("detailPath", -1)
                    val coverIdx = obj.optInt("cover", -1)
                    if (pathIdx >= 0 && coverIdx >= 0) {
                        val path = arr.optString(pathIdx)
                        val coverObj = arr.optJSONObject(coverIdx)
                        val urlIdx = coverObj?.optInt("url", -1) ?: -1
                        if (path.isNotEmpty() && urlIdx >= 0) {
                            val coverUrl = normalizeSflixPoster(arr.optString(urlIdx))
                            if (!coverUrl.isNullOrEmpty()) map[path] = coverUrl
                        }
                    }
                }
            }
        }
        return map
    }

    private fun Element.toSflixSearchResult(posterMap: Map<String, String> = emptyMap()): SearchResponse? {
        val rawHref = if (this.tagName() == "a") this.attr("href") else this.selectFirst("a")?.attr("href") ?: ""
        if (rawHref.isEmpty() || !rawHref.contains("/detail/")) return null

        val title = this.selectFirst("h3.text, .video-name h3, .video-name, h3")?.text()?.trim()?.ifEmpty {
            this.attr("title").removePrefix("go to ").removeSuffix(" detail page").trim()
        } ?: return null

        val detailSlug = rawHref.substringAfter("/detail/").substringBefore("?")
        val href = when {
            rawHref.startsWith("http") -> rawHref
            rawHref.startsWith("//") -> "https:$rawHref"
            rawHref.startsWith("/") -> "$sflixMain$rawHref"
            else -> "$sflixMain/$rawHref"
        }
        val img = this.selectFirst("img.banner, .video-item-cover img, img")
        val rawImgUrl = img?.let { it.attr("data-src").ifEmpty { it.attr("src") } }
        val poster = normalizeSflixPoster(rawImgUrl) ?: posterMap[detailSlug]

        return newMovieSearchResponse(title, href, TvType.TvSeries) {
            this.posterUrl = poster
            this.posterHeaders = sflixPosterHeaders
        }
    }

    private fun extractSflixItemsFromNuxt(document: Document): List<SearchResponse> {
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
                if (titleIdx < 0 || pathIdx < 0) continue

                val title = nuxtArr.optString(titleIdx).trim()
                val detailPath = nuxtArr.optString(pathIdx).trim()
                if (title.isEmpty() || detailPath.isEmpty() || title.contains("{movietitle}")) continue

                val subjectId = obj.optInt("subjectId", -1).takeIf { it >= 0 }?.let { nuxtArr.optString(it) } ?: ""
                var poster: String? = null
                val coverIdx = obj.optInt("cover", -1)
                if (coverIdx >= 0) {
                    val coverObj = nuxtArr.optJSONObject(coverIdx)
                    val urlIdx = coverObj?.optInt("url", -1) ?: -1
                    if (urlIdx >= 0) poster = normalizeSflixPoster(nuxtArr.optString(urlIdx))
                }

                val itemUrl = if (subjectId.isNotEmpty()) "$sflixMain/detail/$detailPath?id=$subjectId" else "$sflixMain/detail/$detailPath"
                if (seenUrls.add(itemUrl)) {
                    results.add(newMovieSearchResponse(title, itemUrl, TvType.TvSeries) {
                        this.posterUrl = poster
                        this.posterHeaders = sflixPosterHeaders
                    })
                }
            }
        }
        return results
    }

    override suspend fun getMainPage(
        page: Int,
        request: MainPageRequest
    ): HomePageResponse {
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
            val targetUrl = if (page <= 1) request.data else "${request.data}${if (request.data.contains("?")) "&" else "?"}page=$page"
            val document = fetchSflixDocument(targetUrl)
                ?: return newHomePageResponse(request.name, emptyList(), hasNext = false)
            val nuxtPosters = extractSflixNuxtPosterMap(document)

            if (request.data.trimEnd('/') == sflixMain) {
                val homeLists = document.select("section.comp-box").mapNotNull { section ->
                    val sectionTitle = section.selectFirst("h2.action-title")?.text()?.trim() ?: return@mapNotNull null
                    val items = section.select("a.video-item").mapNotNull { it.toSflixSearchResult(nuxtPosters) }.distinctBy { it.url }
                    if (items.isEmpty()) null else HomePageList(sectionTitle, items)
                }
                if (homeLists.isNotEmpty()) return newHomePageResponse(homeLists, hasNext = false)
            }

            var items = document.select("a.video-item, a[href*='/detail/']").mapNotNull { it.toSflixSearchResult(nuxtPosters) }.distinctBy { it.url }
            if (items.isEmpty()) items = extractSflixItemsFromNuxt(document)

            return newHomePageResponse(listOf(HomePageList(request.name, items)), hasNext = items.isNotEmpty())
        }

        val sep = if (request.data.contains("?")) "&" else "?"
        val url = "${request.data}${sep}page=$page"
        val res = app.get(url).parsedSafe<TmdbSearchResponse>()
        val isTv = request.data.contains("/tv")

        val items = res?.results.orEmpty().mapNotNull { item ->
            item.toSearchResponse(if (isTv) TvType.TvSeries else TvType.Movie)
        }

        return newHomePageResponse(request.name, items, hasNext = items.isNotEmpty())
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()

        val liveMatches = fetchIptvChannels(searchQuery = q, mode = "all")

        val encoded = urlEncode(q)
        val movieUrl = "$tmdbBase/search/movie?api_key=$tmdbApiKey&query=$encoded&include_adult=false"
        val tvUrl = "$tmdbBase/search/tv?api_key=$tmdbApiKey&query=$encoded&include_adult=false"

        val movies = app.get(movieUrl).parsedSafe<TmdbSearchResponse>()?.results.orEmpty()
            .mapNotNull { it.toSearchResponse(TvType.Movie) }
        val tvShows = app.get(tvUrl).parsedSafe<TmdbSearchResponse>()?.results.orEmpty()
            .mapNotNull { it.toSearchResponse(TvType.TvSeries) }

        val sflixMatches = runCatching {
            val doc = fetchSflixDocument("$sflixMain/search-result?keyword=$encoded")
            val posters = doc?.let { extractSflixNuxtPosterMap(it) }.orEmpty()
            doc?.select("a.video-item, a[href*='/detail/']")
                ?.mapNotNull { it.toSflixSearchResult(posters) }
                ?.distinctBy { it.url }
                .orEmpty()
        }.getOrDefault(emptyList())

        return liveMatches + sflixMatches + movies + tvShows
    }

    override suspend fun load(url: String): LoadResponse? {
        if (url.contains("flixtended://")) {
            val payload = StreamPayload.decode(url) ?: return null
            if (payload.mediaType == "live") {
                return newLiveStreamLoadResponse(payload.title, url, payload.encode()) {
                    posterUrl = payload.poster
                    plot = "Live TV Channel · ${payload.title}"
                }
            }
        }

        if (url.contains("sflix.film", ignoreCase = true)) {
            return loadSflixDetail(url)
        }

        val isTv = url.contains("/tv/")
        val detailsUrl = "$url?api_key=$tmdbApiKey&language=en-US"
        val details = app.get(detailsUrl).parsedSafe<TmdbItem>() ?: return null
        val tmdbId = details.id ?: return null

        val itemTitle = (details.title ?: details.name)?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val basePoster = details.posterPath?.takeIf { it.isNotBlank() }?.let { "$imgBase$it" }
        val dateStr = details.releaseDate ?: details.firstAirDate
        val year = dateStr?.take(4)?.toIntOrNull()

        val settings = FlixtendedSettingsStore.load()
        val enriched = if (settings.enableTmdbEnrichment) {
            runCatching {
                fetchEnrichedTmdbMetadata(
                    title = itemTitle,
                    year = year,
                    isMovie = !isTv,
                    explicitTmdbId = tmdbId
                )
            }.getOrNull()
        } else {
            null
        }

        val poster = basePoster ?: enriched?.posterUrl
        val backdrop = enriched?.backdropUrl ?: poster
        val plot = details.overview?.takeIf { it.isNotBlank() } ?: enriched?.overview

        val countries = details.productionCountries.orEmpty().mapNotNull {
            it.name?.takeIf { s -> s.isNotBlank() } ?: it.isoCountry
        }
        val genres = details.genres.orEmpty().mapNotNull { it.name?.takeIf { s -> s.isNotBlank() } }
            .ifEmpty { enriched?.genres.orEmpty() }
        val languages = details.spokenLanguages.orEmpty().mapNotNull {
            it.name?.takeIf { s -> s.isNotBlank() } ?: it.isoLang
        }

        return if (isTv) {
            val episodes = mutableListOf<Episode>()
            val validSeasons = details.seasons.orEmpty().filter { (it.seasonNumber ?: 0) > 0 }

            for (season in validSeasons) {
                val sNum = season.seasonNumber ?: continue
                val seasonUrl = "$url/season/$sNum?api_key=$tmdbApiKey&language=en-US"
                val seasonData = runCatching { app.get(seasonUrl).parsedSafe<TmdbSeasonDetails>() }.getOrNull()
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
                try {
                    logoUrl = enriched?.logoUrl
                } catch (_: Throwable) {
                }
                this.plot = plot
                this.year = year
                this.tags = genres
                enriched?.rating?.let { score = Score.from10(String.format(Locale.US, "%.1f", it)) }
                enriched?.actors?.takeIf { it.isNotEmpty() }?.let { addActors(it) }
                enriched?.trailerUrl?.let { addTrailer(it) }
                enriched?.imdbId?.let { addImdbId(it) }
                addTMDbId(tmdbId.toString())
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
                try {
                    logoUrl = enriched?.logoUrl
                } catch (_: Throwable) {
                }
                this.plot = plot
                this.year = year
                this.tags = genres
                enriched?.rating?.let { score = Score.from10(String.format(Locale.US, "%.1f", it)) }
                enriched?.actors?.takeIf { it.isNotEmpty() }?.let { addActors(it) }
                enriched?.trailerUrl?.let { addTrailer(it) }
                enriched?.imdbId?.let { addImdbId(it) }
                addTMDbId(tmdbId.toString())
            }
        }
    }

    private suspend fun lookupTmdbMatch(title: String, isTv: Boolean, year: Int?): Int {
        return runCatching {
            val endpoint = if (isTv) "tv" else "movie"
            val qUrl = "$tmdbBase/search/$endpoint?api_key=$tmdbApiKey&query=${urlEncode(title)}&include_adult=false"
            val results = app.get(qUrl).parsedSafe<TmdbSearchResponse>()?.results.orEmpty()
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
            if (bestScore >= 20.0) bestId else 0
        }.getOrDefault(0)
    }

    private suspend fun loadSflixDetail(url: String): LoadResponse? {
        val document = fetchSflixDocument(url) ?: return null
        val nuxtPosters = extractSflixNuxtPosterMap(document)

        var title = document.selectFirst("h1.content-title")?.text()?.trim()
            ?: document.selectFirst("h2.title")?.text()?.trim()
            ?: return null
        var poster = document.selectFirst("div.info-image img")?.let { normalizeSflixPoster(it.attr("data-src").ifEmpty { it.attr("src") }) }
            ?: normalizeSflixPoster(document.selectFirst("meta[property=og:image]")?.attr("content"))
        var description = document.selectFirst("p.content-desc")?.text()?.trim()
            ?: document.selectFirst("meta[property=og:description]")?.attr("content")
        var ratingStr = document.selectFirst("div.rate-num")?.text()?.let { Regex("""(\d+(\.\d+)?)""").find(it)?.groupValues?.get(1) }

        val labelTexts = document.select("div.content-label-desc > div").map { it.text().trim() }.filter { it.isNotEmpty() }
        var year = labelTexts.firstOrNull { it.matches(Regex("""\d{4}""")) }?.toIntOrNull()
        var genres = labelTexts.dropWhile { !it.matches(Regex("""\d{4}""")) }.drop(1).filter { it.length > 2 && it != "United States" && it != "United Kingdom" }

        val actors = document.select("section.top-cast-warp a.star-item").mapNotNull { star -> star.selectFirst(".star-name")?.text()?.trim() }.distinct()
        val recommendations = document.select("section.more-like-warp a.video-item").mapNotNull { it.toSflixSearchResult(nuxtPosters) }

        var subjectId = Regex("""[?&]id=(\d+)""").find(url)?.groupValues?.get(1) ?: ""
        var detailPath = url.substringAfter("/detail/").substringBefore("?")
        var subjectType = 1
        var trailerUrl: String? = null
        val dubServers = JSONArray()
        val seasonDefs = mutableListOf<Pair<Int, Int>>()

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
                    subjectObj.optInt("subjectId", -1).takeIf { it >= 0 }?.let {
                        val idVal = nuxtArr.optString(it)
                        if (idVal.isNotEmpty()) subjectId = idVal
                    }
                    subjectObj.optInt("subjectType", -1).takeIf { it >= 0 }?.let {
                        subjectType = nuxtArr.optInt(it, subjectType)
                    }
                    subjectObj.optInt("detailPath", -1).takeIf { it >= 0 }?.let {
                        val dp = nuxtArr.optString(it)
                        if (dp.isNotEmpty()) detailPath = dp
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
                            val lanName = dubObj.optInt("lanName", -1).takeIf { it >= 0 }?.let { nuxtArr.optString(it) } ?: "MULTI"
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
                        val maxEp = seObj.optInt("maxEp", -1).takeIf { it >= 0 }?.let { nuxtArr.optInt(it, 1) } ?: 1
                        if (subjectType == 2 || maxEp > 1 || seasonsArr.length() > 1) {
                            seasonDefs.add((if (seasonNum <= 0) 1 else seasonNum) to maxEp)
                        }
                    }
                }
            }
        }

        if (subjectId.isEmpty()) {
            val canonicalHref = document.selectFirst("link[rel=canonical]")?.attr("href") ?: ""
            subjectId = Regex("""[?&]id=(\d+)""").find(canonicalHref)?.groupValues?.get(1) ?: ""
        }

        val isSeries = subjectType == 2 || seasonDefs.isNotEmpty()
        val resolvedTmdbId = lookupTmdbMatch(title, isSeries, year)
        val dubsStr = dubServers.takeIf { it.length() > 0 }?.toString()

        return if (isSeries) {
            val episodes = mutableListOf<Episode>()
            val activeSeasons = if (seasonDefs.isNotEmpty()) seasonDefs else listOf(1 to 1)
            for ((sNum, maxEp) in activeSeasons) {
                for (ep in 1..maxEp.coerceAtLeast(1)) {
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
                        sflixDubsJson = dubsStr
                    ).encode()
                    episodes.add(newEpisode(payloadData) {
                        this.name = "Episode $ep"
                        this.season = sNum
                        this.episode = ep
                    })
                }
            }
            newTvSeriesLoadResponse(title, url, TvType.TvSeries, episodes) {
                this.posterUrl = poster
                this.posterHeaders = sflixPosterHeaders
                this.year = year
                this.plot = description
                this.tags = genres
                this.score = Score.from10(ratingStr)
                this.recommendations = recommendations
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
                sflixDubsJson = dubsStr
            ).encode()
            newMovieLoadResponse(title, url, TvType.Movie, moviePayloadData) {
                this.posterUrl = poster
                this.posterHeaders = sflixPosterHeaders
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
        val semaphore = Semaphore(settings.providersAtOnce.coerceAtLeast(1))
        val foundAny = AtomicBoolean(false)
        val startAllMs = System.currentTimeMillis()
        val firstLinkMs = AtomicLong(0L)
        val totalLinksCount = AtomicInteger(0)
        val workingSources = Collections.synchronizedSet(linkedSetOf<String>())
        val perSourceCount = ConcurrentHashMap<String, AtomicInteger>()

        fun makeProviderCallback(providerCounter: AtomicInteger): (ExtractorLink) -> Unit = { link ->
            if (FlixtendedSettingsStore.shouldEmitLink(link.name, link.url, link.quality, settings)) {
                val limit = settings.linksPerSource
                val curCount = perSourceCount
                    .getOrPut(link.source) { AtomicInteger(0) }
                    .incrementAndGet()
                if (limit == 0 || curCount <= limit) {
                    if (firstLinkMs.get() == 0L) {
                        firstLinkMs.compareAndSet(0L, System.currentTimeMillis() - startAllMs)
                    }
                    providerCounter.incrementAndGet()
                    totalLinksCount.incrementAndGet()
                    workingSources.add(link.source)
                    foundAny.set(true)
                    callback(link)
                }
            }
        }

        suspend fun runProvider(
            providerId: String,
            block: suspend ((ExtractorLink) -> Unit) -> Boolean
        ) {
            if (!FlixtendedSettingsStore.isProviderEnabled(providerId, settings)) return
            semaphore.withPermit {
                val t0 = System.currentTimeMillis()
                val counter = AtomicInteger(0)
                val pCallback = makeProviderCallback(counter)
                val timeoutMs = FlixtendedSettingsStore.getProviderTimeoutMs(providerId, settings)
                val ok = withTimeoutOrNull(timeoutMs) {
                    runCatching { block(pCallback) }.getOrDefault(false)
                } == true
                val emittedCount = counter.get()
                if (ok || emittedCount > 0) foundAny.set(true)
                FlixtendedSettingsStore.recordProviderRun(
                    providerId = providerId,
                    linksFound = emittedCount,
                    elapsedMs = System.currentTimeMillis() - t0
                )
            }
        }

        coroutineScope {
            launch {
                runProvider("scraper") { cb ->
                    resolveScraperApi(payload, subtitleCallback, cb)
                }
            }
            launch {
                runProvider("anivortex") { cb ->
                    resolveAniVortex(payload, subtitleCallback, cb)
                }
            }
            launch {
                runProvider("castle") { cb ->
                    resolveCastle(payload, subtitleCallback, cb)
                }
            }
            launch {
                runProvider("netmirror") { cb ->
                    resolveNetMirror(payload, subtitleCallback, cb)
                }
            }
            launch {
                runProvider("mxplayer") { cb ->
                    resolveMxPlayer(payload, cb)
                }
            }
            launch {
                runProvider("dramacool") { cb ->
                    resolveDramacool(payload, subtitleCallback, cb)
                }
            }
            launch {
                runProvider("vixsrc") { cb ->
                    resolveVixSrc(payload, subtitleCallback, cb)
                }
            }
            launch {
                runProvider("rkmovies") { cb ->
                    resolveRKMoviesByTitle(payload, subtitleCallback, cb)
                }
            }
            launch {
                runProvider("sflix_api") { cb ->
                    resolveSflixByTitle(payload, subtitleCallback, cb)
                }
            }
            launch {
                runProvider("sflix_direct") { cb ->
                    resolveSflixDirect(payload, subtitleCallback, cb)
                }
            }
            launch {
                runProvider("prmovies") { cb ->
                    resolvePrmoviesByTitle(payload, subtitleCallback, cb)
                }
            }
            launch {
                runProvider("india4movies") { cb ->
                    resolveSiteByTitle(
                        sourceLabel = "India4Movies",
                        domains = listOf("https://india4movies.com", "https://india4movies.in", "https://india4movies.lol"),
                        payload = payload,
                        subtitleCallback = subtitleCallback,
                        callback = cb
                    )
                }
            }
            launch {
                runProvider("olamovies") { cb ->
                    resolveSiteByTitle(
                        sourceLabel = "Olamovies",
                        domains = listOf("https://olamovies.mov", "https://olamovies.ws", "https://olamovies.icu"),
                        payload = payload,
                        subtitleCallback = subtitleCallback,
                        callback = cb
                    )
                }
            }
            launch {
                runProvider("kmmovies") { cb ->
                    resolveSiteByTitle(
                        sourceLabel = "KMMovies",
                        domains = listOf("https://kmmovies.icu", "https://kmmovies.in", "https://kmmovies.lol"),
                        payload = payload,
                        subtitleCallback = subtitleCallback,
                        callback = cb
                    )
                }
            }
            launch {
                runProvider("skymovieshd") { cb ->
                    resolveSiteByTitle(
                        sourceLabel = "SkymoviesHD",
                        domains = listOf("https://skymovieshd.mov", "https://skymovieshd.icu", "https://skymovieshd.in"),
                        payload = payload,
                        subtitleCallback = subtitleCallback,
                        callback = cb
                    )
                }
            }
            if (payload.mediaType == "movie") {
                launch {
                    runProvider("youtube") { cb ->
                        resolveYouTube(payload, subtitleCallback, cb)
                    }
                }
            }
            launch {
                withTimeoutOrNull(10_000L) {
                    fetchScraperSubtitles(payload, subtitleCallback)
                }
            }
        }

        FlixtendedSettingsStore.recordRecentSearch(
            FlixtendedRecentSearch(
                title = payload.title,
                mediaType = payload.mediaType,
                firstLinkMs = firstLinkMs.get(),
                totalLinks = totalLinksCount.get(),
                sources = synchronized(workingSources) { workingSources.toList() }
            )
        )

        return foundAny.get()
    }

    private suspend fun resolveSflixDirect(
        payload: StreamPayload,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            val doc = fetchSflixDocument("$sflixMain/search-result?keyword=${urlEncode(payload.title)}") ?: return false
            val best = doc.select("a.video-item, a[href*='/detail/']")
                .mapNotNull { el ->
                    val href = el.attr("href").trim()
                    if (!href.contains("/detail/")) return@mapNotNull null
                    val t = el.selectFirst("h3.text, .video-name h3, .video-name, h3")?.text()?.trim()
                        .orEmpty()
                    if (t.isBlank()) return@mapNotNull null
                    val full = if (href.startsWith("http")) href else "$sflixMain${if (href.startsWith("/")) "" else "/"}$href"
                    Triple(t, full, matchTitleScore(payload.title, t))
                }
                .filter { it.third >= 20.0 }
                .maxByOrNull { it.third }
                ?: return false

            val detailDoc = fetchSflixDocument(best.second) ?: return false
            var found = false
            detailDoc.select("iframe[src], a[href*='m3u8'], a[href*='mp4']").forEach { el ->
                val raw = el.attr("src").ifBlank { el.attr("href") }.trim()
                val fixed = resolveAbsoluteHttpUrl(raw, best.second) ?: return@forEach
                if (fixed.contains(".m3u8", true) || fixed.contains(".mp4", true)) {
                    if (emitLink(
                            callback = callback,
                            sourceName = "Sflix",
                            streamName = shortServerTitle("Sflix", "MULTI", "720p"),
                            url = fixed,
                            isM3u8 = fixed.contains(".m3u8", true),
                            headers = sflixReqHeaders,
                            quality = Qualities.P720.value
                        )
                    ) {
                        found = true
                    }
                } else if (!fixed.contains("sflix.film", true)) {
                    runCatching {
                        loadExtractor(fixed, best.second, subtitleCallback, callback)
                        found = true
                    }
                }
            }
            found
        } catch (_: Throwable) {
            false
        }
    }

    private suspend fun resolveSiteByTitle(
        sourceLabel: String,
        domains: List<String>,
        payload: StreamPayload,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val encoded = urlEncode(payload.title.trim())
        var itemDoc: Document? = null
        var itemUrl: String? = null

        for (base in domains) {
            val searchDoc = runCatching {
                app.get("$base/?s=$encoded", headers = prHeaders, interceptor = flixCfKiller).document
            }.getOrNull() ?: continue

            val candidates = searchDoc.select("article a[href], .ml-item a[href], .result-item a[href], h2 a[href], h3 a[href], a[href]")
                .mapNotNull { a ->
                    val href = resolveAbsoluteHttpUrl(a.attr("href"), base) ?: return@mapNotNull null
                    if (href == "$base/" || href.contains("/category/") || href.contains("/tag/") || href.contains("/page/")) {
                        return@mapNotNull null
                    }
                    val t = a.attr("title").ifBlank {
                        a.attr("oldtitle").ifBlank {
                            a.parent()?.selectFirst("h2, h3, .mli-info h2")?.text().orEmpty().ifBlank { a.text() }
                        }
                    }.trim()
                    if (t.length < 2) return@mapNotNull null
                    var sc = matchTitleScore(payload.title, t)
                    if (payload.releaseYear != null && t.contains(payload.releaseYear.toString())) sc += 15.0
                    Triple(t, href, sc)
                }
                .filter { it.third >= 20.0 }
                .sortedByDescending { it.third }

            val best = candidates.firstOrNull() ?: continue
            val fetched = runCatching {
                app.get(best.second, referer = "$base/", headers = prHeaders, interceptor = flixCfKiller).document
            }.getOrNull()
            if (fetched != null) {
                itemDoc = fetched
                itemUrl = best.second
                break
            }
        }

        val doc = itemDoc ?: return false
        val refUrl = itemUrl ?: domains.first()
        var found = false
        val seen = mutableSetOf<String>()

        doc.select("a[href]").forEach { a ->
            val href = resolveAbsoluteHttpUrl(a.attr("href"), refUrl) ?: return@forEach
            if (!seen.add(href)) return@forEach
            val lower = href.lowercase(Locale.ROOT)
            val txt = a.text().trim()

            when {
                lower.contains("hubcloud") || lower.contains("gamerxyt") || lower.contains("gdflix") ||
                    lower.contains("gdlink") || lower.contains("multicloud") || lower.contains("dlinstant") ||
                    lower.contains("howblogs") || lower.contains("kmcloud") || lower.contains("skydrop") ||
                    lower.contains("send.now") || lower.contains("vikingfile") || lower.contains("gofile") ||
                    lower.contains("buzzheavier") || lower.contains("bzzhr") || lower.contains("pixeldrain") ||
                    lower.contains("streamtape") || lower.contains("voe.") || lower.contains("filemoon") ||
                    lower.contains("streamwish") || lower.contains("megacloud") || lower.contains("vidmoly") -> {
                    runCatching {
                        loadExtractor(href, refUrl, subtitleCallback, callback)
                        found = true
                    }
                }
                lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.contains(".m3u8") -> {
                    val qLabel = normalizeQualityLabel("$txt $href")
                    if (emitLink(
                            callback = callback,
                            sourceName = sourceLabel,
                            streamName = shortServerTitle(sourceLabel, "HI", qLabel),
                            url = href,
                            isM3u8 = lower.contains(".m3u8"),
                            headers = mapOf("Referer" to refUrl, "User-Agent" to prUa),
                            quality = parseQuality(qLabel)
                        )
                    ) {
                        found = true
                    }
                }
            }
        }

        doc.select("iframe[src]").forEach { ifr ->
            val src = resolveAbsoluteHttpUrl(ifr.attr("src"), refUrl) ?: return@forEach
            if (!seen.add(src)) return@forEach
            runCatching {
                loadExtractor(src, refUrl, subtitleCallback, callback)
                found = true
            }
        }

        return found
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
        if (url.isBlank()) return false
        val settings = FlixtendedSettingsStore.load()
        val isHls = isM3u8 || url.contains(".m3u8", ignoreCase = true)
        val resolvedQuality = if (
            quality == Qualities.Unknown.value &&
            isHls &&
            settings.detectUnknownHlsQuality &&
            Regex("""(2160|4k|1080|720|480|360)""", RegexOption.IGNORE_CASE).containsMatchIn("$streamName $url")
        ) {
            parseQuality("$streamName $url")
        } else {
            quality
        }

        if (!sourceName.equals("Live", ignoreCase = true) &&
            !FlixtendedSettingsStore.shouldEmitLink(streamName, url, resolvedQuality, settings)
        ) {
            return false
        }

        val linkType = when {
            isDash || url.contains(".mpd", ignoreCase = true) -> ExtractorLinkType.DASH
            isHls -> ExtractorLinkType.M3U8
            else -> ExtractorLinkType.VIDEO
        }
        callback.invoke(
            newExtractorLink(
                source = sourceName,
                name = streamName,
                url = url,
                type = linkType
            ) {
                this.referer = headers["Referer"] ?: headers["referer"] ?: mainUrl
                this.headers = headers
                this.quality = resolvedQuality
            }
        )
        return true
    }

    private fun shortServerTitle(server: String, rawLang: String? = null, rawQuality: String? = null): String {
        val langTag = shortLangTag(rawLang)
        val qTag = normalizeQualityLabel(rawQuality)
        return FlixtendedSettingsStore.formatLinkName(
            sourceName = server.trim(),
            langTag = langTag,
            qualityLabel = qTag
        )
    }

    private fun shortLangTag(raw: String?): String {
        val v = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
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
            v.length <= 4 -> v.uppercase(Locale.ROOT)
            else -> v.take(3).uppercase(Locale.ROOT)
        }
    }

    private fun normalizeQualityLabel(raw: String?): String {
        val clean = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return when {
            clean.contains("2160") || clean.contains("2021") || clean.contains("4k") || clean.contains("uhd") -> "2160p"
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
        if (bestScore < 20.0) return false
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
        val se = if (payload.mediaType == "tv") (payload.season ?: 1) else 0
        val ep = if (payload.mediaType == "tv") (payload.episode ?: 1) else 0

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
            val token = resp.headers["x-user"]?.let { runCatching { JSONObject(it).optString("token") }.getOrNull() }
            if (!token.isNullOrBlank()) {
                sflixBearerToken = token
                token
            } else {
                sflixBearerToken ?: ""
            }
        } catch (_: Exception) {
            sflixBearerToken ?: ""
        }
    }

    private suspend fun resolveSflixByTitle(
        payload: StreamPayload,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val webDomains = listOf(
            "https://sflix.film",
            "https://h5-api.aoneroom.com",
            "https://movie-box.co",
            "https://123moviesfree.club"
        )

        data class SflixServer(val label: String, val id: String, val path: String)
        val servers = mutableListOf<SflixServer>()

        var subjectId = payload.sflixSubjectId.orEmpty()
        var detailPath = payload.sflixDetailPath.orEmpty()

        if (!payload.sflixDubsJson.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(payload.sflixDubsJson)
                for (i in 0 until arr.length()) {
                    val d = arr.optJSONObject(i) ?: continue
                    val dId = d.optString("id")
                    val dPath = d.optString("path").ifEmpty { detailPath }
                    val dName = d.optString("name").ifEmpty { "MULTI" }
                    if (dId.isNotEmpty() && servers.none { it.id == dId }) {
                        servers.add(SflixServer(dName, dId, dPath))
                    }
                }
            }
        }

        if (subjectId.isEmpty() || detailPath.isEmpty()) {
            val searchUrl = "$sflixMain/search-result?keyword=${urlEncode(payload.title)}"
            val searchDoc = fetchSflixDocument(searchUrl) ?: return false

            data class SflixHit(val title: String, val url: String, val subjectId: String, val detailPath: String)
            val hits = mutableListOf<SflixHit>()

            for (a in searchDoc.select("a.video-item, a[href*='/detail/']")) {
                val rawHref = a.attr("href")
                if (rawHref.isBlank() || !rawHref.contains("/detail/")) continue
                val t = a.selectFirst("h3.text, .video-name h3, .video-name, h3")?.text()?.trim()
                    ?.ifEmpty { a.attr("title").removePrefix("go to ").removeSuffix(" detail page").trim() }
                    .orEmpty()
                if (t.isBlank()) continue
                val fullUrl = if (rawHref.startsWith("http")) rawHref else "$sflixMain${if (rawHref.startsWith("/")) "" else "/"}$rawHref"
                val dp = rawHref.substringAfter("/detail/").substringBefore("?")
                val sid = Regex("""[?&]id=(\d+)""").find(rawHref)?.groupValues?.get(1).orEmpty()
                hits.add(SflixHit(t, fullUrl, sid, dp))
            }

            if (hits.isEmpty()) {
                val nuxtRaw = searchDoc.selectFirst("script#__NUXT_DATA__")?.data()
                if (!nuxtRaw.isNullOrEmpty()) {
                    runCatching {
                        val arr = JSONArray(nuxtRaw)
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            if (!obj.has("title") || !obj.has("detailPath")) continue
                            val tIdx = obj.optInt("title", -1)
                            val pIdx = obj.optInt("detailPath", -1)
                            if (tIdx < 0 || pIdx < 0) continue
                            val t = arr.optString(tIdx).trim()
                            val dp = arr.optString(pIdx).trim()
                            if (t.isBlank() || dp.isBlank() || t.contains("{movietitle}")) continue
                            val sid = obj.optInt("subjectId", -1).takeIf { it >= 0 }?.let { arr.optString(it) }.orEmpty()
                            val u = if (sid.isNotEmpty()) "$sflixMain/detail/$dp?id=$sid" else "$sflixMain/detail/$dp"
                            hits.add(SflixHit(t, u, sid, dp))
                        }
                    }
                }
            }

            val bestHit = hits.maxByOrNull { matchTitleScore(payload.title, it.title) } ?: return false
            if (matchTitleScore(payload.title, bestHit.title) < 20.0) return false

            val detailDoc = fetchSflixDocument(bestHit.url) ?: return false
            subjectId = bestHit.subjectId
            detailPath = bestHit.detailPath

            val nuxtRaw = detailDoc.selectFirst("script#__NUXT_DATA__")?.data()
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
                                val lanName = dubObj.optInt("lanName", -1).takeIf { it >= 0 }?.let { nuxtArr.optString(it) } ?: "MULTI"
                                val dubPath = dubObj.optInt("detailPath", -1).takeIf { it >= 0 }?.let { nuxtArr.optString(it) } ?: detailPath
                                servers.add(SflixServer(lanName, dubId, dubPath))
                            }
                        }
                    }
                }
            }
        }

        if (subjectId.isNotEmpty() && servers.none { it.id == subjectId }) {
            servers.add(0, SflixServer("EN", subjectId, detailPath))
        }
        if (servers.isEmpty()) return false

        val isSeries = payload.mediaType == "tv"
        val season = if (isSeries) (payload.season ?: 1).coerceAtLeast(1) else 0
        val episode = if (isSeries) (payload.episode ?: 1).coerceAtLeast(1) else 0

        var anyFound = false
        val emittedUrls = mutableSetOf<String>()

        for (srv in servers) {
            for (domain in webDomains) {
                try {
                    val playUrl = "$domain/wefeed-h5api-bff/subject/play?subjectId=${srv.id}" +
                        "&se=$season&ep=$episode&detailPath=${srv.path}" +
                        "&streamSignType=1&supportCodecs%5Bhevc%5D=1&supportCodecs%5Bh264%5D=1"
                    val referer = "$sflixPlayerDomain/spa/videoPlayPage/movies/${srv.path}?id=${srv.id}&type=/movie/detail&lang=en"
                    val webHeaders = mapOf(
                        "User-Agent" to sflixWebUa,
                        "Referer" to referer,
                        "Origin" to sflixPlayerDomain,
                        "Accept" to "application/json",
                        "Cookie" to sflixUserCookies,
                        "x-client-info" to """{"timezone":"Asia/Calcutta"}""",
                        "x-request-lang" to "en",
                        "x-vip-restrict" to "0",
                        "x-no-high-risk-restrict" to "0"
                    )

                    val resp = app.get(playUrl, headers = webHeaders)
                    if (resp.code != 200) continue
                    val dataNode = mapper.readTree(resp.text).get("data") ?: continue

                    suspend fun emitSflixItem(item: JsonNode, kind: String) {
                        val streamUrl = item.get("url")?.asText()?.takeUnless { it.isBlank() } ?: return
                        if (!emittedUrls.add(streamUrl)) return

                        val signCookie = item.get("signCookie")?.asText()?.takeUnless { it.isBlank() }
                        val signHeaderKey = item.get("signHeaderKey")?.asText()?.takeUnless { it.isBlank() } ?: "X-MB-Token"
                        val resolutions = item.get("resolutions")?.asText().orEmpty()
                        val streamId = item.get("id")?.asText() ?: srv.id

                        val isDash = kind == "DASH" || streamUrl.contains(".mpd", true)
                        val isHls = kind == "HLS" || streamUrl.contains(".m3u8", true)
                        val maxRes = resolutions.split(",").mapNotNull { it.trim().toIntOrNull() }.maxOrNull() ?: 720
                        val qLabel = normalizeQualityLabel("${maxRes}p")

                        val streamHeaders = mutableMapOf(
                            "Origin" to sflixPlayerDomain,
                            "Referer" to "$sflixPlayerDomain/",
                            "User-Agent" to sflixWebUa,
                            "Accept" to "*/*"
                        )
                        if (signCookie != null) {
                            streamHeaders[signHeaderKey] = signCookie
                            streamHeaders["Cookie"] = signCookie
                        }

                        if (emitLink(
                                callback = callback,
                                sourceName = "Flixtended",
                                streamName = shortServerTitle("Flixtended", srv.label, qLabel),
                                url = streamUrl,
                                isM3u8 = isHls,
                                isDash = isDash,
                                headers = streamHeaders,
                                quality = parseQuality(qLabel)
                            )
                        ) {
                            anyFound = true
                        }

                        loadSflixCaptions(streamId, srv.label, srv.id, subtitleCallback)
                    }

                    dataNode.get("dash")?.takeIf { it.isArray }?.forEach { emitSflixItem(it, "DASH") }
                    dataNode.get("hls")?.takeIf { it.isArray }?.forEach { emitSflixItem(it, "HLS") }
                    dataNode.get("streams")?.takeIf { it.isArray }?.forEach { emitSflixItem(it, "MP4") }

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
        if (bestScore < 20.0) return false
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
                sourceName = "PR",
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
                sourceName = "PR",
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

    // =================================================================
    // Direct 7: AniVortex Signed API Resolver
    // =================================================================
    private suspend fun resolveAniVortex(
        payload: StreamPayload,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        return try {
            if (!FlixAniVortexAuth.ensureRegistered()) return false

            var titleId = payload.anivortexTitleId ?: 0
            if (titleId <= 0) {
                val searchUrl = "$anivortexBaseUrl/api/v1/search?q=${urlEncode(payload.title)}"
                val searchResp = FlixAniVortexAuth.apiGet(searchUrl)
                val items = JSONObject(searchResp.text).optJSONArray("items") ?: return false
                var bestId = 0
                var bestScore = 0.0
                for (i in 0 until items.length()) {
                    val it = items.optJSONObject(i) ?: continue
                    val candTitle = it.optString("title", "").trim()
                    if (candTitle.isBlank()) continue
                    var score = matchTitleScore(payload.title, candTitle)
                    val cYear = it.optInt("releaseYear", -1).takeIf { y -> y > 0 }
                    if (payload.releaseYear != null && cYear != null && payload.releaseYear == cYear) score += 15.0
                    if (score > bestScore) {
                        bestScore = score
                        bestId = it.optInt("id", 0)
                    }
                }
                if (bestScore < 20.0 || bestId <= 0) return false
                titleId = bestId
            }

            var episodeId = payload.anivortexEpisodeId
            if (payload.mediaType == "tv" && episodeId == null) {
                val targetSeason = payload.season ?: 1
                val targetEp = payload.episode ?: 1
                val watchUrl = "$anivortexBaseUrl/api/v1/titles/$titleId/watch?include_adult=false"
                val watchJson = JSONObject(FlixAniVortexAuth.apiGet(watchUrl).text)
                val seasons = watchJson.optJSONArray("seasons")
                if (seasons != null) {
                    for (s in 0 until seasons.length()) {
                        val sObj = seasons.optJSONObject(s) ?: continue
                        val sNum = sObj.optInt("seasonNumber", -1)
                        val sId = sObj.optInt("id", 0)
                        if (sId > 0 && (sNum == targetSeason || seasons.length() == 1)) {
                            val epUrl = "$anivortexBaseUrl/api/v1/seasons/$sId/episodes?include_adult=false"
                            val epJson = JSONObject(FlixAniVortexAuth.apiGet(epUrl).text)
                            val eps = epJson.optJSONArray("episodes")
                            if (eps != null) {
                                for (e in 0 until eps.length()) {
                                    val eObj = eps.optJSONObject(e) ?: continue
                                    if (eObj.optInt("episodeNumber", -1) == targetEp) {
                                        episodeId = eObj.optInt("id", 0).takeIf { it > 0 }
                                        break
                                    }
                                }
                            }
                            if (episodeId != null) break
                        }
                    }
                }
            }

            val queryParts = mutableListOf("include_adult=false")
            if (payload.mediaType == "tv" && episodeId != null && episodeId > 0) {
                queryParts.add("episode_id=$episodeId")
            }
            val playbackUrl = "$anivortexBaseUrl/api/v1/titles/$titleId/playback?${queryParts.joinToString("&")}"
            val playbackResp = FlixAniVortexAuth.apiGet(playbackUrl)
            val playbackJson = JSONObject(playbackResp.text)
            val serverObj = playbackJson.optJSONObject("server") ?: return false
            val serverName = serverObj.optString("name", "AniVortex").ifBlank { "AniVortex" }

            var emitted = false
            val seenUrls = mutableSetOf<String>()

            val langs = serverObj.optJSONArray("languages")
            if (langs != null) {
                for (l in 0 until langs.length()) {
                    val langObj = langs.optJSONObject(l) ?: continue
                    val langLabel = langObj.optString("name", "").ifBlank { langObj.optString("code", "MULTI") }

                    val qualities = langObj.optJSONObject("playback")?.optJSONArray("qualities")
                    if (qualities != null) {
                        for (q in 0 until qualities.length()) {
                            val st = qualities.optJSONObject(q) ?: continue
                            val sUrl = st.optString("url", "").trim()
                            if (sUrl.isBlank() || !seenUrls.add(sUrl)) continue
                            val qLabel = normalizeQualityLabel(st.optString("quality", "720p"))
                            val hMap = mutableMapOf<String, String>()
                            st.optJSONObject("headers")?.let { ho ->
                                val keys = ho.keys()
                                while (keys.hasNext()) {
                                    val k = keys.next()
                                    val v = ho.optString(k, "")
                                    if (v.isNotBlank()) hMap[k] = v
                                }
                            }
                            if (emitLink(
                                    callback = callback,
                                    sourceName = serverName,
                                    streamName = shortServerTitle(serverName, langLabel, qLabel),
                                    url = sUrl,
                                    isM3u8 = sUrl.contains(".m3u8", ignoreCase = true),
                                    headers = hMap,
                                    quality = parseQuality(qLabel)
                                )
                            ) {
                                emitted = true
                            }
                        }
                    }

                    val downloads = langObj.optJSONArray("downloadOptions")
                    if (downloads != null) {
                        for (d in 0 until downloads.length()) {
                            val dl = downloads.optJSONObject(d) ?: continue
                            val dUrl = dl.optString("url", "").trim()
                            if (dUrl.isBlank() || !seenUrls.add(dUrl)) continue
                            val qLabel = normalizeQualityLabel(dl.optString("quality", "720p"))
                            val hMap = mutableMapOf<String, String>()
                            dl.optJSONObject("headers")?.let { ho ->
                                val keys = ho.keys()
                                while (keys.hasNext()) {
                                    val k = keys.next()
                                    val v = ho.optString(k, "")
                                    if (v.isNotBlank()) hMap[k] = v
                                }
                            }
                            if (emitLink(
                                    callback = callback,
                                    sourceName = serverName,
                                    streamName = shortServerTitle(serverName, langLabel, qLabel),
                                    url = dUrl,
                                    isM3u8 = dUrl.contains(".m3u8", ignoreCase = true),
                                    headers = hMap,
                                    quality = parseQuality(qLabel)
                                )
                            ) {
                                emitted = true
                            }
                        }
                    }
                }
            }

            val subs = serverObj.optJSONArray("subtitles")
            if (subs != null) {
                for (s in 0 until subs.length()) {
                    val subObj = subs.optJSONObject(s) ?: continue
                    val subUrl = subObj.optString("url", "").trim()
                    if (subUrl.isBlank()) continue
                    val label = subObj.optString("label", "").ifBlank { subObj.optString("language", "Subtitle") }
                    subtitleCallback.invoke(newSubtitleFile(label, subUrl))
                }
            }

            emitted
        } catch (_: Throwable) {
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
            runCatching {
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

            val scraperEmbeds = runCatching {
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

            runCatching {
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
            runCatching {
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
                unwrapCastle(app.get(url, headers = headers).text, secKey)
            } catch (_: Exception) {
                null
            }
        }

        suspend fun castlePost(url: String, body: JSONObject): JSONObject? {
            return try {
                val postHeaders = headers + mapOf("Content-Type" to "application/json; charset=utf-8")
                unwrapCastle(app.post(url, headers = postHeaders, json = body.toString()).text, secKey)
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

        val targetEpUrl: String = if (payload.mediaType == "tv" && payload.episode != null) {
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
            clean.contains("2160") || clean.contains("2021") || clean.contains("4k") -> Qualities.P2160.value
            clean.contains("1080") -> Qualities.P1080.value
            clean.contains("720") -> Qualities.P720.value
            clean.contains("480") -> Qualities.P480.value
            else -> Qualities.P720.value
        }
    }

    private fun urlEncode(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())
}
