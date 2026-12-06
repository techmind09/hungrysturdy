package com.hungrysturdy

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.lagradost.cloudstream3.AcraApplication.Companion.getKey
import com.lagradost.cloudstream3.AcraApplication.Companion.setKey
import com.lagradost.cloudstream3.CommonActivity.showToast
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class Plugin : Plugin() {
    override fun load(context: Context) {
        // Provider
        registerMainAPI(HindiDramaProvider())

        // Plugin Settings (DashReels VIP / Trial Token)
        openSettings = { ctx ->
            val activity = ctx as? FragmentActivity
            if (activity != null && !activity.isFinishing) {
                DashReelsSettingsFragment().show(activity.supportFragmentManager, "DashReelsSettings")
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

class DashReelsSettingsFragment : BottomSheetDialogFragment() {

    companion object {
        const val KEY_REFRESH_TOKEN = "dashreels_refresh_token"
        const val KEY_BEARER_TOKEN = "dashreels_bearer_token"
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val ctx = requireContext()
        val dp = { v: Int -> (v * ctx.resources.displayMetrics.density).toInt() }

        val root = ScrollView(ctx).apply {
            setBackgroundColor(Color.parseColor("#16181C"))
        }

        val layout = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(28))
        }

        val titleView = TextView(ctx).apply {
            text = "DashReels Account Settings"
            textSize = 18f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(6))
        }

        val subtitleView = TextView(ctx).apply {
            text = "VIP / Trial account ka Refresh Token (recommended) ya Bearer JWT token paste karein. Khali chhodne par free episodes (1–9) chalenge."
            textSize = 13f
            setTextColor(Color.parseColor("#A0A5B1"))
            setPadding(0, 0, 0, dp(16))
        }

        fun createInputBox(hintText: String, initialValue: String): EditText {
            val bg = GradientDrawable().apply {
                setColor(Color.parseColor("#23262E"))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.parseColor("#383C47"))
            }
            return EditText(ctx).apply {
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

        val refreshLabel = TextView(ctx).apply {
            text = "Firebase Refresh Token (Never Expires)"
            textSize = 13f
            setTextColor(Color.parseColor("#E2E5EC"))
            setPadding(0, 0, 0, dp(6))
        }
        val refreshInput = createInputBox(
            "Paste refreshToken here...",
            getKey<String>(KEY_REFRESH_TOKEN).orEmpty()
        )

        val bearerLabel = TextView(ctx).apply {
            text = "OR Direct Bearer Token (1 Hour Valid)"
            textSize = 13f
            setTextColor(Color.parseColor("#E2E5EC"))
            setPadding(0, dp(14), 0, dp(6))
        }
        val bearerInput = createInputBox(
            "Paste eyJhbGci... token here...",
            getKey<String>(KEY_BEARER_TOKEN).orEmpty()
        )

        val btnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(20), 0, 0)
        }

        val clearBtn = Button(ctx).apply {
            text = "Clear"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#2E323D"))
            setOnClickListener {
                refreshInput.setText("")
                bearerInput.setText("")
                setKey(KEY_REFRESH_TOKEN, "")
                setKey(KEY_BEARER_TOKEN, "")
                showToast("Tokens cleared (Free mode active)")
                dismiss()
            }
        }

        val spacer = View(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(12), 1)
        }

        val saveBtn = Button(ctx).apply {
            text = "Save"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#FF375F"))
            setOnClickListener {
                val rToken = refreshInput.text.toString().trim()
                val bToken = bearerInput.text.toString().removePrefix("Bearer ").trim()
                setKey(KEY_REFRESH_TOKEN, rToken)
                setKey(KEY_BEARER_TOKEN, bToken)
                showToast("DashReels settings saved!")
                dismiss()
            }
        }

        btnRow.addView(clearBtn)
        btnRow.addView(spacer)
        btnRow.addView(saveBtn)

        layout.addView(titleView)
        layout.addView(subtitleView)
        layout.addView(refreshLabel)
        layout.addView(refreshInput)
        layout.addView(bearerLabel)
        layout.addView(bearerInput)
        layout.addView(btnRow)

        root.addView(layout)
        return root
    }
}

