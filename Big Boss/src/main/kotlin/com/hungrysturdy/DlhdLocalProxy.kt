package com.hungrysturdy

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPInputStream
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

data class DlhdLoaderConfig(
    val source: URI,
    val channel: String
)

class DlhdLocalProxy private constructor(
    private val source: URI,
    val channel: String,
    private val embedUrl: String,
    private val headers: Map<String, String>
) {
    private enum class ResourceKind { PLAYLIST, SEGMENT, ENCRYPTED_SEGMENT, BINARY }
    private data class Resource(val uri: URI, val kind: ResourceKind)
    private data class TokenData(val token: String, val playKey: ByteArray?, val renewAtMs: Long)

    @Volatile private var closed = false
    private var serverSocket: ServerSocket? = null
    private val executor = Executors.newCachedThreadPool()

    private val tokenLock = Any()
    @Volatile private var cachedToken: TokenData? = null

    private val resourceLock = Any()
    private val resources = LinkedHashMap<String, Resource>()
    private val pathsByResource = HashMap<String, String>()
    private val nextResourceId = AtomicInteger(0)

    fun start(): String {
        val initialPlaylist = fetchPlaylist(source)
        requirePlaylistBody(initialPlaylist.body)

        val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        serverSocket = socket
        synchronized(resourceLock) {
            resources["/index.m3u8"] = Resource(initialPlaylist.finalUri, ResourceKind.PLAYLIST)
        }

        executor.execute {
            while (!closed && !socket.isClosed) {
                try {
                    val client = socket.accept()
                    executor.execute { handleClient(client) }
                } catch (_: Exception) {
                    if (closed) break
                }
            }
        }
        return "http://127.0.0.1:${socket.localPort}/index.m3u8"
    }

    fun close() {
        closed = true
        runCatching { serverSocket?.close() }
        executor.shutdownNow()
        synchronized(resourceLock) {
            resources.clear()
            pathsByResource.clear()
        }
    }

    private data class HttpRes(val code: Int, val body: ByteArray, val finalUri: URI)

    private fun httpGet(
        uri: URI,
        extraHeaders: Map<String, String> = emptyMap(),
        timeoutMs: Int = 25_000
    ): HttpRes {
        val conn = (URL(uri.toString()).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            instanceFollowRedirects = true
            for ((k, v) in headers) setRequestProperty(k, v)
            for ((k, v) in extraHeaders) setRequestProperty(k, v)
        }
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val bytes = stream.use { it.readBytes() }
            val finalUri = runCatching { conn.url.toURI() }.getOrDefault(uri)
            HttpRes(code, bytes, finalUri)
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchToken(refresh: Boolean = false): TokenData {
        synchronized(tokenLock) {
            val current = cachedToken
            if (!refresh && current != null && System.currentTimeMillis() < current.renewAtMs) {
                return current
            }

            if (refresh) invalidateSessionTicket()

            // Try with cached session ticket first; if 403/failed, solve fresh ticket in headless WebView
            for (attempt in 0..1) {
                val ticket = if (attempt == 0) {
                    getValidSessionTicket()
                } else {
                    solveViaWebView(
                        embedUrl = embedUrl,
                        referer = headers["Referer"] ?: "https://dlhd.st/",
                        userAgent = headers["User-Agent"] ?: DEFAULT_UA
                    ).ticket
                }

                val tokenBase = source.resolve("/api/playlist-token")
                val query = buildString {
                    append("slug=").append(URLEncoder.encode(channel, "UTF-8"))
                    if (!ticket.isNullOrBlank()) {
                        append("&tk=").append(URLEncoder.encode(ticket, "UTF-8"))
                    }
                }
                val tokenUri = URI(
                    tokenBase.scheme,
                    tokenBase.authority,
                    tokenBase.path,
                    query,
                    null
                )

                val res = httpGet(tokenUri, mapOf("Cache-Control" to "no-cache"), timeoutMs = 10_000)
                if (res.code !in 200..299) {
                    if (attempt == 0 && appContext != null) {
                        invalidateSessionTicket()
                        continue
                    }
                    error("DLHD token HTTP ${res.code}")
                }

                val json = JSONObject(String(res.body, Charsets.UTF_8))
                val token = json.optString("token", "").trim()
                if (token.isEmpty()) {
                    if (attempt == 0 && appContext != null) {
                        invalidateSessionTicket()
                        continue
                    }
                    error("Empty DLHD token")
                }

                val ttl = json.optInt("ttl", 120).coerceAtLeast(10)
                val kRaw = json.optString("k", "").trim()
                val playKey = if (kRaw.isNotEmpty()) {
                    val decoded = b64UrlDecode(kRaw)
                    if (decoded.size !in listOf(16, 24, 32)) error("Invalid DLHD play key length")
                    decoded
                } else null

                val fresh = TokenData(token, playKey, System.currentTimeMillis() + ttl * 500L)
                cachedToken = fresh
                return fresh
            }
            error("DLHD token failed")
        }
    }

    private fun appendQuery(uri: URI, params: Map<String, String>): URI {
        val existing = uri.rawQuery?.takeIf { it.isNotBlank() }
        val extra = params.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        val query = if (existing != null) "$existing&$extra" else extra
        return URI(uri.scheme, uri.authority, uri.path, query, uri.fragment)
    }

    private fun fetchPlaylist(uri: URI): HttpRes {
        for (attempt in 0..1) {
            val tok = fetchToken(refresh = attempt > 0)
            val signed = appendQuery(
                uri,
                mapOf("t" to tok.token, "_" to System.currentTimeMillis().toString())
            )
            val res = httpGet(signed, mapOf("Cache-Control" to "no-cache"), timeoutMs = 25_000)
            if (res.code == 403 && attempt == 0) continue
            if (res.code !in 200..299) error("DLHD playlist HTTP ${res.code}")

            val playKey = tok.playKey
            if (playKey != null) {
                val text = String(res.body, Charsets.UTF_8)
                if (!text.contains("://")) {
                    val decrypted = decryptDlhdPlaylist(text, playKey)
                    return HttpRes(res.code, decrypted.toByteArray(Charsets.UTF_8), res.finalUri)
                }
            }
            return res
        }
        error("DLHD playlist authorization failed")
    }

    private fun requirePlaylistBody(bytes: ByteArray) {
        val text = String(bytes, Charsets.UTF_8).trimStart()
        if (!text.startsWith("#EXTM3U") ||
            !(text.contains("#EXTINF") || text.contains("#EXT-X-STREAM-INF"))
        ) {
            error("Invalid DLHD playlist")
        }
    }

    private fun register(uri: URI, kind: ResourceKind): String {
        synchronized(resourceLock) {
            val key = "${kind.name}:$uri"
            pathsByResource[key]?.let { existing ->
                val res = resources.remove(existing)
                if (res != null) resources[existing] = res
                return existing
            }
            val ext = when (kind) {
                ResourceKind.PLAYLIST -> "m3u8"
                ResourceKind.SEGMENT, ResourceKind.ENCRYPTED_SEGMENT -> "ts"
                ResourceKind.BINARY -> "bin"
            }
            val path = "/media/${nextResourceId.getAndIncrement()}.$ext"
            resources[path] = Resource(uri, kind)
            pathsByResource[key] = path

            if (pathsByResource.size > 2048) {
                val oldest = resources.keys.firstOrNull { it != "/index.m3u8" }
                if (oldest != null) {
                    val removed = resources.remove(oldest)
                    if (removed != null) pathsByResource.remove("${removed.kind.name}:${removed.uri}")
                }
            }
            return path
        }
    }

    private fun rewritePlaylist(body: String, base: URI): String {
        var nextIsPlaylist = false
        var encrypted = false
        val uriAttrRegex = Regex("""URI="([^"]+)"""")
        val noMethodRegex = Regex("""METHOD=NONE(?:,|$)""")

        return body.lineSequence().map { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return@map line
            if (trimmed.startsWith("#")) {
                if (trimmed.startsWith("#EXT-X-KEY:")) {
                    encrypted = !noMethodRegex.containsMatchIn(trimmed)
                }
                if (trimmed.startsWith("#EXT-X-STREAM-INF:")) nextIsPlaylist = true
                val kind = when {
                    trimmed.startsWith("#EXT-X-MEDIA:") ||
                        trimmed.startsWith("#EXT-X-I-FRAME-STREAM-INF:") ||
                        trimmed.startsWith("#EXT-X-RENDITION-REPORT:") -> ResourceKind.PLAYLIST
                    trimmed.startsWith("#EXT-X-PART:") ||
                        trimmed.startsWith("#EXT-X-PRELOAD-HINT:") ->
                        if (encrypted) ResourceKind.ENCRYPTED_SEGMENT else ResourceKind.SEGMENT
                    else -> ResourceKind.BINARY
                }
                return@map uriAttrRegex.replace(line) { m ->
                    val resolved = base.resolve(m.groupValues[1])
                    """URI="${register(resolved, kind)}""""
                }
            }
            val resolved = base.resolve(trimmed)
            val kind = if (nextIsPlaylist || (resolved.path?.endsWith(".m3u8", true) == true)) {
                ResourceKind.PLAYLIST
            } else if (encrypted) {
                ResourceKind.ENCRYPTED_SEGMENT
            } else {
                ResourceKind.SEGMENT
            }
            nextIsPlaylist = false
            register(resolved, kind)
        }.joinToString("\n")
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.ISO_8859_1))
            val requestLine = reader.readLine() ?: return
            while (true) {
                val h = reader.readLine()
                if (h.isNullOrEmpty()) break
            }

            val parts = requestLine.split(" ")
            val method = parts.getOrNull(0)?.uppercase() ?: return
            val rawTarget = parts.getOrNull(1) ?: return
            val path = rawTarget.substringBefore("?")
            val out = s.getOutputStream()

            if (method != "GET" && method != "HEAD") {
                out.write("HTTP/1.1 405 Method Not Allowed\r\nConnection: close\r\n\r\n".toByteArray())
                return
            }

            val resource = synchronized(resourceLock) { resources[path] }
            if (resource == null || closed) {
                out.write("HTTP/1.1 404 Not Found\r\nConnection: close\r\n\r\n".toByteArray())
                return
            }

            try {
                val isPlaylist = resource.kind == ResourceKind.PLAYLIST
                val upstream = if (isPlaylist) {
                    fetchPlaylist(resource.uri)
                } else {
                    httpGet(resource.uri, timeoutMs = 25_000)
                }
                if (upstream.code !in 200..299) error("Upstream HTTP ${upstream.code}")

                val payload: ByteArray = when {
                    isPlaylist -> {
                        requirePlaylistBody(upstream.body)
                        rewritePlaylist(
                            String(upstream.body, Charsets.UTF_8),
                            upstream.finalUri
                        ).toByteArray(Charsets.UTF_8)
                    }
                    resource.kind == ResourceKind.SEGMENT -> unwrapDlhdSegment(upstream.body)
                    else -> upstream.body
                }

                val contentType = if (isPlaylist) "application/vnd.apple.mpegurl" else "application/octet-stream"
                val headerBlock = buildString {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: $contentType\r\n")
                    append("Content-Length: ${payload.size}\r\n")
                    append("Cache-Control: no-store\r\n")
                    append("Connection: close\r\n\r\n")
                }
                out.write(headerBlock.toByteArray(Charsets.ISO_8859_1))
                if (method != "HEAD") out.write(payload)
                out.flush()
            } catch (_: Exception) {
                runCatching {
                    out.write("HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\n\r\n".toByteArray())
                    out.flush()
                }
            }
        }
    }

    companion object {
        private const val DEFAULT_UA =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/136.0.0.0 Safari/537.36"
        private const val TICKET_MARGIN_MS = 120_000L

        @Volatile var appContext: Context? = null
        @Volatile private var activeProxy: DlhdLocalProxy? = null

        private val sessionTicketLock = Any()
        @Volatile private var sessionTicketValue: String? = null
        @Volatile private var sessionTicketExpiryMs: Long = 0L

        private data class BrowserSolveResult(
            val ticket: String?,
            val config: DlhdLoaderConfig?
        )

        private fun getValidSessionTicket(): String? {
            synchronized(sessionTicketLock) {
                val value = sessionTicketValue ?: return null
                return if (System.currentTimeMillis() + TICKET_MARGIN_MS < sessionTicketExpiryMs) {
                    value
                } else {
                    sessionTicketValue = null
                    sessionTicketExpiryMs = 0L
                    null
                }
            }
        }

        private fun cacheSessionTicket(raw: String) {
            val clean = raw.trim()
            if (clean.isEmpty()) return
            val now = System.currentTimeMillis()
            val epochSec = Regex("""^(\d{10})""").find(clean)?.groupValues?.get(1)?.toLongOrNull()
            val expiryMs = if (epochSec != null) epochSec * 1000L else (now + 240_000L)
            synchronized(sessionTicketLock) {
                sessionTicketValue = clean
                sessionTicketExpiryMs = expiryMs
            }
        }

        private fun invalidateSessionTicket() {
            synchronized(sessionTicketLock) {
                sessionTicketValue = null
                sessionTicketExpiryMs = 0L
            }
        }

        fun startFromEmbed(
            html: String,
            pageUrl: String,
            headers: Map<String, String>
        ): String? {
            var config = parseLoaderConfig(html, pageUrl)

            // If HTML was behind a JS challenge (no SRC/CHANNEL yet), try solving via headless WebView
            if (config == null && appContext != null && !html.contains("<iframe", ignoreCase = true) &&
                !html.contains(".m3u8", ignoreCase = true)
            ) {
                val solved = solveViaWebView(
                    embedUrl = pageUrl,
                    referer = headers["Referer"] ?: "https://dlhd.st/",
                    userAgent = headers["User-Agent"] ?: DEFAULT_UA
                )
                config = solved.config
            }

            val validConfig = config ?: return null
            return runCatching {
                activeProxy?.close()
                val proxy = DlhdLocalProxy(validConfig.source, validConfig.channel, pageUrl, headers)
                val url = proxy.start()
                activeProxy = proxy
                url
            }.getOrNull()
        }

        @SuppressLint("SetJavaScriptEnabled")
        private fun solveViaWebView(
            embedUrl: String,
            referer: String,
            userAgent: String
        ): BrowserSolveResult {
            val ctx = appContext ?: return BrowserSolveResult(null, null)
            if (Looper.myLooper() == Looper.getMainLooper()) {
                return BrowserSolveResult(getValidSessionTicket(), null)
            }

            val latch = CountDownLatch(1)
            var capturedTicket: String? = null
            var capturedConfig: DlhdLoaderConfig? = null
            val mainHandler = Handler(Looper.getMainLooper())

            val pollJs = """
                (function() {
                    try {
                        var tk = (typeof window.TICKET === 'string' && window.TICKET) ? window.TICKET : '';
                        var src = (typeof SRC === 'string') ? SRC : '';
                        var edge = (typeof EDGE === 'string') ? EDGE : '';
                        var ch = (typeof CHANNEL === 'string') ? CHANNEL : '';
                        var rs = document.readyState || '';
                        return JSON.stringify({tk: tk, src: src, edge: edge, channel: ch, rs: rs});
                    } catch (e) {
                        return '';
                    }
                })();
            """.trimIndent()

            mainHandler.post {
                var webView: WebView? = null
                var finished = false

                fun cleanup() {
                    if (finished) return
                    finished = true
                    runCatching {
                        webView?.stopLoading()
                        webView?.loadUrl("about:blank")
                        webView?.destroy()
                    }
                    webView = null
                    latch.countDown()
                }

                try {
                    val wv = WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = true
                        settings.cacheMode = WebSettings.LOAD_NO_CACHE
                        settings.userAgentString = userAgent
                        webViewClient = object : WebViewClient() {}
                    }
                    webView = wv
                    wv.loadUrl(embedUrl, mapOf("Referer" to referer))

                    val deadline = System.currentTimeMillis() + 20_000L
                    val pollRunnable = object : Runnable {
                        override fun run() {
                            if (finished) return
                            if (System.currentTimeMillis() >= deadline) {
                                cleanup()
                                return
                            }
                            wv.evaluateJavascript(pollJs) { raw ->
                                if (finished) return@evaluateJavascript
                                val jsonStr = unquoteJsString(raw)
                                if (jsonStr.startsWith("{")) {
                                    runCatching {
                                        val obj = JSONObject(jsonStr)
                                        val tk = obj.optString("tk", "").trim()
                                        if (tk.isNotEmpty()) {
                                            capturedTicket = tk
                                            cacheSessionTicket(tk)
                                        }
                                        val cfg = validateLoaderConfig(
                                            obj.optString("src", ""),
                                            obj.optString("edge", ""),
                                            obj.optString("channel", ""),
                                            embedUrl
                                        )
                                        if (cfg != null) capturedConfig = cfg
                                    }
                                }
                                if (capturedTicket != null) {
                                    cleanup()
                                } else {
                                    mainHandler.postDelayed(this, 500L)
                                }
                            }
                        }
                    }
                    mainHandler.postDelayed(pollRunnable, 1200L)
                } catch (_: Exception) {
                    cleanup()
                }
            }

            runCatching { latch.await(22, TimeUnit.SECONDS) }
            return BrowserSolveResult(capturedTicket ?: getValidSessionTicket(), capturedConfig)
        }

        private fun unquoteJsString(raw: String?): String {
            if (raw.isNullOrBlank() || raw == "null") return ""
            return runCatching {
                JSONObject("""{"v":$raw}""").optString("v", "")
            }.getOrDefault("")
        }

        fun parseLoaderConfig(html: String, pageUrl: String): DlhdLoaderConfig? {
            fun findConst(name: String): String? =
                Regex("""(?:const|let|var|window\.)\s*$name\s*=\s*['"]([^'"]+)['"]""")
                    .find(html)?.groupValues?.get(1)?.trim()
                    ?: Regex("""['"]$name['"]\s*[:=]\s*['"]([^'"]+)['"]""")
                        .find(html)?.groupValues?.get(1)?.trim()

            return validateLoaderConfig(
                findConst("SRC"),
                findConst("EDGE"),
                findConst("CHANNEL"),
                pageUrl
            )
        }

        private fun validateLoaderConfig(
            srcRaw: String?,
            edgeRaw: String?,
            channelRaw: String?,
            pageUrl: String
        ): DlhdLoaderConfig? {
            val src = srcRaw?.trim().orEmpty()
            val edge = edgeRaw?.trim().orEmpty()
            val channel = channelRaw?.trim().orEmpty()
            if (src.isEmpty() || channel.isEmpty()) return null

            val sourceUri = runCatching {
                if (edge.isNotEmpty() && !src.startsWith("http")) URI(edge).resolve(src)
                else URI(pageUrl).resolve(src)
            }.getOrNull() ?: return null

            if (sourceUri.scheme !in listOf("http", "https") || sourceUri.host.isNullOrBlank()) return null

            if (edge.isNotEmpty()) {
                val edgeUri = runCatching { URI(edge) }.getOrNull() ?: return null
                if (edgeUri.scheme !in listOf("http", "https") || edgeUri.authority != sourceUri.authority) {
                    return null
                }
            }
            return DlhdLoaderConfig(sourceUri, channel)
        }

        fun b64UrlDecode(value: String): ByteArray =
            Base64.decode(value.trim(), Base64.URL_SAFE or Base64.NO_WRAP)

        fun decryptDlhdPlaylist(body: String, key: ByteArray): String {
            val cipher = Cipher.getInstance("AES/CTR/NoPadding")
            val keySpec = SecretKeySpec(key, "AES")
            val seqRegex = Regex("""^#EXT-X-MEDIA-SEQUENCE:\s*(\d+)""")
            val out = StringBuilder()
            var sequence = 0L

            for (rawLine in body.lineSequence()) {
                val trimmed = rawLine.trim()
                if (trimmed.isEmpty()) continue
                if (trimmed.startsWith("#")) {
                    seqRegex.find(trimmed)?.groupValues?.get(1)?.toLongOrNull()?.let { sequence = it }
                    out.append(trimmed).append('\n')
                    continue
                }
                val counter = ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN).apply {
                    putLong(8, sequence)
                }.array()
                cipher.init(Cipher.DECRYPT_MODE, keySpec, IvParameterSpec(counter))
                val plain = cipher.doFinal(b64UrlDecode(trimmed))
                out.append(String(plain, Charsets.UTF_8)).append('\n')
                sequence++
            }
            return out.toString()
        }

        fun unwrapDlhdSegment(bytes: ByteArray): ByteArray {
            fun isTs(data: ByteArray, offset: Int = 0): Boolean =
                offset + 188 < data.size &&
                    data[offset] == 0x47.toByte() &&
                    data[offset + 188] == 0x47.toByte()

            fun checked(payload: ByteArray): ByteArray {
                if (!isTs(payload)) error("Invalid DLHD TS payload")
                return payload
            }

            fun gunzip(data: ByteArray): ByteArray =
                GZIPInputStream(ByteArrayInputStream(data)).use { it.readBytes() }

            fun tagAt(offset: Int, len: Int): String =
                String(bytes, offset, len, Charsets.ISO_8859_1)

            fun u32LE(offset: Int): Long =
                ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL

            fun u32BE(data: ByteArray, offset: Int): Long =
                ByteBuffer.wrap(data, offset, 4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL

            if (isTs(bytes)) return bytes

            if (bytes.size >= 12 && tagAt(0, 4) == "RIFF" && tagAt(8, 4) == "WEBP") {
                var offset = 12
                while (offset + 8 <= bytes.size) {
                    val tag = tagAt(offset, 4)
                    val size = u32LE(offset + 4).toInt()
                    offset += 8
                    if (size < 0 || size > bytes.size - offset) break
                    if (tag == "EXIF") {
                        return checked(bytes.copyOfRange(offset, offset + size))
                    }
                    offset += size + (size and 1)
                }
                error("DLHD WebP has no TS payload")
            }

            val pngSig = byteArrayOf(137.toByte(), 80, 78, 71, 13, 10, 26, 10)
            if (bytes.size >= 8 && pngSig.indices.all { bytes[it] == pngSig[it] }) {
                var offset = 8
                while (offset + 12 <= bytes.size) {
                    val size = u32BE(bytes, offset).toInt()
                    if (size < 0 || size > bytes.size - offset - 12) break
                    val tag = tagAt(offset + 4, 4)
                    offset += size + 12
                    if (tag == "IEND") {
                        if (isTs(bytes, offset)) return checked(bytes.copyOfRange(offset, bytes.size))
                        break
                    }
                }
                val opts = BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                    inPremultiplied = false
                }
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                    ?: error("Invalid DLHD PNG")
                try {
                    val pixels = IntArray(bmp.width * bmp.height)
                    bmp.getPixels(pixels, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                    val rgb = ByteArray(pixels.size * 3)
                    var idx = 0
                    for (p in pixels) {
                        rgb[idx++] = ((p shr 16) and 0xFF).toByte()
                        rgb[idx++] = ((p shr 8) and 0xFF).toByte()
                        rgb[idx++] = (p and 0xFF).toByte()
                    }
                    if (rgb.size >= 12 && String(rgb, 0, 8, Charsets.ISO_8859_1) == "TIKTIKPX") {
                        val size = u32BE(rgb, 8).toInt()
                        if (size in 1..(rgb.size - 12)) {
                            return checked(gunzip(rgb.copyOfRange(12, 12 + size)))
                        }
                    }
                } finally {
                    bmp.recycle()
                }
                error("DLHD PNG has no TS payload")
            }

            for (marker in listOf("TIKTIKRAW", "TIKTIKTSGZ")) {
                val sig = marker.toByteArray(Charsets.US_ASCII)
                for (offset in 0 until (bytes.size - sig.size)) {
                    var matched = true
                    for (i in sig.indices) {
                        if (bytes[offset + i] != sig[i]) {
                            matched = false
                            break
                        }
                    }
                    if (!matched) continue
                    val payload = bytes.copyOfRange(offset + sig.size, bytes.size)
                    return checked(if (marker == "TIKTIKRAW") payload else gunzip(payload))
                }
            }

            for (offset in 0 until (bytes.size - 188)) {
                if (isTs(bytes, offset)) return checked(bytes.copyOfRange(offset, bytes.size))
            }
            error("DLHD segment has no TS payload")
        }
    }
}


