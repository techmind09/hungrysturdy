package com.hungrysturdy

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class Plugin : Plugin() {
    override fun load(context: Context) {
        AllMoviesHubProvider.applySettings(context)
        registerMainAPI(AllMoviesHubProvider(context))
        registerExtractorAPI(XCloudExtractor())
        registerExtractorAPI(XCloudSbsExtractor())
        registerExtractorAPI(FilePressExtractor())
        registerExtractorAPI(GDFlixExtractor())

        openSettings = { ctx ->
            AllMoviesHubSettingsDialog(
                context = ctx,
                onClearCache = { AllMoviesHubProvider.clearCache() },
                onSaved = { AllMoviesHubProvider.applySettings(ctx) }
            ).show()
        }
    }
}
