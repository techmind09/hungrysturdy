package com.hungrysturdy

import android.util.Base64
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.network.CloudflareKiller
import com.lagradost.cloudstream3.utils.*
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

class HindiDramaProvider : MainAPI() {
    override var mainUrl = "https://hindidrama.net"
    override var name = "HindiDrama"
    var iconUrl: String? =
        "https://raw.githubusercontent.com/techmind09/hungrysturdy/refs/heads/main/246481509.png"
    override val hasMainPage = true
    override var lang = "hi"
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(
        TvType.TvSeries,
        TvType.AsianDrama,
        TvType.Movie
    )

    private val dramaVerseUrl = "https://mydverse.com"
    private val katDramaUrl = "https://katdrama.org"

    private val cfKiller = CloudflareKiller()

    private val defaultHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Linux; Android 15; Infinix X6851) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "Accept-Language" to "en-US,en;q=0.9,hi;q=0.8"
    )

    private val katCookieHeader =
        "_ga=GA1.1.878454062.1794569904; pp_main_566600af372321e7774c451466cdc753=1; vrk4n8fqhwc3jzy7pbsmgt6dx5lha2u9=01a1b98c-7aec-7761-b581-b09b7730a724_2; dom3ic8zudi28v8lr6fgphwffqoz0j6c=01a1b98c-7aec-7761-b581-b09b7730a724; pp_sub_566600af372321e7774c451466cdc753=2; _ga_99XT71GGK6=GS2.1.s1794569904\$o1\$g1\$t1794569925\$j39\$l0\$h0; xla=s4t"

    private val katHeaders by lazy {
        mapOf(
            "Cookie" to katCookieHeader,
            "User-Agent" to "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
            "Referer" to "$katDramaUrl/"
        )
    }

    private val xcloudReferer = "https://xcloud.tattoo/"
    private val xcloudStreamReferer = "https://stream.xcloud1.lol/"

    private val hubCloudClient by lazy { HubCloudExtractor() }
    private val gdFlixClient by lazy { GDFlixExtractor() }
    private val mCloudClient by lazy { MCloudExtractor() }
    private val vegaDriveClient by lazy { VegaDriveExtractor() }
    private val dotflixClient by lazy { DotflixExtractor() }
    private val gDriveClient by lazy { GDriveExtractor() }
    private val pixeldrainClient by lazy { PixeldrainExtractor() }
    private val streamTapeClient by lazy { StreamTapeExtractor() }
    private val voeClient by lazy { VoeExtractor() }
    private val flixCloudClient by lazy { FlixCloud() }
    private val ravokBuzzClient by lazy { RavokBuzz() }

    // Categories sirf HindiDrama provider ki
    override val mainPage = mainPageOf(
        "$mainUrl/" to "Latest Added",
        "$mainUrl/trending" to "Trending",
        "$mainUrl/Korean" to "Korean Drama",
        "$mainUrl/Chinese" to "Chinese Drama",
        "$mainUrl/Japanese" to "Japanese Drama",
        "$mainUrl/Indian" to "Indian Drama"
    )

    // ---------------------------------------------------------
    // TITLE NORMALIZATION & MATCHING HELPERS
    // ---------------------------------------------------------

    private fun cleanTitle(raw: String): String {
        return raw
            .replace(Regex("""\[.*?\]"""), " ")
            .replace(Regex("""\(.*?(?:Dubbed|Subbed|Hindi|English|Season|Ep|Episode).*?\)""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\|.*$"""), " ")
            .replace(Regex("""–\s*(?:All Episodes|Episode\s*\d+).*$""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""-\s*(?:Episode\s*\d+|Hindi Dubbed).*$""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\b(?:Hindi Dubbed|Dual Audio|Multi Audio|Complete|Series|Drama)\b""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun normalizeForMatch(text: String): String {
        return cleanTitle(text)
            .lowercase()
            .replace(Regex("""[^a-z0-9\s]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun matchesQuery(candidateTitle: String, query: String): Boolean {
        val normQuery = normalizeForMatch(query)
        if (normQuery.isEmpty()) return true

        val normCandidate = normalizeForMatch(candidateTitle)
        val rawLowerCandidate = candidateTitle.lowercase()
        val rawLowerQuery = query.lowercase().trim()

        if (normCandidate.contains(normQuery) || rawLowerCandidate.contains(rawLowerQuery)) {
            return true
        }

        val queryTokens = normQuery.split(" ").filter { it.length >= 2 }
        if (queryTokens.isEmpty()) return true

        val matchedCount = queryTokens.count { token -> normCandidate.contains(token) }
        return matchedCount == queryTokens.size ||
            (queryTokens.size >= 2 && matchedCount * 2 >= queryTokens.size)
    }

    private fun scoreTitleMatch(candidateTitle: String, query: String): Int {
        val normQuery = normalizeForMatch(query)
        val normCandidate = normalizeForMatch(candidateTitle)
        if (normQuery.isEmpty()) return 0

        var score = 0
        if (normCandidate == normQuery) score += 100
        if (normCandidate.startsWith(normQuery)) score += 60
        if (normCandidate.contains(normQuery)) score += 40

        val queryTokens = normQuery.split(" ").filter { it.length >= 2 }
        queryTokens.forEach { token ->
            if (normCandidate.contains(token)) score += 15
        }
        return score
    }

    // ---------------------------------------------------------
    // MAIN PAGE & MULTI-SOURCE SEARCH
    // ---------------------------------------------------------

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val url = if (page > 1) {
            if (request.data.contains("?")) "${request.data}&page=$page" else "${request.data}?page=$page"
        } else {
            request.data
        }
        val document = app.get(url, headers = defaultHeaders).document
        val home = mutableListOf<HomePageList>()

        if (page == 1 && request.data == "$mainUrl/") {
            val top10 = document.select("section.t10 .t10-item").mapNotNull { it.toTop10SearchResponse() }
            if (top10.isNotEmpty()) {
                home.add(HomePageList("Top 10 This Week", top10, isHorizontalImages = true))
            }
        }

        val gridItems = document.select(".grid .card").mapNotNull { it.toSearchResponse() }
        if (gridItems.isNotEmpty()) {
            home.add(HomePageList(request.name, gridItems, isHorizontalImages = false))
        }

        val hasNext = document.selectFirst(".pager a:contains(Next), .pager a:contains(»)") != null
        return newHomePageResponse(home, hasNext)
    }

    private fun Element.extractHref(): String? {
        val anchor = if (this.tagName() == "a") this else this.selectFirst("a")
        val rawHref = anchor?.attr("href")?.trim()
        return if (rawHref.isNullOrEmpty()) null else fixUrl(rawHref)
    }

    private fun Element.extractPoster(): String? {
        val img = this.selectFirst("img") ?: return null
        val src = img.attr("data-src").ifEmpty { img.attr("src") }
        return fixUrlNull(src)
    }

    private fun Element.toTop10SearchResponse(): SearchResponse? {
        val rawTitle = this.selectFirst("h3")?.text()?.trim() ?: return null
        val title = cleanTitle(rawTitle).ifEmpty { rawTitle }
        val href = this.extractHref() ?: return null
        val posterUrl = this.extractPoster()
        val ratingText = this.selectFirst(".t10-rate")?.text()?.replace("★", "")?.trim()

        return newTvSeriesSearchResponse(title, href, TvType.AsianDrama) {
            this.posterUrl = posterUrl
            this.score = Score.from10(ratingText)
        }
    }

    private fun Element.toSearchResponse(): SearchResponse? {
        val rawTitle = this.selectFirst("h3")?.text()?.trim() ?: return null
        val title = cleanTitle(rawTitle).ifEmpty { rawTitle }
        val href = this.extractHref() ?: return null
        val posterUrl = this.extractPoster()
        val pillType = this.selectFirst(".pill")?.text()?.trim()
        val isMovie = pillType.equals("Movie", ignoreCase = true)
        val ratingText = this.selectFirst(".rate")?.text()?.replace("★", "")?.trim()

        return if (isMovie) {
            newMovieSearchResponse(title, href, TvType.Movie) {
                this.posterUrl = posterUrl
                this.score = Score.from10(ratingText)
            }
        } else {
            newTvSeriesSearchResponse(title, href, TvType.AsianDrama) {
                this.posterUrl = posterUrl
                this.score = Score.from10(ratingText)
            }
        }
    }

    private suspend fun searchHindiDramaSource(query: String, collected: LinkedHashMap<String, SearchResponse>) {
        val encodedQuery = URLEncoder.encode(query.trim(), "UTF-8")
        val document = runCatching {
            app.get("$mainUrl/search.php?q=$encodedQuery", headers = defaultHeaders).document
        }.getOrNull() ?: return

        document.select(".grid .card, .ac a.it").forEach { el ->
            val anchor = if (el.tagName() == "a") el else el.selectFirst("a") ?: return@forEach
            val rawTitle = anchor.selectFirst("h3, .t")?.text()?.trim()
                ?: anchor.attr("title").trim().ifEmpty { return@forEach }
            val rawHref = anchor.attr("href").trim()
            if (rawHref.isEmpty()) return@forEach
            val href = fixUrl(rawHref)
            val posterUrl = anchor.extractPoster()
            val title = cleanTitle(rawTitle).ifEmpty { rawTitle }

            collected.putIfAbsent(
                href,
                newTvSeriesSearchResponse(title, href, TvType.AsianDrama) {
                    this.posterUrl = posterUrl
                }
            )
        }
    }

    private suspend fun searchDramaVerseSource(query: String, collected: LinkedHashMap<String, SearchResponse>) {
        val encodedQuery = URLEncoder.encode(query.trim(), "UTF-8")
        val document = runCatching {
            app.get("$dramaVerseUrl/?s=$encodedQuery", headers = defaultHeaders).document
        }.getOrNull() ?: return

        document.select("li.post-item, article.item-list, div.post-element").forEach { el ->
            val titleEl = el.selectFirst("h2.post-title a, h3.post-title a")
            val thumbEl = el.selectFirst("a.post-thumb")
            val href = titleEl?.absUrl("href")
                ?: thumbEl?.absUrl("href")
                ?: return@forEach
            val rawTitle = titleEl?.text()?.trim()
                ?: thumbEl?.attr("aria-label")?.substringBefore("|")?.trim()
                ?: return@forEach
            val title = cleanTitle(rawTitle).ifEmpty { rawTitle }
            val posterUrl = el.selectFirst("img")?.let {
                it.absUrl("data-src").ifEmpty { it.absUrl("src") }
            }

            collected.putIfAbsent(
                href,
                newTvSeriesSearchResponse(title, href, TvType.AsianDrama) {
                    this.posterUrl = posterUrl
                }
            )
        }
    }

    private suspend fun searchKatDramaSource(query: String, collected: LinkedHashMap<String, SearchResponse>) {
        val encodedQuery = URLEncoder.encode(query.trim(), "UTF-8")
        val document = runCatching {
            app.get("$katDramaUrl/?s=$encodedQuery", headers = katHeaders, interceptor = cfKiller).document
        }.getOrNull() ?: return

        document.select("article.latest-card, article.post").forEach { el ->
            val titleEl = el.selectFirst("h3.latest-title a, h2.entry-title a, h2.post-title a, a") ?: return@forEach
            val href = resolveRelativeUrl(katDramaUrl, titleEl.attr("href"))
            if (href.isBlank()) return@forEach
            val rawTitle = titleEl.text().trim()
            if (rawTitle.isBlank()) return@forEach
            val title = cleanTitle(rawTitle).ifEmpty { rawTitle }
            val posterUrl = el.selectFirst("div.latest-poster img, img")?.let {
                val src = it.attr("src").ifEmpty { it.attr("data-src") }
                resolveRelativeUrl(katDramaUrl, src)
            }
            val isMovie = rawTitle.contains("Movie", ignoreCase = true) || href.contains("movie", ignoreCase = true)

            collected.putIfAbsent(
                href,
                if (isMovie) {
                    newMovieSearchResponse(title, href, TvType.Movie) {
                        this.posterUrl = posterUrl
                    }
                } else {
                    newTvSeriesSearchResponse(title, href, TvType.AsianDrama) {
                        this.posterUrl = posterUrl
                    }
                }
            )
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val cleanQ = cleanTitle(query).ifEmpty { query.trim() }
        val queriesToTry = linkedSetOf(query.trim())
        if (cleanQ.isNotBlank() && !cleanQ.equals(query.trim(), ignoreCase = true)) {
            queriesToTry.add(cleanQ)
        }

        val collected = linkedMapOf<String, SearchResponse>()

        for (q in queriesToTry) {
            searchHindiDramaSource(q, collected)
            searchDramaVerseSource(q, collected)
            searchKatDramaSource(q, collected)
        }

        val allItems = collected.values.toList()
        val matched = allItems.filter { item ->
            matchesQuery(item.name, query) || matchesQuery(item.name, cleanQ)
        }

        val finalList = if (matched.isNotEmpty()) matched else allItems
        return finalList.sortedByDescending { item ->
            maxOf(scoreTitleMatch(item.name, query), scoreTitleMatch(item.name, cleanQ))
        }
    }

    // ---------------------------------------------------------
    // URL & HOST HELPERS (CONNECTED WITH EXTRACTOR.KT)
    // ---------------------------------------------------------

    private fun getOrigin(url: String): String {
        return try {
            val uri = URI(url)
            "${uri.scheme}://${uri.host}"
        } catch (_: Exception) {
            mainUrl
        }
    }

    private fun resolveRelativeUrl(baseUrl: String, rawPath: String): String {
        val cleaned = rawPath
            .replace("\\/", "/")
            .replace("&amp;", "&")
            .trim()

        if (cleaned.startsWith("http://") || cleaned.startsWith("https://")) {
            return cleaned
        }

        return try {
            URI(baseUrl).resolve(cleaned).toString()
        } catch (_: Exception) {
            cleaned
        }
    }

    private fun normalizeStreamTapeUrl(rawUrl: String): String {
        val streamTapeMirrors = listOf(
            "streamtape.to",
            "streamtape.net",
            "streamtape.xyz",
            "shavetape.cash",
            "strcloud.link",
            "strtape.tech",
            "stape.fun"
        )
        var updated = rawUrl
        for (mirror in streamTapeMirrors) {
            if (updated.contains(mirror, ignoreCase = true)) {
                updated = updated.replace(mirror, "streamtape.com", ignoreCase = true)
            }
        }
        return updated.replace("streamtape.com/v/", "streamtape.com/e/", ignoreCase = true)
    }

    private fun isXCloudHost(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("xcloud") || lower.contains("xcloud1.space")
    }

    private fun isXCloudHlsUrl(url: String): Boolean {
        val lower = url.lowercase().substringBefore("#").substringBefore("?")
        return lower.contains(".workers.dev/hls/") ||
            lower.contains(".workers.dev/m3u8/") ||
            lower.endsWith(".m3u8")
    }

    private fun isTeraBoxHost(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("terabox") ||
            lower.contains("1024tera") ||
            lower.contains("teraboxapp") ||
            lower.contains("teraboxlink") ||
            lower.contains("terasharelink") ||
            lower.contains("4funbox") ||
            lower.contains("mirrobox") ||
            lower.contains("nephobox")
    }

    private fun isKatServerHost(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("hubcloud") ||
            lower.contains("hubcdn") ||
            lower.contains("gamerxyt") ||
            lower.contains("gdflix") ||
            lower.contains("gdlink") ||
            lower.contains("filebee") ||
            lower.contains("goflix") ||
            lower.contains("hbplay.pages.dev") ||
            lower.contains("fuckingfast.net") ||
            lower.contains("fastdlserver") ||
            lower.contains("multicloudlinks") ||
            lower.contains("dlinstant") ||
            lower.contains("howblogs")
    }

    private fun isCustomExtractorHost(url: String): Boolean {
        val lower = url.lowercase()
        return isKatServerHost(lower) ||
            lower.contains("mcloud") ||
            lower.contains("vegadrive") ||
            lower.contains("dotflix") ||
            lower.contains("flixcloud") ||
            lower.contains("ravok.buzz") ||
            lower.contains("streamtape") ||
            lower.contains("shavetape") ||
            lower.contains("strcloud") ||
            lower.contains("strtape") ||
            lower.contains("stape.fun") ||
            lower.contains("voe.sx") ||
            lower.contains("voe.to") ||
            lower.contains("voe.co") ||
            lower.contains("luluvid") ||
            lower.contains("lulustream") ||
            lower.contains("luluvdo") ||
            lower.contains("vidara") ||
            lower.contains("rabbitstream") ||
            lower.contains("upcloud") ||
            lower.contains("megacloud") ||
            lower.contains("streamwish") ||
            lower.contains("filemoon") ||
            lower.contains("earnvids") ||
            lower.contains("dingtezuni") ||
            lower.contains("upbolt") ||
            lower.contains("abyssplayer") ||
            lower.contains("abysscdn") ||
            lower.contains("short.icu") ||
            lower.contains("lplaygo") ||
            lower.contains("vidmoly") ||
            lower.contains("vidprime") ||
            lower.contains("itsnitrox.tech") ||
            lower.contains("nxstreamhub.workers.dev") ||
            lower.contains("vibuxer.com")
    }

    private fun isSupportedHostUrl(url: String): Boolean {
        val lower = url.lowercase()
        return isXCloudHost(lower) ||
            isTeraBoxHost(lower) ||
            isCustomExtractorHost(lower) ||
            lower.contains("pixeldrain") ||
            lower.contains("drive.google.com") ||
            lower.contains("docs.google.com") ||
            lower.contains("drive.usercontent.google.com") ||
            lower.contains("googleusercontent.com") ||
            lower.contains("gdtot") ||
            lower.contains("filepress") ||
            lower.contains("hubdrive") ||
            lower.contains("workers.dev") ||
            lower.contains("r2.dev") ||
            isXCloudHlsUrl(lower)
    }

    private fun isEpisodePageUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("blogspot.com") || lower.contains("mydverse0")
    }

    private fun isSafelinkUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("sohojgyan.com")
    }

    private fun isIgnoredOrAdUrl(href: String): Boolean {
        val lower = href.lowercase()
        return !lower.startsWith("http") ||
            lower.contains("ardance.org") ||
            lower.contains("invoke_layer") ||
            lower.contains("fifa2026") ||
            lower.contains("machb.org") ||
            lower.contains("viinyzfu.com") ||
            lower.contains("join4ra.com") ||
            lower.contains("werefilledwit.org") ||
            lower.contains("zeusy.wiki") ||
            lower.contains("/redir.php") ||
            lower.contains("/redir2.php") ||
            lower.contains("5gvci.com") ||
            lower.contains("llvpn.com") ||
            lower.contains("telegram") ||
            lower.contains("t.me/") ||
            lower.contains("whatsapp") ||
            lower.contains("facebook.com") ||
            lower.contains("twitter.com") ||
            lower.contains("instagram.com") ||
            lower.contains("/search/label/") ||
            lower.contains("/category/") ||
            lower.contains("/tag/") ||
            lower.contains("/author/") ||
            lower.contains("#comment") ||
            (
                lower.contains("google.com") &&
                    !lower.contains("drive.google.com") &&
                    !lower.contains("docs.google.com") &&
                    !lower.contains("drive.usercontent.google.com") &&
                    !lower.contains("googleusercontent.com")
                )
    }

    // ---------------------------------------------------------
    // SAFELINK & REDIRECT RESOLVER
    // ---------------------------------------------------------

    private fun extractCodeParam(url: String): String? {
        val match = Regex("""[?&]code=([^&#]+)""", RegexOption.IGNORE_CASE).find(url)
            ?: return null
        return try {
            URLDecoder.decode(match.groupValues[1], "UTF-8").trim().ifBlank { null }
        } catch (_: Exception) {
            match.groupValues[1].trim().ifBlank { null }
        }
    }

    private suspend fun decodeSafelinkByCode(code: String, referer: String): String? {
        if (code.isBlank()) return null
        return try {
            val apiUrl = "https://safe.sohojgyan.com/api/decode/${URLEncoder.encode(code, "UTF-8")}"
            val jsonText = app.get(
                apiUrl,
                headers = defaultHeaders + mapOf("Accept" to "application/json, text/plain, */*"),
                referer = referer
            ).text

            val root = JSONObject(jsonText)
            if (root.optBoolean("success", false)) {
                val originalUrl = root.optJSONObject("data")
                    ?.optString("original_url", "")
                    ?.trim()
                if (!originalUrl.isNullOrBlank() && originalUrl.startsWith("http")) {
                    return resolveRelativeUrl(referer, originalUrl)
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun extractTargetUrlFromHtml(html: String, baseUrl: String): String? {
        val blogspotMatch = Regex(
            """https?://[a-zA-Z0-9.-]*blogspot\.com/p/[^\s"'<>\\]+""",
            RegexOption.IGNORE_CASE
        ).find(html)?.value
        if (!blogspotMatch.isNullOrBlank()) {
            return resolveRelativeUrl(baseUrl, blogspotMatch)
        }

        val b64Regex = Regex("""atob\(\s*["']([A-Za-z0-9+/=]{12,})["']\s*\)""")
        for (m in b64Regex.findAll(html)) {
            try {
                val decoded = String(
                    Base64.decode(m.groupValues[1], Base64.DEFAULT)
                ).trim()
                if (decoded.startsWith("http") && !isIgnoredOrAdUrl(decoded)) {
                    return decoded
                }
            } catch (_: Exception) {
            }
        }

        val jsUrlMatch = Regex(
            """(?:window\.location(?:\.href)?|location\.href|location\.replace|href\s*=|url\s*[:=])\s*["'](https?://[^"']+)["']""",
            RegexOption.IGNORE_CASE
        ).findAll(html)
            .map { it.groupValues[1] }
            .firstOrNull { candidate ->
                val clean = candidate.replace("\\/", "/").replace("&amp;", "&").trim()
                !isIgnoredOrAdUrl(clean) &&
                    (isEpisodePageUrl(clean) || isSupportedHostUrl(clean))
            }

        if (!jsUrlMatch.isNullOrBlank()) {
            return resolveRelativeUrl(baseUrl, jsUrlMatch)
        }

        return null
    }

    private suspend fun resolveIntermediateUrl(url: String): String {
        if (isXCloudHlsUrl(url) || isEpisodePageUrl(url) || isTeraBoxHost(url)) return url

        extractCodeParam(url)?.let { code ->
            decodeSafelinkByCode(code, url)?.let { decoded ->
                return resolveIntermediateUrl(decoded)
            }
        }

        var current = url
        var attempts = 0
        var sessionCookies = emptyMap<String, String>()
        val visited = mutableSetOf<String>()

        while (attempts < 10) {
            attempts++
            if (!visited.add(current)) break
            try {
                val resp = app.get(
                    current,
                    headers = defaultHeaders,
                    referer = "$mainUrl/",
                    cookies = sessionCookies,
                    allowRedirects = false
                )
                sessionCookies = sessionCookies + resp.cookies

                val location = resp.headers["location"] ?: resp.headers["Location"]
                if (!location.isNullOrEmpty()) {
                    val next = resolveRelativeUrl(current, location)

                    extractCodeParam(next)?.let { code ->
                        decodeSafelinkByCode(code, next)?.let { decoded ->
                            return resolveIntermediateUrl(decoded)
                        }
                    }

                    if (!isIgnoredOrAdUrl(next)) {
                        current = next
                        if (isXCloudHlsUrl(current) || isEpisodePageUrl(current) || isTeraBoxHost(current)) {
                            return current
                        }
                        continue
                    }
                }

                val html = resp.text
                if (html.contains("EpList") || html.contains("EpItem")) {
                    return current
                }

                val inlineCode = Regex("""[?&]code=([A-Za-z0-9_-]+)""").find(html)?.groupValues?.getOrNull(1)
                    ?: Regex("""safelink_code["']?\s*[,:]\s*["']([A-Za-z0-9_-]+)["']""").find(html)?.groupValues?.getOrNull(1)
                if (!inlineCode.isNullOrBlank()) {
                    decodeSafelinkByCode(inlineCode, current)?.let { decoded ->
                        return resolveIntermediateUrl(decoded)
                    }
                }

                val extracted = extractTargetUrlFromHtml(html, current)
                if (!extracted.isNullOrBlank() && !isIgnoredOrAdUrl(extracted)) {
                    current = extracted
                    if (isXCloudHlsUrl(current) || isEpisodePageUrl(current) || isTeraBoxHost(current)) {
                        return current
                    }
                    continue
                }

                val metaMatch = Regex(
                    """content\s*=\s*["'][0-9]+;\s*url=([^"']+)["']""",
                    RegexOption.IGNORE_CASE
                ).find(html)

                if (metaMatch != null) {
                    val nextUrl = resolveRelativeUrl(current, metaMatch.groupValues[1])
                    if (!isIgnoredOrAdUrl(nextUrl)) {
                        current = nextUrl
                        if (isXCloudHlsUrl(current) || isEpisodePageUrl(current) || isTeraBoxHost(current)) {
                            return current
                        }
                        continue
                    }
                }

                val form = resp.document.selectFirst("form[action]")
                if (form != null) {
                    val action = resolveRelativeUrl(current, form.attr("action").ifEmpty { current })
                    val formData = form.select("input[name]").associate {
                        it.attr("name") to it.attr("value")
                    }
                    if (formData.isNotEmpty()) {
                        val postResp = app.post(
                            action,
                            headers = defaultHeaders,
                            referer = current,
                            cookies = sessionCookies,
                            data = formData,
                            allowRedirects = false
                        )
                        sessionCookies = sessionCookies + postResp.cookies
                        val postLoc = postResp.headers["location"] ?: postResp.headers["Location"]
                        if (!postLoc.isNullOrEmpty()) {
                            current = resolveRelativeUrl(action, postLoc)
                            if (isXCloudHlsUrl(current) || isEpisodePageUrl(current) || isTeraBoxHost(current)) {
                                return current
                            }
                            continue
                        }
                        val postExtracted = extractTargetUrlFromHtml(postResp.text, action)
                        if (!postExtracted.isNullOrBlank()) return postExtracted
                    }
                }

                break
            } catch (_: Exception) {
                break
            }
        }

        return current
    }

    // ---------------------------------------------------------
    // DRAMAVERSE & KATDRAMA EPISODE / ARCHIVE PARSERS
    // ---------------------------------------------------------

    private fun parseEpNumber(text: String, fallback: Int): Int {
        return Regex("""(?i)(?:episode|ep|e)\s*0*(\d+)""")
            .find(text)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
            ?: Regex("""\b0*(\d+)\b""")
                .find(text)
                ?.groupValues
                ?.getOrNull(1)
                ?.toIntOrNull()
            ?: fallback
    }

    private fun extractCandidateUrl(el: Element, baseUrl: String): String {
        val raw = el.attr("href").ifEmpty {
            el.attr("data-href").ifEmpty {
                el.attr("data-url").ifEmpty {
                    Regex("""https?://[^\s"'<>]+""").find(el.attr("onclick"))?.value.orEmpty()
                }
            }
        }
        return resolveRelativeUrl(baseUrl, raw)
    }

    private fun parseEpisodesFromDocument(
        doc: Document,
        baseUrl: String
    ): List<Pair<Int, String>> {
        val results = mutableListOf<Pair<Int, String>>()
        val seenPairs = mutableSetOf<Pair<Int, String>>()

        val epItems = doc.select("div.EpItem")
        if (epItems.isNotEmpty()) {
            epItems.forEachIndexed { index, item ->
                val epNameText = item.selectFirst(".EpName")?.text()?.trim().orEmpty()
                val epNum = parseEpNumber(epNameText, index + 1)

                item.select("a[href]").forEach { aTag ->
                    val href = resolveRelativeUrl(baseUrl, aTag.attr("href"))
                    if (
                        href.isNotEmpty() &&
                        !isIgnoredOrAdUrl(href) &&
                        !href.contains("blogspot.com") &&
                        seenPairs.add(epNum to href)
                    ) {
                        results.add(epNum to href)
                    }
                }
            }
            if (results.isNotEmpty()) return results
        }

        var autoIdx = 1
        doc.select("#postBody a[href], .entry-content a[href], .post-body a[href]").forEach { aTag ->
            val href = resolveRelativeUrl(baseUrl, aTag.attr("href"))
            if (
                href.isNotEmpty() &&
                !isIgnoredOrAdUrl(href) &&
                !href.contains("blogspot.com") &&
                isSupportedHostUrl(href)
            ) {
                val contextText = aTag.parent()?.selectFirst(".EpName")?.text()
                    ?: aTag.previousElementSibling()?.text()
                    ?: aTag.text()
                val epNum = parseEpNumber(contextText, autoIdx)
                if (seenPairs.add(epNum to href)) {
                    results.add(epNum to href)
                    autoIdx++
                }
            }
        }

        if (results.isEmpty()) {
            val hostRegex = Regex(
                """https?://(?:[a-zA-Z0-9-]+\.)*(?:xcloud\.[a-z]{2,}|xcloud\d*\.[a-z]{2,}|1024tera\.[a-z]{2,}|terabox\.[a-z]{2,}|teraboxapp\.[a-z]{2,}|pixeldrain\.[a-z]{2,}|drive\.google\.com|docs\.google\.com|gdflix\.[a-z]{2,}|gdlink\.[a-z]{2,}|gdtot\.[a-z]{2,}|filepress\.[a-z]{2,}|hubcloud\.[a-z]{2,}|hubcdn\.[a-z]{2,}|hubdrive\.[a-z]{2,}|gamerxyt\.[a-z]{2,}|goflix\.[a-z]{2,}|hbplay\.pages\.dev|fuckingfast\.net|fastdlserver\.[a-z]{2,}|multicloudlinks\.[a-z]{2,}|dlinstant\.[a-z]{2,}|howblogs\.[a-z]{2,}|mcloud\.[a-z]{2,}|vegadrive\.[a-z]{2,}|dotflix\.[a-z]{2,}|flixcloud\.[a-z]{2,}|ravok\.buzz|streamtape\.[a-z]{2,}|voe\.[a-z]{2,}|luluvid\.[a-z]{2,}|vidara\.[a-z]{2,}|megacloud\.[a-z]{2,}|streamwish\.[a-z]{2,}|filemoon\.[a-z]{2,}|earnvids\.[a-z]{2,}|vidmoly\.[a-z]{2,}|workers\.dev)/[^\s"'<>]+""",
                RegexOption.IGNORE_CASE
            )
            hostRegex.findAll(doc.html()).forEach { match ->
                var href = match.value
                    .replace("\\/", "/")
                    .replace("&amp;", "&")
                    .trim()
                    .trimEnd(',', ';', ')', ']', '}')

                if (href.contains("refer=")) {
                    val referValue = href.substringAfter("refer=").substringBefore("&")
                    try {
                        href = URLDecoder.decode(referValue, "UTF-8")
                    } catch (_: Exception) {
                    }
                }

                if (!isIgnoredOrAdUrl(href) && seenPairs.add(autoIdx to href)) {
                    results.add(autoIdx to href)
                    autoIdx++
                }
            }
        }

        return results
    }

    private suspend fun scrapeEpisodeLinksFromIntermediate(
        pageUrl: String,
        refererUrl: String
    ): List<Pair<Int, String>> {
        return try {
            val resolvedStart = resolveIntermediateUrl(pageUrl)
            val resp = app.get(
                resolvedStart,
                headers = defaultHeaders,
                referer = refererUrl
            )
            val finalUrl = resp.url.ifEmpty { resolvedStart }
            parseEpisodesFromDocument(resp.document, finalUrl)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseArchiveDocument(
        doc: Document,
        baseUrl: String,
        fallbackQuality: String,
        episodeMap: MutableMap<Int, MutableList<String>>
    ) {
        val contentRoot = doc.selectFirst("div.entry-content, article, main") ?: doc.body()
        var currentEp = 1
        var currentQuality = fallbackQuality

        val epRegex = Regex("""(?i)\b(?:episode|ep|e)\s*0*(\d+)\b""")
        val qualRegex = Regex("""(?i)\b(480p|720p|1080p|2160p)\b""")

        for (el in contentRoot.select("*")) {
            val ownText = el.ownText().trim()
            if (ownText.isNotEmpty() && ownText.length < 120 && el.tagName() != "a" && el.tagName() != "button") {
                val epMatch = epRegex.find(ownText)
                if (epMatch != null) {
                    val parsedEp = epMatch.groupValues[1].toIntOrNull()
                    if (parsedEp != null && parsedEp in 1..500) {
                        currentEp = parsedEp
                    }
                }
                val qMatch = qualRegex.find(ownText)
                if (qMatch != null) {
                    currentQuality = qMatch.groupValues[1]
                }
            }

            if (el.tagName() == "a" || el.tagName() == "button" || el.hasAttr("data-href") || el.hasAttr("data-url")) {
                val href = extractCandidateUrl(el, baseUrl)
                if (href.startsWith("http") && !isIgnoredOrAdUrl(href) && isSupportedHostUrl(href)) {
                    val linkText = el.text().trim()
                    val epFromLink = epRegex.find(linkText)?.groupValues?.get(1)?.toIntOrNull() ?: currentEp
                    val qualFromLink = qualRegex.find(linkText)?.groupValues?.get(1) ?: currentQuality

                    episodeMap.getOrPut(epFromLink) { mutableListOf() }.add("$qualFromLink|$href")
                }
            }
        }
    }

    private suspend fun collectDramaVerseAndKatDramaEpisodes(
        document: Document,
        pageUrl: String,
        poster: String?
    ): List<Episode> {
        val episodeMap = linkedMapOf<Int, MutableList<String>>()
        val isKatPage = pageUrl.contains("katdrama", ignoreCase = true)
        val reqHeaders = if (isKatPage) katHeaders else defaultHeaders

        if (document.select("div.EpItem").isNotEmpty()) {
            for ((epNum, epHref) in parseEpisodesFromDocument(document, pageUrl)) {
                episodeMap.getOrPut(epNum) { mutableListOf() }.add(epHref)
            }
        }

        val mainArticle = document.selectFirst("article.post, article, main, div.site-main, div.entry-content") ?: document
        val visitedArchives = mutableSetOf<String>()
        val archiveLinks = mainArticle.select("a[href], button[data-href], a[data-href]")
            .mapNotNull { el ->
                val href = extractCandidateUrl(el, pageUrl)
                val text = el.text().trim()
                if (
                    href.startsWith("http") &&
                    href != pageUrl &&
                    !isIgnoredOrAdUrl(href) &&
                    !isSupportedHostUrl(href) &&
                    (
                        href.contains("dramashindi", true) ||
                            href.contains("/archives/", true) ||
                            href.contains("katworld", true) ||
                            text.contains("480p", true) ||
                            text.contains("720p", true) ||
                            text.contains("1080p", true) ||
                            text.contains("Download", true) ||
                            text.contains("Episode", true)
                        )
                ) {
                    href to text
                } else {
                    null
                }
            }

        for ((archiveUrl, btnText) in archiveLinks) {
            if (!visitedArchives.add(archiveUrl)) continue
            val qualityLabel = Regex("""(\d{3,4}p)""", RegexOption.IGNORE_CASE).find(btnText)?.groupValues?.get(1) ?: "HD"
            try {
                val archiveDoc = app.get(archiveUrl, headers = reqHeaders, interceptor = cfKiller).document
                parseArchiveDocument(archiveDoc, archiveUrl, qualityLabel, episodeMap)
            } catch (_: Exception) {
            }
        }

        if (episodeMap.isEmpty()) {
            parseArchiveDocument(document, pageUrl, "HD", episodeMap)
        }

        if (episodeMap.isEmpty()) {
            val candidateUrls = linkedSetOf<Pair<String, String>>()
            document.select(
                ".btn-container a.btn-slide[href], a.btn-slide[href], .entry-content a[href], .post-body a[href], article a[href], a.button[href]"
            ).forEach { el ->
                val href = extractCandidateUrl(el, pageUrl)
                val label = el.text().trim().ifEmpty { el.selectFirst(".btn-title")?.text()?.trim().orEmpty() }
                if (href.isNotEmpty() && href != pageUrl && !isIgnoredOrAdUrl(href)) {
                    candidateUrls.add(href to label)
                }
            }

            for ((candUrl, candLabel) in candidateUrls) {
                val resolved = resolveIntermediateUrl(candUrl)
                if (
                    isEpisodePageUrl(resolved) ||
                    isEpisodePageUrl(candUrl) ||
                    isSafelinkUrl(candUrl) ||
                    isSafelinkUrl(resolved)
                ) {
                    val scraped = scrapeEpisodeLinksFromIntermediate(resolved, pageUrl)
                    for ((epNum, epHref) in scraped) {
                        episodeMap.getOrPut(epNum) { mutableListOf() }.add(epHref)
                    }
                } else if (isSupportedHostUrl(resolved)) {
                    val epNum = parseEpNumber(candLabel, (episodeMap.keys.maxOrNull() ?: 0) + 1)
                    episodeMap.getOrPut(epNum) { mutableListOf() }.add(resolved)
                }
            }
        }

        return episodeMap.toSortedMap().map { (epNum, urls) ->
            val uniqueUrls = urls.distinct()
            val combinedData = uniqueUrls.joinToString(";;;")
            newEpisode(combinedData) {
                this.name = "Episode $epNum"
                this.episode = epNum
                this.posterUrl = poster
            }
        }
    }

    // ---------------------------------------------------------
    // LOAD
    // ---------------------------------------------------------

    override suspend fun load(url: String): LoadResponse? {
        val isKatPage = url.contains("katdrama", ignoreCase = true)
        val headers = if (isKatPage) katHeaders else defaultHeaders
        val document = app.get(url, headers = headers, interceptor = if (isKatPage) cfKiller else null).document

        val rawTitle = document.selectFirst("h1")?.text()
            ?.substringBefore("– Episode")
            ?.substringBefore("- Episode")
            ?.trim()
            ?: document.selectFirst(".dcard h3, h1.entry-title, h1.post-title")?.text()?.trim()
            ?: document.selectFirst("meta[property=og:title]")?.attr("content")
                ?.removePrefix("Watch ")
                ?.substringBefore(" Episode ")
                ?.substringBefore(" Hindi Dubbed")
                ?.substringBefore("|")
                ?.trim()
            ?: return null

        val title = cleanTitle(rawTitle).ifEmpty { rawTitle }

        val poster = fixUrlNull(
            document.selectFirst("img[src*='themoviedb.org'], .dcard img, .poster img, a.post-thumb img, .post-thumb img")?.let {
                it.attr("data-src").ifEmpty { it.attr("src") }
            } ?: document.selectFirst("meta[property=og:image]")?.attr("content")
        )

        val description = document.selectFirst(".about p, .entry-content p, .post-body p")?.text()?.trim()
            ?: document.selectFirst("meta[name=description]")?.attr("content")?.trim()

        val genreTags = document.select(".meta .chip:not(.star), .genres a, div.tags a, a[rel=tag]")
            .map { it.text().trim() }
            .filter {
                it.isNotEmpty() &&
                    !it.contains("views", ignoreCase = true) &&
                    !it.matches(Regex("""^\d{4}$""")) &&
                    !it.matches(Regex("""^\d+h.*"""))
            }
            .distinct()

        val hindiDramaEpisodes = document.select(".eplist ul li a, a[href*='/hindi-dubbed/watch-']").mapNotNull { el ->
            val anchor = if (el.tagName() == "a") el else el.selectFirst("a") ?: return@mapNotNull null
            val rawHref = anchor.attr("href").trim()
            if (rawHref.isEmpty() || rawHref.contains("/hindi-dubbed-online/")) return@mapNotNull null
            val epHref = fixUrl(rawHref)

            val epTitle = anchor.text().trim().ifEmpty { "Episode" }
            val epNum = Regex("""(?:Episode|Ep|E|e)\s*(\d+)""")
                .find(epTitle)
                ?.groupValues?.get(1)?.toIntOrNull()
                ?: Regex("""-e(\d+)""").find(epHref)?.groupValues?.get(1)?.toIntOrNull()

            newEpisode(epHref) {
                this.name = epTitle
                this.episode = epNum
                this.posterUrl = poster
            }
        }.distinctBy { it.data }

        val episodes = if (hindiDramaEpisodes.isNotEmpty()) {
            hindiDramaEpisodes
        } else {
            collectDramaVerseAndKatDramaEpisodes(document, url, poster)
        }

        return if (episodes.isNotEmpty()) {
            newTvSeriesLoadResponse(title, url, TvType.AsianDrama, episodes) {
                this.posterUrl = poster
                this.plot = description
                this.tags = genreTags
            }
        } else {
            newMovieLoadResponse(title, url, TvType.Movie, url) {
                this.posterUrl = poster
                this.plot = description
                this.tags = genreTags
            }
        }
    }

    // ---------------------------------------------------------
    // LOAD LINKS (CONNECTED WITH EXTRACTOR.KT)
    // ---------------------------------------------------------

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val userAgent = defaultHeaders["User-Agent"].orEmpty()
        var foundLinks = false

        val emittedKeys = ConcurrentHashMap.newKeySet<String>()
        val dedupCallback: (ExtractorLink) -> Unit = { extLink ->
            val key = "${extLink.url}|${extLink.name}"
            if (emittedKeys.add(key)) {
                foundLinks = true
                callback.invoke(extLink)
            }
        }

        val rawItems = if (data.contains("|||") || data.contains(";;;")) {
            data.split("|||", ";;;").map { it.trim() }.filter { it.isNotEmpty() }
        } else if (!data.startsWith(mainUrl, ignoreCase = true)) {
            listOf(data.trim())
        } else {
            emptyList()
        }

        for (item in rawItems) {
            val parts = item.split("|", limit = 2)
            val qualityStr = if (parts.size == 2) parts[0] else ""
            val rawItemUrl = if (parts.size == 2) parts[1] else parts[0]
            if (rawItemUrl.isBlank() || isIgnoredOrAdUrl(rawItemUrl)) continue

            val resolvedItem = if (isXCloudHlsUrl(rawItemUrl) || isTeraBoxHost(rawItemUrl)) {
                rawItemUrl
            } else {
                resolveIntermediateUrl(rawItemUrl)
            }

            if (isEpisodePageUrl(resolvedItem)) {
                val scraped = scrapeEpisodeLinksFromIntermediate(resolvedItem, "$mainUrl/")
                for ((_, link) in scraped) {
                    if (routeServerUrl(link, "$mainUrl/", qualityStr, subtitleCallback, dedupCallback)) {
                        foundLinks = true
                    }
                }
            } else if (routeServerUrl(resolvedItem, "$mainUrl/", qualityStr, subtitleCallback, dedupCallback)) {
                foundLinks = true
            }
        }

        if (data.startsWith("http", ignoreCase = true) && !isSupportedHostUrl(data) && !isEpisodePageUrl(data)) {
            try {
                val isKatPage = data.contains("katdrama", ignoreCase = true)
                val document = app.get(
                    data,
                    headers = if (isKatPage) katHeaders else mapOf("User-Agent" to userAgent),
                    interceptor = if (isKatPage) cfKiller else null
                ).document
                val pageHtml = document.html()

                val internalEmbedSrc = document.selectFirst("#player iframe, iframe[src*='/embed/']")?.attr("src")?.trim()
                    ?: Regex("""["']((?:https?:\\?/\\?/[^"'\s<>]+)?\\?/embed\\?/[^"'\s<>]+)["']""")
                        .find(pageHtml)
                        ?.groupValues?.get(1)
                        ?.replace("\\/", "/")

                val playerPageUrl = if (!internalEmbedSrc.isNullOrEmpty()) fixUrl(internalEmbedSrc) else data
                val playerHtml = if (!internalEmbedSrc.isNullOrEmpty()) {
                    app.get(
                        playerPageUrl,
                        referer = data,
                        headers = mapOf(
                            "User-Agent" to userAgent,
                            "Referer" to data
                        )
                    ).text
                } else {
                    pageHtml
                }

                val playerDoc = Jsoup.parse(playerHtml, playerPageUrl)
                val serverList = linkedMapOf<String, String>()

                playerDoc.select(".srv, [data-src], [data-url], [data-embed], [data-link], [data-video]").forEach { el ->
                    val sName = el.text().trim().ifEmpty { "Server" }
                    val rawUrl = listOf("data-src", "data-url", "data-embed", "data-link", "data-video")
                        .firstNotNullOfOrNull { attr -> el.attr(attr).trim().takeIf { it.isNotEmpty() } }
                        ?: Regex("""['"]((?:https?:)?//[^'"]+|/[^'"]+)['"]""").find(el.attr("onclick"))?.groupValues?.get(1)

                    if (!rawUrl.isNullOrEmpty() && (rawUrl.startsWith("http") || rawUrl.startsWith("//") || rawUrl.startsWith("/"))) {
                        val fullUrl = fixUrl(rawUrl)
                        if (!fullUrl.contains("hindidrama.net/hindi-dubbed")) {
                            serverList[fullUrl] = sName
                        }
                    }
                }

                playerDoc.select("iframe").forEach { el ->
                    val src = el.attr("data-src").ifEmpty { el.attr("src") }.trim()
                    if (src.isNotEmpty() && !src.startsWith("about:")) {
                        serverList.putIfAbsent(fixUrl(src), "Embed")
                    }
                }

                val extraServerRegex = Regex(
                    """https?://(?:[a-zA-Z0-9-]+\.)*(?:xcloud\.[a-z]{2,}|xcloud\d*\.[a-z]{2,}|1024tera\.[a-z]{2,}|terabox\.[a-z]{2,}|teraboxapp\.[a-z]{2,}|pixeldrain\.[a-z]{2,}|drive\.google\.com|docs\.google\.com|gdflix\.[a-z]{2,}|gdlink\.[a-z]{2,}|hubcloud\.[a-z]{2,}|hubcdn\.[a-z]{2,}|gamerxyt\.[a-z]{2,}|goflix\.[a-z]{2,}|hbplay\.pages\.dev|fuckingfast\.net|fastdlserver\.[a-z]{2,}|multicloudlinks\.[a-z]{2,}|dlinstant\.[a-z]{2,}|howblogs\.[a-z]{2,}|mcloud\.[a-z]{2,}|vegadrive\.[a-z]{2,}|dotflix\.[a-z]{2,}|flixcloud\.[a-z]{2,}|ravok\.buzz|streamtape\.[a-z]{2,}|voe\.[a-z]{2,}|luluvid\.[a-z]{2,}|vidara\.[a-z]{2,}|megacloud\.[a-z]{2,}|streamwish\.[a-z]{2,}|filemoon\.[a-z]{2,}|earnvids\.[a-z]{2,}|vidmoly\.[a-z]{2,}|workers\.dev)/[^\s"'<>\\]+""",
                    RegexOption.IGNORE_CASE
                )
                extraServerRegex.findAll("$pageHtml\n$playerHtml").forEach { match ->
                    val clean = match.value.replace("\\/", "/").replace("&amp;", "&").trim()
                        .trimEnd(',', ';', ')', ']', '}')
                    if (!isIgnoredOrAdUrl(clean)) {
                        val label = URI(clean).host?.removePrefix("www.")?.substringBefore(".")
                            ?.replaceFirstChar { it.uppercase() } ?: "Server"
                        serverList.putIfAbsent(clean, label)
                    }
                }

                val urlRegex = Regex("""https?:\\?/\\?/[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}(?:\\?/[^"'\s<>\\]+)""")
                urlRegex.findAll(playerHtml).forEach { match ->
                    val cleanUrl = match.value.replace("\\/", "/")
                    if (!cleanUrl.contains("hindidrama.net") &&
                        !cleanUrl.contains("googletagmanager") &&
                        !cleanUrl.contains("cloudflare") &&
                        !cleanUrl.contains("bancadeltempoidea") &&
                        !cleanUrl.contains("themoviedb") &&
                        !cleanUrl.contains("googleapis") &&
                        !cleanUrl.contains("gstatic") &&
                        !cleanUrl.contains("jsdelivr") &&
                        !cleanUrl.contains("w3.org")
                    ) {
                        val hostLabel = try {
                            URI(cleanUrl).host?.removePrefix("www.")?.substringBefore(".")?.replaceFirstChar { it.uppercase() } ?: "Server"
                        } catch (_: Exception) {
                            "Server"
                        }
                        serverList.putIfAbsent(cleanUrl, hostLabel)
                    }
                }

                for ((rawEmbedUrl, rawLabel) in serverList) {
                    val embedUrl = normalizeStreamTapeUrl(rawEmbedUrl)
                    val serverLabel = if (embedUrl.contains("streamtape.com", ignoreCase = true)) {
                        "StreamTape"
                    } else {
                        rawLabel
                    }

                    if (routeServerUrl(embedUrl, playerPageUrl, serverLabel, subtitleCallback, dedupCallback)) {
                        foundLinks = true
                        continue
                    }

                    try {
                        val embedOrigin = getOrigin(embedUrl)
                        val embedHeaders = mapOf(
                            "User-Agent" to userAgent,
                            "Referer" to playerPageUrl
                        )
                        val embedHtml = app.get(embedUrl, referer = playerPageUrl, headers = embedHeaders).text
                        val unpacked = JsUnpacker(embedHtml).unpack() ?: embedHtml

                        val decodedChunks = StringBuilder("$embedHtml\n$unpacked")
                        Regex("""["']([A-Za-z0-9+/=]{60,})["']""").findAll(embedHtml).forEach { b64Match ->
                            try {
                                val decoded = String(Base64.decode(b64Match.groupValues[1], Base64.DEFAULT))
                                if (decoded.contains("http")) {
                                    decodedChunks.append("\n").append(decoded)
                                }
                            } catch (_: Exception) {
                            }
                        }

                        val streamRegex = Regex(
                            """["'](https?://[^"'\s<>]+?\.(?:m3u8|mp4)(?:\?[^"'\s<>]*)?)["']""",
                            RegexOption.IGNORE_CASE
                        )
                        val streamUrl = streamRegex.findAll(decodedChunks.toString())
                            .map { it.groupValues[1].replace("\\/", "/") }
                            .firstOrNull { !it.contains("preview") && !it.contains("thumb") }

                        if (!streamUrl.isNullOrEmpty()) {
                            dedupCallback.invoke(
                                newExtractorLink(
                                    source = serverLabel,
                                    name = serverLabel,
                                    url = streamUrl
                                ) {
                                    this.referer = embedUrl
                                    this.quality = 0
                                    this.headers = mapOf(
                                        "User-Agent" to userAgent,
                                        "Referer" to embedUrl,
                                        "Origin" to embedOrigin
                                    )
                                }
                            )
                            foundLinks = true
                        }
                    } catch (_: Exception) {
                    }
                }
            } catch (_: Exception) {
            }
        }

        return foundLinks
    }

    // ---------------------------------------------------------
    // UNIFIED EXTRACTOR & SERVER ROUTER
    // ---------------------------------------------------------

    private suspend fun routeServerUrl(
        rawUrl: String,
        referer: String,
        qualityStr: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        if (isIgnoredOrAdUrl(rawUrl)) return false

        val normalizedUrl = normalizeStreamTapeUrl(rawUrl)
        val url = if (isXCloudHlsUrl(normalizedUrl) || isTeraBoxHost(normalizedUrl)) {
            normalizedUrl
        } else {
            resolveIntermediateUrl(normalizedUrl)
        }

        if (isXCloudHlsUrl(url)) {
            return emitXCloudHls(url, xcloudStreamReferer, callback)
        }

        val quality = getQualityFromName(qualityStr)
        val lower = url.lowercase()

        return when {
            isXCloudHost(url) -> {
                val found = extractXCloud(url, subtitleCallback, callback)
                if (!found) loadExtractor(url, referer, subtitleCallback, callback) else true
            }

            isTeraBoxHost(url) -> {
                extractTeraBox(url, referer, subtitleCallback, callback)
            }

            lower.contains("hubcloud") || lower.contains("hubcdn") || lower.contains("gamerxyt") -> {
                val hubLinks = hubCloudClient.collectLinks(url, qualityStr.ifBlank { referer }, subtitleCallback)
                hubLinks.forEach { callback.invoke(it) }
                KatServerLogic.extractHubCloudServers(url, qualityStr.ifBlank { referer }, callback)
                true
            }

            lower.contains("gdflix") || lower.contains("gdlink") -> {
                val gdLinks = gdFlixClient.collectLinks(url, referer, subtitleCallback)
                gdLinks.forEach { callback.invoke(it) }
                KatServerLogic.extractGdFlixServers("GDFlix", url, qualityStr.ifBlank { referer }, subtitleCallback, callback)
                true
            }

            lower.contains("multicloudlinks") -> {
                KatServerLogic.extractMultiCloudLinks(url, referer, subtitleCallback, callback)
                true
            }

            lower.contains("dlinstant") -> {
                KatServerLogic.extractDlInstant(url, referer, callback)
                true
            }

            lower.contains("howblogs") -> {
                KatServerLogic.extractHowBlogsRedirect(url, referer, subtitleCallback, callback)
                true
            }

            lower.contains("mcloud") -> {
                mCloudClient.getUrl(url, referer, subtitleCallback, callback)
                true
            }

            lower.contains("vegadrive") -> {
                vegaDriveClient.getUrl(url, referer, subtitleCallback, callback)
                true
            }

            lower.contains("dotflix") -> {
                dotflixClient.getUrl(url, referer, subtitleCallback, callback)
                true
            }

            lower.contains("flixcloud") -> {
                flixCloudClient.getUrl(url, referer, subtitleCallback, callback)
                true
            }

            lower.contains("ravok.buzz") -> {
                ravokBuzzClient.getUrl(url, referer, subtitleCallback, callback)
                true
            }

            lower.contains("hbplay.pages.dev") -> {
                KatServerLogic.extractHbPlay(url, quality, callback)
                true
            }

            lower.contains("fuckingfast.net") -> {
                KatServerLogic.extractFuckingFast(url, quality, callback)
                true
            }

            lower.contains("goflix") -> {
                KatServerLogic.extractGoFlixMirror(url, quality, subtitleCallback, callback)
                true
            }

            lower.contains("pixeldrain") -> {
                pixeldrainClient.getUrl(url, referer, subtitleCallback, callback)
                extractPixeldrain(url, quality, callback)
                true
            }

            lower.contains("drive.google.com") ||
                lower.contains("docs.google.com") ||
                lower.contains("drive.usercontent.google.com") -> {
                gDriveClient.getUrl(url, referer, subtitleCallback, callback)
                extractGDrive(url, subtitleCallback, callback)
                true
            }

            lower.contains("streamtape.com") -> {
                streamTapeClient.getUrl(url, referer, subtitleCallback, callback)
                true
            }

            lower.contains("voe.sx") || lower.contains("voe.to") || lower.contains("voe.co") -> {
                voeClient.getUrl(url, referer, subtitleCallback, callback)
                true
            }

            lower.contains("googleusercontent.com") || lower.contains("r2.dev") -> {
                callback(
                    newExtractorLink(
                        "Direct",
                        "Direct Stream",
                        url,
                        ExtractorLinkType.VIDEO
                    ) {
                        this.referer = referer
                    }
                )
                true
            }

            else -> {
                val loaded = loadExtractor(url, referer, subtitleCallback, callback) ||
                    loadExtractor(url, "$mainUrl/", subtitleCallback, callback) ||
                    loadExtractor(url, null, subtitleCallback, callback)

                if (!loaded) {
                    try {
                        val subDoc = app.get(url, headers = defaultHeaders + mapOf("Referer" to referer), interceptor = cfKiller).document
                        val nestedLinks = linkedSetOf<String>()

                        subDoc.select("a[href], button[data-href], a[data-href], iframe[src]").forEach { el ->
                            val candidate = el.attr("href")
                                .ifEmpty { el.attr("data-href") }
                                .ifEmpty { el.attr("data-url") }
                                .ifEmpty { el.attr("src") }
                                .replace("&amp;", "&")
                                .trim()
                            if (candidate.startsWith("http") && !isIgnoredOrAdUrl(candidate)) {
                                nestedLinks.add(candidate)
                            }
                        }

                        var anyNested = false
                        nestedLinks.toList().amap { subUrl: String ->
                            if (subUrl != url && routeServerUrl(subUrl, url, qualityStr, subtitleCallback, callback)) {
                                anyNested = true
                            }
                        }
                        anyNested
                    } catch (_: Exception) {
                        false
                    }
                } else {
                    true
                }
            }
        }
    }

    // ---------------------------------------------------------
    // TERABOX EXTRACTOR
    // ---------------------------------------------------------

    private suspend fun extractTeraBox(
        url: String,
        referer: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var found = false
        val emitted = mutableSetOf<String>()

        if (loadExtractor(url, referer, subtitleCallback, callback)) {
            found = true
        }

        val surl = Regex("""[?&]surl=([^&#]+)""", RegexOption.IGNORE_CASE)
            .find(url)?.groupValues?.getOrNull(1)?.trim()

        val tbHeaders = mapOf(
            "User-Agent" to defaultHeaders["User-Agent"].orEmpty(),
            "Accept" to "application/json, text/plain, */*",
            "Accept-Language" to "en-US,en;q=0.9",
            "Referer" to url
        )

        try {
            val resp = app.get(url, headers = defaultHeaders, referer = referer)
            val html = resp.text.replace("\\/", "/").replace("&amp;", "&")

            val streamRegex = Regex(
                """https?://[^\s"'<>\\]+(?:\.m3u8|\.mp4|dlink|stream)[^\s"'<>\\]*""",
                RegexOption.IGNORE_CASE
            )
            streamRegex.findAll(html).forEach { m ->
                val raw = m.value.trim().trimEnd(',', ';', ')', ']', '}')
                if (raw.startsWith("http") && emitted.add(raw)) {
                    val isHls = raw.substringBefore("?").lowercase().endsWith(".m3u8")
                    callback(
                        newExtractorLink(
                            source = "TeraBox",
                            name = if (isHls) "TeraBox HLS" else "TeraBox Stream",
                            url = raw,
                            type = if (isHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                        ) {
                            this.referer = url
                            this.headers = tbHeaders
                        }
                    )
                    found = true
                }
            }

            if (!surl.isNullOrBlank()) {
                val apiEndpoints = listOf(
                    "https://www.1024tera.com/api/shorturlinfo?surl=${URLEncoder.encode(surl, "UTF-8")}&root=1",
                    "https://www.1024tera.com/share/list?shorturl=${URLEncoder.encode(surl, "UTF-8")}&root=1&page=1&num=20"
                )
                for (api in apiEndpoints) {
                    try {
                        val apiResp = app.get(api, headers = tbHeaders, cookies = resp.cookies).text
                        val dlinks = Regex("""["'](?:dlink|fast_dlink|stream_url|url)["']\s*:\s*["'](https?://[^"']+)["']""")
                            .findAll(apiResp)
                            .map { it.groupValues[1].replace("\\/", "/").replace("&amp;", "&") }
                        for (dl in dlinks) {
                            if (emitted.add(dl)) {
                                callback(
                                    newExtractorLink(
                                        source = "TeraBox",
                                        name = "TeraBox Direct",
                                        url = dl,
                                        type = ExtractorLinkType.VIDEO
                                    ) {
                                        this.referer = url
                                        this.headers = tbHeaders
                                    }
                                )
                                found = true
                            }
                        }
                    } catch (_: Exception) {
                    }
                }
            }
        } catch (_: Exception) {
        }

        return found
    }

    // ---------------------------------------------------------
    // XCLOUD HLS & VIDEO EMITTERS
    // ---------------------------------------------------------

    private suspend fun emitXCloudHls(
        hlsUrl: String,
        refererUrl: String = xcloudStreamReferer,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        if (!isXCloudHlsUrl(hlsUrl)) return false

        val originUrl = try {
            val u = URI(refererUrl)
            "${u.scheme}://${u.host}"
        } catch (_: Exception) {
            "https://stream.xcloud1.lol"
        }

        callback(
            newExtractorLink(
                source = "XCloud",
                name = "XCloud Direct HLS",
                url = hlsUrl,
                type = ExtractorLinkType.M3U8
            ) {
                this.referer = refererUrl
                this.quality = Qualities.Unknown.value
                this.headers = mapOf(
                    "User-Agent" to defaultHeaders["User-Agent"].orEmpty(),
                    "Accept" to "*/*",
                    "Referer" to refererUrl,
                    "Origin" to originUrl
                )
            }
        )

        return true
    }

    private suspend fun emitXCloudVideoLink(
        rawUrl: String,
        label: String,
        refererUrl: String,
        sessionCookies: Map<String, String>,
        emittedUrls: MutableSet<String>,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val fullUrl = resolveRelativeUrl(refererUrl, rawUrl)
        if (isIgnoredOrAdUrl(fullUrl)) return false

        if (isXCloudHlsUrl(fullUrl)) {
            if (!emittedUrls.add(fullUrl)) return false
            return emitXCloudHls(fullUrl, refererUrl, callback)
        }

        var targetUrl = fullUrl
        var hops = 0
        while (hops < 4) {
            hops++
            try {
                val resp = app.get(
                    targetUrl,
                    headers = defaultHeaders,
                    referer = refererUrl,
                    cookies = sessionCookies,
                    allowRedirects = false
                )
                val loc = resp.headers["location"] ?: resp.headers["Location"]
                if (!loc.isNullOrBlank()) {
                    val next = resolveRelativeUrl(targetUrl, loc)
                    if (isIgnoredOrAdUrl(next) || next == targetUrl) break
                    targetUrl = next
                    if (isXCloudHlsUrl(targetUrl)) break
                    continue
                }
                break
            } catch (_: Exception) {
                break
            }
        }

        if (isIgnoredOrAdUrl(targetUrl) || !emittedUrls.add(targetUrl)) {
            return false
        }

        if (isXCloudHlsUrl(targetUrl)) {
            return emitXCloudHls(targetUrl, refererUrl, callback)
        }

        val cookieHeader = sessionCookies.entries.joinToString("; ") {
            "${it.key}=${it.value}"
        }

        callback(
            newExtractorLink(
                source = "XCloud",
                name = label,
                url = targetUrl,
                type = ExtractorLinkType.VIDEO
            ) {
                this.referer = refererUrl
                this.quality = Qualities.Unknown.value
                val headers = mutableMapOf(
                    "User-Agent" to defaultHeaders["User-Agent"].orEmpty(),
                    "Accept" to "*/*",
                    "Referer" to refererUrl
                )
                if (cookieHeader.isNotEmpty()) {
                    headers["Cookie"] = cookieHeader
                }
                this.headers = headers
            }
        )

        return true
    }

    // ---------------------------------------------------------
    // PIXELDRAIN
    // ---------------------------------------------------------

    private suspend fun extractPixeldrain(
        url: String,
        quality: Int = Qualities.Unknown.value,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val fileId = Regex("""/u/([a-zA-Z0-9]+)""").find(url)?.groupValues?.get(1)
            ?: Regex("""/api/file/([a-zA-Z0-9]+)""").find(url)?.groupValues?.get(1)
            ?: url.substringAfterLast("/").substringBefore("?")

        return if (fileId.isNotEmpty()) {
            val directApiUrl = "https://pixeldrain.com/api/file/$fileId"
            KatServerLogic.extractPixelDrain(url, quality, callback)
            callback(
                newExtractorLink(
                    source = "Pixeldrain",
                    name = "Pixeldrain",
                    url = directApiUrl,
                    type = ExtractorLinkType.VIDEO
                ) {
                    this.quality = quality
                }
            )
            true
        } else {
            false
        }
    }

    // ---------------------------------------------------------
    // GOOGLE DRIVE
    // ---------------------------------------------------------

    private suspend fun extractGDrive(
        url: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var found = false
        val emitted = mutableSetOf<String>()

        val fileId = Regex("""(?:/d/|id=)([a-zA-Z0-9_-]{15,})""")
            .find(url)?.groupValues?.get(1)

        if (!fileId.isNullOrEmpty()) {
            val gdriveHeaders = mapOf(
                "User-Agent" to defaultHeaders["User-Agent"].orEmpty(),
                "Referer" to "https://drive.google.com/",
                "Accept" to "*/*"
            )

            val candidateUrls = listOf(
                "https://drive.usercontent.google.com/u/0/uc?id=$fileId&export=download",
                "https://drive.usercontent.google.com/download?id=$fileId&export=download&confirm=t"
            )

            for (cand in candidateUrls) {
                var finalStreamUrl = cand
                try {
                    val resp = app.get(
                        cand,
                        headers = gdriveHeaders,
                        allowRedirects = false
                    )
                    val loc = resp.headers["location"] ?: resp.headers["Location"]
                    if (!loc.isNullOrBlank()) {
                        finalStreamUrl = resolveRelativeUrl(cand, loc)
                    } else {
                        val formAction = resp.document
                            .selectFirst("form[action]")
                            ?.absUrl("action")
                        if (!formAction.isNullOrBlank()) {
                            val params = resp.document
                                .select("form[action] input[name]")
                                .joinToString("&") { inp ->
                                    val k = URLEncoder.encode(inp.attr("name"), "UTF-8")
                                    val v = URLEncoder.encode(inp.attr("value"), "UTF-8")
                                    "$k=$v"
                                }
                            finalStreamUrl = if (params.isNotEmpty()) "$formAction?$params" else formAction
                        }
                    }
                } catch (_: Exception) {
                }

                if (emitted.add(finalStreamUrl)) {
                    callback(
                        newExtractorLink(
                            source = "GDrive",
                            name = "GDrive Download/Stream",
                            url = finalStreamUrl,
                            type = ExtractorLinkType.VIDEO
                        ) {
                            this.referer = "https://drive.google.com/"
                            this.quality = Qualities.P720.value
                            this.headers = gdriveHeaders
                        }
                    )
                    found = true
                }
            }
        }

        val extractorFound = loadExtractor(
            url,
            "https://drive.google.com/",
            subtitleCallback,
            callback
        )

        return found || extractorFound
    }

    // ---------------------------------------------------------
    // XCLOUD CONFIG PARSER & EXTRACTOR
    // ---------------------------------------------------------

    private fun extractXCloudConfigValue(html: String, key: String): String? {
        val escapedKey = Regex.escape(key)
        val patterns = listOf(
            Regex("""["']?$escapedKey["']?\s*:\s*["']((?:\\.|[^"'\\])+)["']""", RegexOption.IGNORE_CASE),
            Regex("""(?:var|let|const)\s+$escapedKey\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE),
            Regex("""$escapedKey\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        )

        for (pattern in patterns) {
            val value = pattern.find(html)?.groupValues?.getOrNull(1)
                ?.replace("\\/", "/")
                ?.replace("\\u0026", "&")
                ?.replace("\\u003d", "=")
                ?.replace("&amp;", "&")
                ?.trim()

            if (!value.isNullOrBlank() && value != "null" && value != "undefined") {
                return value
            }
        }

        return null
    }

    private suspend fun extractXCloud(
        url: String,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        var found = false
        val emittedUrls = mutableSetOf<String>()

        if (isXCloudHlsUrl(url)) {
            return emitXCloudHls(url, xcloudStreamReferer, callback)
        }

        try {
            val resolvedUrl = resolveIntermediateUrl(url)
            if (isXCloudHlsUrl(resolvedUrl)) {
                return emitXCloudHls(resolvedUrl, xcloudStreamReferer, callback)
            }

            val cleanPath = resolvedUrl
                .substringBefore("?")
                .substringBefore("#")
                .trimEnd('/')

            val mediaId = cleanPath
                .substringAfterLast("/")
                .removePrefix("stream_")
                .trim()

            val streamPages = linkedSetOf<String>()
            var baseCookies = emptyMap<String, String>()

            if (mediaId.isNotEmpty() && mediaId.length >= 6) {
                streamPages.add("https://stream.xcloud1.lol/$mediaId")
            }

            try {
                val landingResp = app.get(
                    resolvedUrl,
                    headers = defaultHeaders,
                    referer = xcloudReferer
                )

                val landingFinalUrl = landingResp.url.ifEmpty { resolvedUrl }
                baseCookies = landingResp.cookies
                streamPages.add(landingFinalUrl)

                landingResp.document.select("a[href], [data-href], [data-url]").forEach { el ->
                    val rawHref = when {
                        el.hasAttr("href") -> el.absUrl("href")
                        el.hasAttr("data-href") -> resolveRelativeUrl(landingFinalUrl, el.attr("data-href"))
                        el.hasAttr("data-url") -> resolveRelativeUrl(landingFinalUrl, el.attr("data-url"))
                        else -> ""
                    }

                    if (rawHref.isBlank() || isIgnoredOrAdUrl(rawHref)) return@forEach

                    when {
                        rawHref.contains("stream.xcloud", ignoreCase = true) ||
                            rawHref.contains("/stream_", ignoreCase = true) -> {
                            streamPages.add(rawHref)
                        }

                        rawHref.contains("/apis/cloud/redirect/", ignoreCase = true) ||
                            rawHref.contains("/apis/cloud2/redirect/", ignoreCase = true) ||
                            rawHref.contains("/apis/redirect/", ignoreCase = true) -> {
                            val btnLabel = el.text().trim().ifEmpty { "XCloud Direct" }
                            if (
                                emitXCloudVideoLink(
                                    rawHref,
                                    btnLabel,
                                    landingFinalUrl,
                                    baseCookies,
                                    emittedUrls,
                                    callback
                                )
                            ) {
                                found = true
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                streamPages.add(resolvedUrl)
            }

            if (mediaId.isNotEmpty() && mediaId.length >= 6) {
                streamPages.add("https://xcloud.tattoo/stream_$mediaId")
                streamPages.add("https://xcloud1.lol/stream_$mediaId")
            }

            for (pageUrl in streamPages) {
                try {
                    val resp = app.get(
                        pageUrl,
                        headers = defaultHeaders,
                        referer = xcloudReferer,
                        cookies = baseCookies
                    )

                    val finalPlayerUrl = resp.url.ifEmpty { pageUrl }
                    val playerCookies = baseCookies + resp.cookies

                    val html = resp.text
                        .replace("\\/", "/")
                        .replace("&amp;", "&")
                        .replace("\\u0026", "&")
                        .replace("\\u003d", "=")

                    val subtitleRegex = Regex(
                        """"lang"\s*:\s*"([^"]+)"[^}]*?"tgid"\s*:\s*(\d+)""",
                        RegexOption.IGNORE_CASE
                    )

                    subtitleRegex.findAll(html).forEach { match ->
                        subtitleCallback(
                            SubtitleFile(
                                match.groupValues[1],
                                "https://sub.xcloud.icu/${match.groupValues[2]}"
                            )
                        )
                    }

                    val workerDomains = Regex(
                        """https?://[a-zA-Z0-9.-]+\.workers\.dev""",
                        RegexOption.IGNORE_CASE
                    ).findAll(html)
                        .map { it.value.trimEnd('/') }
                        .distinct()
                        .toList()

                    val hlsLinks = linkedSetOf<String>()

                    val hlsConfigKeys = listOf(
                        "hlsUrl",
                        "photosHlsUrl",
                        "HLS_URL",
                        "PHOTOS_HLS_URL"
                    )

                    for (key in hlsConfigKeys) {
                        val rawVal = extractXCloudConfigValue(html, key) ?: continue
                        if (rawVal.startsWith("http://") || rawVal.startsWith("https://")) {
                            hlsLinks.add(rawVal)
                        } else if (rawVal.startsWith("/hls/") || rawVal.startsWith("/m3u8/")) {
                            if (workerDomains.isNotEmpty()) {
                                workerDomains.forEach { domain ->
                                    hlsLinks.add("$domain$rawVal")
                                }
                            } else {
                                hlsLinks.add(resolveRelativeUrl(finalPlayerUrl, rawVal))
                            }
                        }
                    }

                    val hlsPatterns = listOf(
                        Regex(
                            """https?://[a-zA-Z0-9.-]+\.workers\.dev/(?:hls|m3u8)/[^\s"'<>\\]+""",
                            RegexOption.IGNORE_CASE
                        ),
                        Regex(
                            """https?://[^\s"'<>\\]+\.m3u8(?:\?[^\s"'<>\\]*)?""",
                            RegexOption.IGNORE_CASE
                        ),
                        Regex(
                            """(?:src|file|source|url|hls|playlist)\s*[:=]\s*["'](https?://[^"']+)["']""",
                            RegexOption.IGNORE_CASE
                        )
                    )

                    hlsPatterns.forEach { pattern ->
                        pattern.findAll(html).forEach { match ->
                            val candidate = if (
                                match.groupValues.size > 1 &&
                                match.groupValues[1].startsWith("http")
                            ) {
                                match.groupValues[1]
                            } else {
                                match.value
                            }
                                .replace("\\/", "/")
                                .replace("&amp;", "&")
                                .trim()
                                .trimEnd(',', ';', ')', ']', '}')

                            if (isXCloudHlsUrl(candidate)) {
                                hlsLinks.add(candidate)
                            }
                        }
                    }

                    for (hlsUrl in hlsLinks) {
                        if (emittedUrls.add(hlsUrl)) {
                            if (emitXCloudHls(hlsUrl, finalPlayerUrl, callback)) {
                                found = true
                            }
                        }
                    }

                    val videoConfigKeys = listOf(
                        "primaryUrl" to "XCloud Server 1",
                        "PRIMARY_URL" to "XCloud Server 1",
                        "wasabiUrl" to "XCloud Server 2",
                        "WASABI_URL" to "XCloud Server 2"
                    )

                    for ((key, label) in videoConfigKeys) {
                        val rawVal = extractXCloudConfigValue(html, key) ?: continue
                        if (
                            emitXCloudVideoLink(
                                rawVal,
                                label,
                                finalPlayerUrl,
                                playerCookies,
                                emittedUrls,
                                callback
                            )
                        ) {
                            found = true
                        }
                    }
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }

        return found
    }
}

