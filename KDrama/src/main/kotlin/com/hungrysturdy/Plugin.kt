package com.hungrysturdy

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.CommonActivity.showToast
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class Plugin : Plugin() {
    override fun load(context: Context) {
        com.hungrysturdy.support.CommunitySupport.install(context, "KDrama")
        // Provider
        registerMainAPI(HindiDramaProvider())
        registerMainAPI(WatchDramaProvider())

        // Plugin Settings (DashReels VIP / Trial Token via standard AlertDialog)
        openSettings = { ctx ->
            // CloudStream may provide a ContextWrapper instead of the Activity.
            // Resolve the host before opening the settings dialog so the gear icon
            // works consistently on desktop and Android hosts.
            val activity = findActivity(ctx)
            if (activity != null && !activity.isFinishing && !activity.isDestroyed) {
                com.hungrysturdy.support.CommunitySupport.show(activity, "KDrama") {
                    showDashReelsSettingsDialog(activity)
                }
            }
        }

        // HubCloud & Mirrors
        registerExtractorAPI(KatHubCloudExtractor())
        registerExtractorAPI(HubCloudExtractor())
        registerExtractorAPI(HubCloudDrive())
        registerExtractorAPI(HubCloudClub())
        registerExtractorAPI(HubCloudOne())
        registerExtractorAPI(HubCloudMov())
        registerExtractorAPI(HubCloudCxExtractor())
        registerExtractorAPI(HubCloudInExtractor())
        registerExtractorAPI(GpdlHubCloudMov())
        registerExtractorAPI(HubCdnClubExtractor())
        registerExtractorAPI(GamerXYTExtractor())

        // GDFlix & Mirrors
        registerExtractorAPI(KatGDFlixExtractor())
        registerExtractorAPI(GDFlixExtractor())
        registerExtractorAPI(GDLink())
        registerExtractorAPI(GDFlixApp())
        registerExtractorAPI(GdFlix1())
        registerExtractorAPI(GdFlix2())
        registerExtractorAPI(GDFlixNet())
        registerExtractorAPI(GDFlixCfd())
        registerExtractorAPI(GDFlixdad())
        registerExtractorAPI(GDFlixNew9())
        registerExtractorAPI(GDFlixNew10())

        // MultiCloud, DLInstant, ReqInstant, HowBlogs & FastDL
        registerExtractorAPI(MultiCloudLinksExtractor())
        registerExtractorAPI(SkyMultiCloudExtractor())
        registerExtractorAPI(SkyMultiCloudNew3())
        registerExtractorAPI(DlInstantExtractor())
        registerExtractorAPI(SkyDlInstantExtractor())
        registerExtractorAPI(ReqInstantExtractor())
        registerExtractorAPI(SkyHowBlogsExtractor())
        registerExtractorAPI(KatFastDlServer())

        // Standalone & Custom Extractors
        registerExtractorAPI(KatPixelDrainExtractor())
        registerExtractorAPI(PixeldrainExtractor())
        registerExtractorAPI(PixeldrainDevExtractor())
        registerExtractorAPI(KatHBPlayExtractor())
        registerExtractorAPI(KatFuckingFastExtractor())
        registerExtractorAPI(KatGoFlixExtractor())
        registerExtractorAPI(MCloudExtractor())
        registerExtractorAPI(VegaDriveExtractor())
        registerExtractorAPI(DotflixExtractor())
        registerExtractorAPI(GDriveExtractor())
        registerExtractorAPI(FlixCloud())
        registerExtractorAPI(RavokBuzz())

        // StreamTape & Mirrors
        registerExtractorAPI(StreamTapeExtractor())
        registerExtractorAPI(StreamTapeToExtractor())
        registerExtractorAPI(StreamTapeNetExtractor())
        registerExtractorAPI(StreamTapeXyzExtractor())
        registerExtractorAPI(ShaveTapeExtractor())
        registerExtractorAPI(StrCloudExtractor())
        registerExtractorAPI(StrTapeTechExtractor())
        registerExtractorAPI(StapeFunExtractor())

        // Voe & Mirrors
        registerExtractorAPI(VoeExtractor())
        registerExtractorAPI(VoeToExtractor())
        registerExtractorAPI(VoeCoExtractor())

        // BaseJWP / Host Extractors
        registerExtractorAPI(VidPrimeExtractor())
        registerExtractorAPI(NitroxExtractor())
        registerExtractorAPI(NxStreamHubExtractor())
        registerExtractorAPI(VibuxerExtractor())
        registerExtractorAPI(LuluVidExtractor())
        registerExtractorAPI(LuluStreamAltExtractor())
        registerExtractorAPI(LuluVdoExtractor())
        registerExtractorAPI(VidaraExtractor())
        registerExtractorAPI(VidaraAltExtractor())
        registerExtractorAPI(RabbitstreamExtractor())
        registerExtractorAPI(UpCloudExtractor())
        registerExtractorAPI(MegaCloudExtractor())
        registerExtractorAPI(MegaCloudClubExtractor())
        registerExtractorAPI(StreamWishExtractor())
        registerExtractorAPI(Filemoon())
        registerExtractorAPI(FilemoonExtractor())
        registerExtractorAPI(EarnVidsExtractor())
        registerExtractorAPI(EarnVidsProExtractor())
        registerExtractorAPI(UpBoltExtractor())
        registerExtractorAPI(UpBoltTvExtractor())
        registerExtractorAPI(AbyssExtractor())
        registerExtractorAPI(AbyssCdnExtractor())
        registerExtractorAPI(ShortIcuExtractor())
        registerExtractorAPI(LPlayGoExtractor())
        registerExtractorAPI(VidMolyExtractor())
        registerExtractorAPI(SwVidMolyExtractor())
        registerExtractorAPI(VidMolyToExtractor())
    }
}

