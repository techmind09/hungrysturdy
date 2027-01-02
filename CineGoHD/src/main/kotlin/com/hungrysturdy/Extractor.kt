package com.hungrysturdy

import android.util.Base64
import android.util.Log
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ArrayNode
import com.fasterxml.jackson.databind.node.ObjectNode
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.USER_AGENT
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

private const val EXTRACTOR_TAG = "CineGoHDExtractor"

open class Play4uExtractor : ExtractorApi() {
    override val name = "CineGoHD"
    override val mainUrl = "https://play4u.org"
    override val requiresReferer = false

    private val sealPrefix = "pa!~"
    private val defaultSealKey = "pa4u-stream-seal-v1"
    private val lockSalt =
        "f7329be5140bfa12d1865b74cb5b39a310bf83344e86a977dce89065d549f926"
    private val sealKeyPattern = Regex("""window\.__PA_SEAL_KEY__\s*=\s*"([^"]*)"""")
    private val lockMapper = ObjectMapper()

    private fun unseal(value: String?, key: String = defaultSealKey): String {
        if (value.isNullOrBlank()) return ""
        if (!value.startsWith(sealPrefix)) return value
        val b64 = value.substring(sealPrefix.length)
            .replace('-', '+')
            .replace('_', '/')
            .let { s ->
                when (s.length % 4) {
                    1 -> return ""
                    2 -> "$s=="
                    3 -> "$s="
                    else -> s
                }
            }
        return try {
            val raw = Base64.decode(b64, Base64.DEFAULT)
            val kb = key.toByteArray(Charsets.UTF_8)
            val sb = StringBuilder(raw.size)
            for (i in raw.indices) {
                val c = (raw[i].toInt() and 0xFF) xor (kb[i % kb.size].toInt() and 0xFF)
                sb.append(c.toChar())
            }
            val text = sb.toString()
            if (text.isEmpty() || text.any { it.code < 0x20 || it.code > 0x7E }) "" else text
        } catch (_: Exception) {
            ""
        }
    }

    private fun sealKeyOf(html: String): String {
        val match = sealKeyPattern.find(html)?.groupValues?.getOrNull(1)?.trim()
        return if (match.isNullOrEmpty()) defaultSealKey else match
    }

    private fun extractWindowVar(html: String, varName: String): String? {
        val marker = "window.$varName = "
        val at = html.indexOf(marker)
        if (at < 0) return null
        var start = html.indexOf('=', at) + 1
        while (start < html.length && html[start].isWhitespace()) start++
        if (start >= html.length || html[start] != '{') return null

        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until html.length) {
            val c = html[i]
            if (escaped) {
                escaped = false
                continue
            }
            when (c) {
                '\\' -> escaped = true
                '"' -> inString = !inString
                '{', '[' -> if (!inString) depth++
                '}', ']' -> if (!inString) {
                    depth--
                    if (depth == 0) return html.substring(start, i + 1)
                }
            }
        }
        return null
    }

