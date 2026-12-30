package com.hungrysturdy

import android.content.Context
import com.hungrysturdy.donation.DonationDialogFragment
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class Plugin : Plugin() {
    override fun load(context: Context) {
        // Main Providers
        registerMainAPI(DramaVerseProvider())

        // Ek hi jagah se poore plugin ke liye Donation Dialog
        openSettings = { ctx ->
            DonationDialogFragment.show(
                context = ctx,
                pluginName = "Hungrysturdy Plugins"
            )
        }
    }
}

