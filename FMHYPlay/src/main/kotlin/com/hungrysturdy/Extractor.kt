package com.hungrysturdy

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.WebViewResolver
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URI

class FMHYStreamExtractor : ExtractorApi() {
    override val name = "FMHYPlay"
    override val mainUrl = "https://bingr.one"
    override val requiresReferer = false

    companion object {
        // Aapke sites.json ke rows aur languages ke sabhi main streaming domains
        val SUPPORTED_DOMAINS = setOf(
            // --- Movies & TV Stream Aggregators / Multi-Server / P-Stream ---
            "bingr.one", "bingr.st",
            "popcornmovies.st", "bingebox.ac",
            "atlantic.bz", "fprime.at",
            "shuttletv.pk", "shuttletv.me",
            "sweetfox.st", "sweetfox.app", "111flix.net",
            "flystream.net", "flystream.pk",
            "cinelite.xyz",
            "vivarium.st", "vivarium.cx",
            "arrowtv.net", "arrowtv.st", "cinezo.st", "flikhub.net",
            "cinejoy.pk",
            "movy.sx", "racz.to",
            "vumeto.live",
            "7movies.ws", "7movies.ac", "7shows.st",
            "catflix.mov",
            "rivestream.app", "rivestream.st", "rivestream.pro", "rivestream.cz",
            "watch.corsflix.net", "watch.corsflix.dpdns.org",
            "meowtv.ru", "flickystream.mov",
            "flixer.gd", "flixer.cx", "hexa.su",
            "ghostflix.st", "redflix.st", "redflix.ac",
            "dulo.mov",
            "spacedom.live",
            "bingebang.sx",
            "chillflix.lol", "toflix.co", "vuflix.co",
            "way2movies.vip", "way2movies.live",
            "moanatv.live", "lfmx.app",
            "reelix.ac", "coreflix.tv",
            "basement.rest",
            "aether.st", "aether.cx", "aether.ist",
            "cno.to", "beta.cno.to", "fli.cx",
            "nepu.io", "nepu.is", "nepu.app",
            "lemovie.site",
            "pressplayz.top",
            "arc018.stream",
            "1waves.gd", "1flex.org", "1tube.org",
            "anicine.live",
            "primeshows.org", "netshows.xyz", "youshows.org",
            "zetmoon.live",
            "fireflix4.pages.dev",
            "lightflix.app", "afterdusk.app",
            "m-zone.cc", "m-zone.org",
            "thugtv.st",
            "sleepy.lat",
            "reeflix.st",
            "movienig.ht",
            "koddo.to",
            "moviebite.org",
            "svstream.cc", "nomorflix.cc", "diostream.cc",
            "moonflix.website",
            "cinema.army",
            "taroflix.net", "cinetaro.to",
            "zenox.lol",
            "nexa.mov",
            "4movie.in",
            "freekz.to", "zxcstream.com",
            "watched.cx",
            "rivo.st",
            "greyboxtv.duckdns.org",
            "bowdtv.com",
            "cinemaos.live", "cinemaos.tech", "cinemaos.me", "cinemaos.in",
            "stellar.rip",
            "kaizoku.site",
            "driftly.live",
            "plyx.cc",
            "vaultplayer.co.uk",
            "vidplay.to",
            "pflix.net",
            "tonitrus.online",
            "hivex.stream",
            "willowmovies.com",
            "web.nxsha.app",
            "cineruv.website",
            "cinebros.net",
            "3eyedraven.watch",
            "mapple.fun",
            "movienerds.site", "vidflix.live", "movieplex.online",
            "smashystream.xyz",
            "novahd.cc",
            "zoryva.me",
            "framextv.cc",
            "netplayz.icu", "cinelove.live",
            "kofi.mov",
            "screenscape.me",
            "youplex.site",
            "allaboutmovies.pages.dev",
            "kdesa.stream", "kdesa.app",
            "cinefork.net",
            "fmfau.com",
            "streamwatch.online", "pstream.site",
            "streamingunity.day", "streamingunity.fun",
            "showbox.media",
            "flixtrz.com",
            "abibli.com",
            "ridomovie.to",
            "filmo.to",
            "play4u.org",
            "onionplay.ae",
            "azmovies.to",
            "m4uhd.vip",
            "fsharetv.co",
            "levidia.ch", "supernova.to", "ww1.goojara.to",
            "subsl.top",
            "primewire.mov", "primewire.zip", "primewire.pw",
            "ww1.yesmovies.ag",
            "hollymoviehd.cc", "yeshd.net", "novamovie.net", "nmovies.cc",
            "q62flix.ws",
            "movieboxonline.net", "officialmoviebox.com", "m2box.org",
            "lookmovie2.to", "lookmovie2.la",
            "tonkacine.watch",
            "aurorascreen.mov", "aurorascreen.org",
            "vidbox.wtf", "cinehd.vc",
            "candlestream.xyz",
            "hydrahd.gd", "hydrahd.com",
            "hdtoday.com.tr",
            "cineshine.org",
            "watch.cinewave.qzz.io",
            "aloso.vercel.app",
            "comvie.lol",
            "youflex.top",
            "heartivewatch.pages.dev",
            "flyflix.app",
            "watchseries.bar", "watchseries.show",
            "flixvo.pro", "flixvo.fun",
            "bingeflix.tv",
            "streamex.hn", "streamex.ws",
            "cine-nest-nine.vercel.app",
            "pawflix.foo.ng",
            "cinebytv.com",
            "milkbox.fyi",
            "fishystream-app.pages.dev",
            "meowly.qzz.io",
            "tvids.to", "tvids.net", "tvids.me",
            "moviestowatch.top",
            "watchorbit.me",
            "moviepire.ru", "phland.org",
            "ev01.ws",
            "warflix.im",
            "flixfusion.cyou",

            // --- Anime & Cartoons ---
            "wco.tv", "wcostream.tv", "wcoforever.net", "wcoflix.tv",
            "animepahe.pw", "kotoplay.to", "animesuge.cz",
            "reanime.cz", "reanime.wtf", "anidream.to",
            "miruro.cx", "anivault.tv",
            "gotaku.to", "gotaku.ch", "gotaku.li",
            "mkissa.to", "allmanga.to",
            "anipm.pk", "ani.nz", "ani.vg", "anipm.tv", "ani.pm",
            "animex.one", "anilight.live", "nekowatch.xyz", "anidap.lol",
            "anixo.live", "anixo.cfd", "anistream.one", "weebtube.cc",
            "justanime.to", "kaa.lt", "anime.nexus", "zanix.tr",
            "kuroko.cc", "anv.to", "animey.to", "aniwaves.tv", "hianimes.ru",
            "anizone.to", "lunarx.to", "anisnatch.cz", "anisnatch.site",
            "anime.uniquestream.net", "anigato.lol", "meguanime.com",
            "banime.top", "yumezone.live", "anichan.to", "animotvslash.org",
            "itasha.live", "yenime.net", "animetvplus.xyz", "2dhive.com",
            "anikura.club", "animeparadise.moe", "anify.to", "tsukuyomi.tv",
            "kyren.moe", "watchanimez.me", "shonen.to", "aniclover.cc",
            "animedex.fun", "enma.lol", "anikage.cc", "pahenime.com",
            "animeonsen.xyz", "yomi.to", "anihq.cc", "kototv.to",
            "zen-bu.cc", "kawaiianime.cc", "9animstv.to",

            // --- Drama & Indian / Regional ---
            "dramahq.tv", "goplay.su", "einthusan.tv",
            "kissasian.com.gr", "kisskh.ovh", "kisskh.id", "kisskh.is", "kisskh.club", "kisskh.dk",
            "kissbae.com", "dramanice.boo", "dramahood.mom", "kissneo.co",
            "myasiantv.com.bz", "asiaflix.net", "asiaflix.in",
            "kartoons.to", "piratexplay.cc", "toonstream.vip",
            "multimovies.wtf", "watchanimeworld.one", "animesalt.cx",
            "saicord.com", "vysetv.cc", "tamilgun.now", "bollyzone.to",
            "flixsix.com", "animejoker.com", "myflixbd.to", "prmovies.exchange",
            "uniquestream.net", "movi.pk", "cloudy.pk", "anixohindi.cc",
            "animesky.app", "1xanimes.com", "aniflix.uno", "desidubanime.me",

            // --- Sports & Live TV ---
            "ntv.st", "ntvs.cx", "ntv.cx", "zlive.st",
            "streamsports99.is", "streamsports99.website",
            "thedaddy.li", "daddylive.pk", "daddylive.mov", "daddylive.app", "daddylive.li",
            "famelack.com", "sportsbite.org", "tim-streams.com", "timstreams.co.rw",
            "strmcrnr.st", "streamcorner.foo", "streamcorner.cloud", "streamcorner.fun",
            "strmfree.pk", "strmfree.st", "streamfree.top", "strmfree.link",
            "ppv.st", "ppv.tj", "ppv.rw", "ppv.ms", "ppv.bi", "ppvs.pk", "ppv.ug",
            "cinevid.sbs", "cinevid.link", "kool.ws", "huhu.to", "vavoo.to", "oha.to",
            "livelive24.com", "livelive24.st", "tvnow.st", "matchora.st", "matchora.pro",
            "damitv.st", "ondemand.st", "90minutes.pro", "ondemand.to",
            "tvexplorer.live", "cxtvlive.com", "vipotv.com",
            "aurasports.cfd", "aurasports.xyz", "watchsports.su", "bintv.cc",
            "strumyk.pk", "strims24.st", "roxiestreams.su", "roxiestreams.info",
            "roxiestreams.biz", "roxiestreams.cc", "futbol-x.xyz", "futbol-x.top",
            "livetv.sx", "streameast.ga", "streameast.ph", "v5.gostreameast.link",
            "reedstreams.to", "reedstreams.st", "totalsport-ek.st", "sportsurges.st",
            "tap4sport.st", "tap4sport.pw", "freestreams-live1j.pk", "streamic.st",
            "sportontv.stream", "falconstreams.st", "crichd.at", "trend8.st",
            "thetvapp.plus", "rerace.lol", "scorezonetv.live", "mainportal66.com",
            "fctv33go.beauty", "vipleague.li", "fbstream.st", "fawanews.sc",
            "baked.live", "guidetv.live", "nbamonster.com", "onhockey.tv",
            "pitsport.st", "racinglap.net", "overtakefans.com", "freef1-live.vercel.app",
            "flive.cc.cd", "watchtvs.live", "globalfreetv.com", "squidtv.net", "tvatlas.app"
        )

        private val STREAM_URL_REGEX = Regex(
            """https?://[^\s"'<>\\]+\.(?:m3u8|mpd)(?:\?[^\s"'<>\\]*)?""",
            RegexOption.IGNORE_CASE
        )
        private val IFRAME_REGEX = Regex(
            """<iframe[^>]+src=["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        )

        fun isSupportedSite(url: String): Boolean {
            val host = runCatching {
                URI(url).host?.lowercase()?.removePrefix("www.")
            }.getOrNull() ?: return false
            return SUPPORTED_DOMAINS.any { domain ->
                val clean = domain.removePrefix("www.")
                host == clean || host.endsWith(".$clean")
            }
        }
    }

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        if (url.isBlank()) return
        val ref = referer ?: url
        val siteLabel = runCatching {
            URI(url).host?.removePrefix("www.") ?: name
        }.getOrDefault(name)

        // 1. Direct .m3u8 / .mpd URL
        if (STREAM_URL_REGEX.containsMatchIn(url)) {
            emitStream(url, ref, siteLabel, callback)
            return
        }

        // 2. HTML / JS source se direct stream URLs nikalna
        val html = runCatching {
            app.get(url, referer = ref, timeout = 10L).text
        }.getOrDefault("")

        val streams = STREAM_URL_REGEX.findAll(html)
            .map {
                it.value
                    .replace("\\/", "/")
                    .replace("\\u0026", "&")
            }
            .filter { it.startsWith("http") }
            .distinct()
            .take(5)
            .toList()

        if (streams.isNotEmpty()) {
            streams.forEach { streamUrl ->
                emitStream(streamUrl, ref, siteLabel, callback)
            }
            return
        }

        // 3. Nested <iframe> embeds ko built-in extractors me pass karna
        val iframes = IFRAME_REGEX.findAll(html)
            .map { match ->
                val rawSrc = match.groupValues[1].replace("\\/", "/")
                when {
                    rawSrc.startsWith("//") -> "https:$rawSrc"
                    rawSrc.startsWith("/") -> {
                        val base = runCatching {
                            val u = URI(url)
                            "${u.scheme}://${u.host}"
                        }.getOrDefault(url)
                        "$base$rawSrc"
                    }
                    else -> rawSrc
                }
            }
            .filter { it.startsWith("http") }
            .distinct()
            .take(3)
            .toList()

        for (iframeUrl in iframes) {
            runCatching {
                loadExtractor(iframeUrl, url, subtitleCallback, callback)
            }
        }

        // 4. WebViewResolver fallback (SPA sites ke network requests sniff karne ke liye)
        runCatching {
            withTimeoutOrNull(14_000L) {
                val resolver = WebViewResolver(
                    interceptUrl = STREAM_URL_REGEX,
                    timeout = 12_000L
                )
                val response = app.get(
                    url,
                    referer = ref,
                    interceptor = resolver,
                    timeout = 14L
                )
                val intercepted = response.url
                if (STREAM_URL_REGEX.containsMatchIn(intercepted)) {
                    emitStream(intercepted, ref, siteLabel, callback)
                }
            }
        }
    }

    private suspend fun emitStream(
        streamUrl: String,
        refererUrl: String,
        sourceName: String,
        callback: (ExtractorLink) -> Unit
    ) {
        val isDash = streamUrl.contains(".mpd", ignoreCase = true)
        callback.invoke(
            newExtractorLink(
                source = sourceName,
                name = sourceName,
                url = streamUrl,
                type = if (isDash) ExtractorLinkType.DASH else ExtractorLinkType.M3U8
            ) {
                this.referer = refererUrl
                this.quality = Qualities.Unknown.value
            }
        )
    }
}

