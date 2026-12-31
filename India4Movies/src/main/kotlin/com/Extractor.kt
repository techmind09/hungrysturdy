package com.hungrysturdy

import android.util.Log
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.Qualities
import org.json.JSONObject

private const val LOG_TAG = "India4MoviesDebug"
private const val URLS_JSON_URL = "https://raw.githubusercontent.com/Faisal0786/test/main/urls.json"
private const val ALLOW_DOWNLOAD_LINKS = false
private var _urlsCache: JSONObject? = null

private fun logStep(component: String, step: String, message: String) {
    val formatted = "[$component][$step] $message"
    Log.d(LOG_TAG, formatted)
    println("India4MoviesDebug: $formatted")
}

private fun logError(component: String, step: String, message: String, throwable: Throwable? = null) {
    val formatted = "[ERROR - $component][$step] $message"
    Log.e(LOG_TAG, formatted, throwable)
    println("India4MoviesDebug: $formatted | Exception: ${throwable?.message}")
}

private suspend fun loadUrlsJson(): JSONObject {
    _urlsCache?.let {
        logStep("UrlsJson", "CACHE_HIT", "Using cached urls.json")
        return it
    }
    logStep("UrlsJson", "FETCH", "GET $URLS_JSON_URL")
    return runCatching {
        val text = app.get(URLS_JSON_URL).text
        logStep("UrlsJson", "LOADED", "Raw JSON: ${text.take(200)}")
        JSONObject(text)
    }.getOrElse {
        logError("UrlsJson", "FAILED", "urls.json load failed", it)
        JSONObject()
    }.also {
        _urlsCache = it
    }
}

suspend fun getLatestBaseUrl(baseUrl: String, source: String): String {
    val resolved = loadUrlsJson().optString(source) ?: ""
    val finalBase = when {
        resolved.isBlank() -> baseUrl
        resolved.startsWith("http") -> resolved
        else -> "https://$resolved"
    }
    logStep("BaseUrl", "RESOLVE", "Source: '$source' | Input: '$baseUrl' -> Resolved: '$finalBase'")
    return finalBase
}

fun getBaseUrl(url: String): String {
    return Regex("^https?://[^/]+").find(url)?.value ?: url
}

fun getIndexQuality(str: String?): Int {
    return Regex("(\\d{3,4})[pP]")
        .find(str ?: "")
        ?.groupValues
        ?.getOrNull(1)
        ?.toIntOrNull()
        ?: Qualities.Unknown.value
}
