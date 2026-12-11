package com.hungrysturdy

import android.content.Context
import android.content.Intent
import android.net.Uri

/** Opens the original resolved URL in the user's selected external player. */
internal object MovieFoxPlayerRouter {
    private const val MX_FREE = "com.mxtech.videoplayer.ad"
    private const val MX_PRO = "com.mxtech.videoplayer.pro"
    private const val VLC = "org.videolan.vlc"

    fun packageName(selection: String): String? = when {
        selection.equals("MX Player Pro", true) -> MX_PRO
        selection.equals("MX Player", true) -> MX_FREE
        selection.equals("VLC Player", true) -> VLC
        else -> null
    }

    fun buildIntent(context: Context, selection: String, url: String, headers: Map<String, String> = emptyMap()): Intent {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(url), "video/*")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val pkg = packageName(selection)
            if (pkg != null && runCatching { context.packageManager.getLaunchIntentForPackage(pkg) }.getOrNull() != null) {
                setPackage(pkg)
            }
            // VLC/MX understand these common HTTP playback extras. The original URL
            // and all request headers are retained; no transcoding or re-download occurs.
            headers["User-Agent"]?.let { putExtra("http-user-agent", it) }
            headers["Referer"]?.let { putExtra("http-referrer", it) }
            putExtra("moviefox_headers", HashMap(headers))
        }
        return intent
    }

    fun launch(context: Context, selection: String, url: String, headers: Map<String, String> = emptyMap()) {
        val direct = buildIntent(context, selection, url, headers)
        val packageSet = direct.`package` != null
        val intent = if (packageSet) direct else Intent.createChooser(direct, "Open with preferred player")
        context.startActivity(intent)
    }
}