private fun findActivity(context: Context): Activity? {
    var current: Context? = context
    repeat(12) {
        if (current is Activity) return current
        current = (current as? android.content.ContextWrapper)?.baseContext
    }
    return null
}

object DashReelsSettingsKeys {
    const val KEY_REFRESH_TOKEN = "dashreels_refresh_token"
    const val KEY_BEARER_TOKEN = "dashreels_bearer_token"
}

private fun showDashReelsSettingsDialog(activity: Activity) {
    val dp = { v: Int -> (v * activity.resources.displayMetrics.density).toInt() }

    val scrollView = ScrollView(activity).apply {
        setBackgroundColor(Color.parseColor("#16181C"))
    }

    val layout = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(18), dp(20), dp(18))
    }

    val subtitleView = TextView(activity).apply {
        text = "VIP / Trial account ka Refresh Token (recommended) ya Bearer JWT token paste karein. Khali chhodne par free episodes (1–9) chalenge."
        textSize = 13f
        setTextColor(Color.parseColor("#A0A5B1"))
        setPadding(0, 0, 0, dp(14))
    }

    fun createInputBox(hintText: String, initialValue: String): EditText {
        val bg = GradientDrawable().apply {
            setColor(Color.parseColor("#23262E"))
            cornerRadius = dp(10).toFloat()
            setStroke(dp(1), Color.parseColor("#383C47"))
        }
        return EditText(activity).apply {
            hint = hintText
            setText(initialValue)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#6E7380"))
            textSize = 13f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            maxLines = 4
            background = bg
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
    }

    val refreshLabel = TextView(activity).apply {
        text = "Firebase Refresh Token (Never Expires)"
        textSize = 13f
        setTextColor(Color.parseColor("#E2E5EC"))
        setPadding(0, 0, 0, dp(6))
    }
    val refreshInput = createInputBox(
        "Paste refreshToken here...",
        getKey<String>(DashReelsSettingsKeys.KEY_REFRESH_TOKEN).orEmpty()
    )

    val bearerLabel = TextView(activity).apply {
        text = "OR Direct Bearer Token (1 Hour Valid)"
        textSize = 13f
        setTextColor(Color.parseColor("#E2E5EC"))
        setPadding(0, dp(14), 0, dp(6))
    }
    val bearerInput = createInputBox(
        "Paste eyJhbGci... token here...",
        getKey<String>(DashReelsSettingsKeys.KEY_BEARER_TOKEN).orEmpty()
    )

    layout.addView(subtitleView)
    layout.addView(refreshLabel)
    layout.addView(refreshInput)
    layout.addView(bearerLabel)
    layout.addView(bearerInput)
    scrollView.addView(layout)

    AlertDialog.Builder(activity)
        .setTitle("DashReels Account Settings")
        .setView(scrollView)
        .setPositiveButton("Save") { dialog, _ ->
            val rToken = refreshInput.text.toString().trim()
            val bToken = bearerInput.text.toString().removePrefix("Bearer ").trim()
            setKey(DashReelsSettingsKeys.KEY_REFRESH_TOKEN, rToken)
            setKey(DashReelsSettingsKeys.KEY_BEARER_TOKEN, bToken)
            showToast("DashReels settings saved!")
            dialog.dismiss()
        }
        .setNeutralButton("Clear") { dialog, _ ->
            setKey(DashReelsSettingsKeys.KEY_REFRESH_TOKEN, "")
            setKey(DashReelsSettingsKeys.KEY_BEARER_TOKEN, "")
            showToast("Tokens cleared (Free mode active)")
            dialog.dismiss()
        }
        .setNegativeButton("Cancel") { dialog, _ ->
            dialog.dismiss()
        }
        .show()
}