    private fun sha256(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    private fun hexToBytes(hex: String?): ByteArray? {
        val clean = hex?.trim().orEmpty()
        if (clean.isEmpty() || clean.length % 2 != 0) return null
        return try {
            ByteArray(clean.length / 2) { i ->
                clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun solveLock(box: JSONObject): Int? {
        val s = box.optString("s", "").takeIf { it.isNotEmpty() } ?: return null
        val target = hexToBytes(box.optString("c", null)) ?: return null
        val limit = if (box.has("m") && !box.isNull("m")) box.optInt("m", -1) else -1
        if (limit < 0) return null

        for (n in 0..limit) {
            if (sha256("$s$n".toByteArray(Charsets.UTF_8)).contentEquals(target)) return n
        }
        return null
    }

    private fun unlock(box: JSONObject?): List<Pair<List<JsonNode>, JsonNode>> {
        if (box == null || box.optInt("v", 0) != 2) return emptyList()
        val solution = solveLock(box) ?: return emptyList()
        val encoded = box.optString("b", "").takeIf { it.isNotEmpty() } ?: return emptyList()
        val data = try {
            java.util.Base64.getDecoder().decode(encoded)
        } catch (_: Exception) {
            return emptyList()
        }
        val s = box.optString("s", "")
        val key = sha256("$s:$solution:$lockSalt".toByteArray(Charsets.UTF_8))
        val plain = ByteArray(data.size)
        var block = 0
        while (block * 32 < data.size) {
            val idxBytes = ByteArray(4) { i -> (block ushr ((3 - i) * 8)).toByte() }
            val mask = sha256(key + idxBytes)
            for (i in 0 until 32) {
                val at = block * 32 + i
                if (at < data.size) plain[at] = (data[at].toInt() xor mask[i].toInt()).toByte()
            }
            block++
        }
        var end = plain.size
        while (end > 0 && plain[end - 1].toInt() == 0) end--
        val tree = try {
            lockMapper.readTree(String(plain, 0, end, Charsets.UTF_8)) as? ArrayNode
        } catch (_: Exception) {
            null
        } ?: return emptyList()

        return tree.mapNotNull { entry ->
            if (entry is ArrayNode && entry.size() == 2 && entry.get(0).isArray) {
                entry.get(0).toList() to entry.get(1)
            } else null
        }
    }

    private fun childNode(node: JsonNode, step: JsonNode, next: JsonNode): JsonNode? {
        return when (node) {
            is ObjectNode -> {
                val k = step.asText()
                val existing = node.get(k)
                if (existing != null && !existing.isNull) return existing
                val created: JsonNode =
                    if (next.isNumber) lockMapper.createArrayNode() else lockMapper.createObjectNode()
                node.set<JsonNode>(k, created)
                created
            }
            is ArrayNode -> {
                val idx = step.asInt()
                while (node.size() <= idx) node.addNull()
                val existing = node.get(idx)
                if (existing != null && !existing.isNull) return existing
                val created: JsonNode =
                    if (next.isNumber) lockMapper.createArrayNode() else lockMapper.createObjectNode()
                node.set(idx, created)
                created
            }
            else -> null
        }
    }

    private fun applyPatches(
        json: String,
        patches: List<Pair<List<JsonNode>, JsonNode>>,
        root: String
    ): String {
        if (patches.isEmpty()) return json
        val tree = try {
            lockMapper.readTree(json)
        } catch (_: Exception) {
            return json
        } ?: return json

        for ((path, value) in patches) {
            if (path.isEmpty() || path.first().asText() != root) continue
            var current: JsonNode? = tree
            for (i in 1 until path.size - 1) {
                current = current?.let { childNode(it, path[i], path[i + 1]) }
            }
            val last = path.last()
            when (current) {
                is ObjectNode -> current.set<JsonNode>(last.asText(), value)
                is ArrayNode -> {
                    val idx = last.asInt()
                    while (current.size() <= idx) current.addNull()
                    current.set(idx, value)
                }
            }
        }
        return lockMapper.writeValueAsString(tree)
    }

    private fun usableLink(raw: String?, baseOrigin: String): String? {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty()) return null
        return when {
            clean.startsWith("https://") || clean.startsWith("http://") -> clean
            clean.startsWith("//") -> "https:$clean"
            clean.startsWith("/") -> "$baseOrigin$clean"
            else -> null
        }
    }

    private fun buildMirrors(url: String, hosts: List<String>): List<String> {
        if (hosts.isEmpty()) return emptyList()
        val rest = url.removePrefix("https://").removePrefix("http://")
        val host = rest.substringBefore('/', "")
        val path = rest.substringAfter('/', "")
        if (host.isEmpty() || path.isEmpty()) return emptyList()
        return hosts.mapNotNull { raw ->
            val alt = raw.removePrefix("https://").removePrefix("http://").trimEnd('/')
            if (alt.isEmpty() || alt == host) null else "https://$alt/$path"
        }.distinct()
    }

    private fun parseAudio(arr: JSONArray?): String? {
        if (arr == null) return null
        val names = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val item = arr.opt(i)
            val n = when (item) {
                is JSONObject -> item.optString("name", "").trim()
                is String -> item.trim()
                else -> ""
            }
            if (n.isNotEmpty()) names.add(n)
        }
        return names.distinct().joinToString("/").takeIf { it.isNotBlank() }
    }

    private fun parseQuality(arr: JSONArray?): String? {
        if (arr == null) return null
        var maxH = -1
        for (i in 0 until arr.length()) {
            val item = arr.opt(i)
            val h = when (item) {
                is JSONObject -> {
                    val direct =
                        if (item.has("height") && !item.isNull("height")) item.optInt("height", -1) else -1
                    if (direct > 0) direct
                    else item.optString("slug", "").removeSuffix("p").toIntOrNull() ?: -1
                }
                is String -> item.removeSuffix("p").toIntOrNull() ?: -1
                else -> -1
            }
            if (h > maxH) maxH = h
        }
        return if (maxH > 0) maxH.toString() else null
    }

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val origin = Regex("""^(https?://[^/]+)""").find(url)?.groupValues?.getOrNull(1) ?: mainUrl
        val effectiveReferer = referer ?: "$origin/"
        val streamHeaders = mapOf(
            "User-Agent" to USER_AGENT,
            "Referer" to "$origin/",
            "Origin" to origin
        )

        suspend fun emit(label: String, streamUrl: String, quality: String? = null, audio: String? = null) {
            val linkName = buildString {
                append(label)
                if (!quality.isNullOrBlank()) append(" ").append(quality).append("p")
                if (!audio.isNullOrBlank()) append(" · ").append(audio)
            }
            val isHls = streamUrl.contains(".m3u8", true) || !streamUrl.contains(".mp4", true)
            callback(
                newExtractorLink(
                    source = "CineGoHD",
                    name = linkName,
                    url = streamUrl,
                    type = if (isHls) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                ) {
                    this.referer = "$origin/"
                    this.quality = quality?.toIntOrNull() ?: Qualities.Unknown.value
                    this.headers = streamHeaders
                }
            )
        }

        try {
            val res = app.get(
                url,
                referer = effectiveReferer,
                headers = mapOf(
                    "User-Agent" to USER_AGENT,
                    "Referer" to effectiveReferer
                ),
                timeout = 20
            )
            val body = res.text

            // 1. Try __PA_PLAY__ / __PA_SERIES__ unseal + LockBox decryption
            val sealKey = sealKeyOf(body)
            val rawPlayJson = extractWindowVar(body, "__PA_PLAY__")
            val rawSeriesJson = extractWindowVar(body, "__PA_SERIES__")
            val rawPlayObj = rawPlayJson?.let { runCatching { JSONObject(it) }.getOrNull() }
            val patches = unlock(rawPlayObj?.optJSONObject("k"))

            val playObj = rawPlayJson
                ?.let { applyPatches(it, patches, "p") }
                ?.let { runCatching { JSONObject(it) }.getOrNull() }

            var emittedAny = false
            if (playObj != null && playObj.optBoolean("ok", false)) {
                val rvHosts = mutableListOf<String>()
                playObj.optJSONArray("rv")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        arr.optString(i, "").trim().takeIf { it.isNotEmpty() }?.let { rvHosts.add(it) }
                    }
                }

                val streams = playObj.optJSONArray("streams")
                if (streams != null && streams.length() > 0) {
                    for (i in 0 until streams.length()) {
                        val st = streams.optJSONObject(i) ?: continue
                        val unsealed = unseal(st.optString("m3u8_url", null), sealKey)
                        val host = st.optString("domain_name", "").trim()
                        val path = st.optString("m3u8_path", "").trim()
                        val link = usableLink(unsealed, origin)
                            ?: if (host.isNotEmpty() && path.startsWith("/")) "https://$host$path" else null

                        if (link != null) {
                            val audio = parseAudio(st.optJSONArray("languages"))
                            val qual = parseQuality(st.optJSONArray("qualities"))
                            emit("CineGoHD Stream ${i + 1}", link, qual, audio)
                            emittedAny = true

                            buildMirrors(link, rvHosts).forEachIndexed { idx, mirror ->
                                emit("CineGoHD Mirror ${idx + 2}", mirror, qual, audio)
                            }
                        }
                    }
                }

                if (!emittedAny) {
                    val fallback = usableLink(playObj.optJSONObject("item")?.optString("video_url", null), origin)
                    if (fallback != null) {
                        emit("CineGoHD Direct", fallback)
                        emittedAny = true
                        buildMirrors(fallback, rvHosts).forEachIndexed { idx, mirror ->
                            emit("CineGoHD Mirror ${idx + 2}", mirror)
                        }
                    }
                }
            }

            // 2. Series episode check if __PA_SERIES__ is present
            if (!emittedAny && rawSeriesJson != null) {
                val seriesObj = runCatching {
                    JSONObject(applyPatches(rawSeriesJson, patches, "c"))
                }.getOrNull()
                val seMatch = Regex("""(?:season/|/s)(\d+).*?(?:episode/|/e)(\d+)""", RegexOption.IGNORE_CASE).find(url)
                val sNum = seMatch?.groupValues?.getOrNull(1) ?: "1"
                val eNum = seMatch?.groupValues?.getOrNull(2) ?: "1"
                val epObj = seriesObj?.optJSONObject("seasons")
                    ?.optJSONObject(sNum)
                    ?.optJSONObject("episodes")
                    ?.optJSONObject(eNum)
                val epLink = usableLink(unseal(epObj?.optString("hls", null), sealKey), origin)
                if (epLink != null) {
                    emit(
                        "CineGoHD S${sNum}E${eNum}",
                        epLink,
                        parseQuality(epObj?.optJSONArray("qualities")),
                        parseAudio(epObj?.optJSONArray("languages"))
                    )
                    emittedAny = true
                }
            }

            if (emittedAny) return

            // 3. Fallback direct media regex / iframe
            val mediaRegex = Regex(
                """https?://[^\s"'<>\\]+\.(?:m3u8|mp4|mkv)(?:\?[^\s"'<>\\]*)?""",
                RegexOption.IGNORE_CASE
            )
            val foundUrls = mediaRegex.findAll(body)
                .map { it.value.replace("\\/", "/").replace("\\u0026", "&") }
                .distinct()
                .toList()

            for (mediaUrl in foundUrls) {
                emit("CineGoHD Stream", mediaUrl)
            }

            if (foundUrls.isEmpty()) {
                res.document.select("iframe[src]")
                    .map { fixUrl(it.attr("src")) }
                    .filter { it.startsWith("http") && it != url }
                    .distinct()
                    .forEach { iframeUrl ->
                        loadExtractor(iframeUrl, url, subtitleCallback, callback)
                    }
            }
        } catch (e: Exception) {
            Log.e(EXTRACTOR_TAG, "Play4uExtractor error for $url: ${e.message}")
        }
    }
}

class Play4uTopExtractor : Play4uExtractor() {
    override val mainUrl = "https://play4u.top"
}

class ElysianoraExtractor : ExtractorApi() {
    override val name = "CineGoHD"
    override val mainUrl = "https://elysianora.top"
    override val requiresReferer = true

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ) {
        val effectiveReferer = referer ?: "https://bingeapi.st/"
        val streamHeaders = mapOf(
            "User-Agent" to USER_AGENT,
            "Referer" to effectiveReferer,
            "Origin" to effectiveReferer.trimEnd('/')
        )

        try {
            callback(
                newExtractorLink(
                    source = "CineGoHD",
                    name = "CineGoHD Multi-Audio HLS",
                    url = url,
                    type = ExtractorLinkType.M3U8
                ) {
                    this.referer = effectiveReferer
                    this.quality = Qualities.Unknown.value
                    this.headers = streamHeaders
                }
            )
        } catch (e: Exception) {
            Log.e(EXTRACTOR_TAG, "ElysianoraExtractor error for $url: ${e.message}")
        }
    }
}

