package com.hungrysturdy

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class Plugin : Plugin() {
    private companion object {
        // Storage -> Cookies se copy kiya hua POORA cf_clearance yahan paste karein
        // (Screenshot wala value truncated tha, isliye khud copy karke full string daalein)
        const val CF_CLEARANCE =
            "CpXCaDPSMAMbCO3rRpfguVqouAbe59XO_OgFsFV7imL6XA0tZYgfP9aa5m8BzLs5J_TB_pdh..."

        // Jis browser/WebView me cf_clearance mila, uska exact User-Agent rakhein
        const val CUSTOM_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 15; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/159.0.0.0 Mobile Safari/537.36"
    }

    override fun load(context: Context) {
        val cfToken = CF_CLEARANCE.takeIf { it.isNotBlank() && !it.endsWith("...") }
        val userAgent = CUSTOM_USER_AGENT.takeIf { it.isNotBlank() }

        val filesDl = FilesDlExtractor(
            cfClearance = cfToken,
            customUserAgent = userAgent
        )
        registerMainAPI(FilmyZilaProvider(filesDl))
        registerExtractorAPI(filesDl)
    }
}

