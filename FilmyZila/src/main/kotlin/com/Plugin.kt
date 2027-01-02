package com.hungrysturdy

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class Plugin : Plugin() {

    override fun load(context: Context) {
        // Optional: paste a fresh cf_clearance + matching User-Agent if Cloudflare starts blocking.
        // Leave null for normal usage – the extractor already sends a realistic mobile UA.
        val filesDl = FilesDlExtractor(
            cfClearance = null,          // e.g. "your_full_cf_clearance_value_here"
            customUserAgent = null       // e.g. exact UA from the browser that got the cookie
        )

        registerMainAPI(FilmyZilaProvider(filesDl))
        registerExtractorAPI(filesDl)
    }
}
