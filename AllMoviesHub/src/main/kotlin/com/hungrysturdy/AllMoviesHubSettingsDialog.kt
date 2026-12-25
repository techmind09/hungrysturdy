package com.hungrysturdy

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.*

object AllMoviesHubSettings {
    private const val PREFS_NAME = "allmovieshub_advanced_prefs"

    private const val KEY_DOMAIN = "domain"
    private const val KEY_CUSTOM_DOMAIN = "custom_domain"
    private const val KEY_USE_TMDB = "use_tmdb"
    private const val KEY_USE_RPDB = "use_rpdb"
    private const val KEY_RPDB_KEY = "rpdb_key"
    private const val KEY_FAST_HOME = "fast_home"
    private const val KEY_ENABLE_BOLLYDRIVE = "enable_bollydrive"
    private const val KEY_ENABLE_XCLOUD = "enable_xcloud"
    private const val KEY_ENABLE_FILEPRESS = "enable_filepress"
    private const val KEY_ENABLE_GDFLIX = "enable_gdflix"
    private const val KEY_ENABLE_HLS_UNWRAP = "enable_hls_unwrap"

    const val DEFAULT_RPDB_KEY = "t0-free-rpdb-rounded-blocks"

    val defaultDomains = listOf(
        "https://allmovies.cam",
        "https://allmovieshub.support"
    )

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getActiveDomain(context: Context): String {
        val custom = prefs(context).getString(KEY_CUSTOM_DOMAIN, "").orEmpty().trim()
        if (custom.startsWith("http://") || custom.startsWith("https://")) {
            return custom.trimEnd('/')
        }
        return prefs(context).getString(KEY_DOMAIN, defaultDomains.first())
            ?.trimEnd('/') ?: defaultDomains.first()
    }

    fun getSelectedDomain(context: Context): String =
        prefs(context).getString(KEY_DOMAIN, defaultDomains.first()) ?: defaultDomains.first()

    fun getCustomDomain(context: Context): String =
        prefs(context).getString(KEY_CUSTOM_DOMAIN, "").orEmpty()

    fun isTmdbEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_USE_TMDB, true)

    fun isRpdbEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_USE_RPDB, true)

    fun getRpdbKey(context: Context): String =
        prefs(context).getString(KEY_RPDB_KEY, DEFAULT_RPDB_KEY)
            ?.ifBlank { DEFAULT_RPDB_KEY }
            ?: DEFAULT_RPDB_KEY

    fun isFastHomeEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FAST_HOME, false)

    fun isBollyDriveEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLE_BOLLYDRIVE, true)

    fun isXCloudEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLE_XCLOUD, true)

    fun isFilePressEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLE_FILEPRESS, true)

    fun isGDFlixEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLE_GDFLIX, true)

    fun isHlsUnwrapEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENABLE_HLS_UNWRAP, true)

    fun save(
        context: Context,
        domain: String,
        customDomain: String,
        useTmdb: Boolean,
        useRpdb: Boolean,
        rpdbKey: String,
        fastHome: Boolean,
        enableBollyDrive: Boolean,
        enableXCloud: Boolean,
        enableFilePress: Boolean,
        enableGDFlix: Boolean,
        enableHlsUnwrap: Boolean
    ) {
        prefs(context).edit()
            .putString(KEY_DOMAIN, domain.trimEnd('/'))
            .putString(KEY_CUSTOM_DOMAIN, customDomain.trim().trimEnd('/'))
            .putBoolean(KEY_USE_TMDB, useTmdb)
            .putBoolean(KEY_USE_RPDB, useRpdb)
            .putString(KEY_RPDB_KEY, rpdbKey.trim().ifBlank { DEFAULT_RPDB_KEY })
            .putBoolean(KEY_FAST_HOME, fastHome)
            .putBoolean(KEY_ENABLE_BOLLYDRIVE, enableBollyDrive)
            .putBoolean(KEY_ENABLE_XCLOUD, enableXCloud)
            .putBoolean(KEY_ENABLE_FILEPRESS, enableFilePress)
            .putBoolean(KEY_ENABLE_GDFLIX, enableGDFlix)
            .putBoolean(KEY_ENABLE_HLS_UNWRAP, enableHlsUnwrap)
            .apply()
    }

    fun reset(context: Context) {
        prefs(context).edit().clear().apply()
    }
}

class AllMoviesHubSettingsDialog(
    private val context: Context,
    private val onClearCache: (() -> Unit)? = null,
    private val onSaved: (() -> Unit)? = null
) {
    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        context.resources.displayMetrics
    ).toInt()

    private fun roundedBg(
        fillColor: String,
        radiusDp: Int = 16,
        strokeColor: String? = null,
        strokeWidthDp: Int = 1
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(radiusDp).toFloat()
        setColor(Color.parseColor(fillColor))
        if (strokeColor != null) {
            setStroke(dp(strokeWidthDp), Color.parseColor(strokeColor))
        }
    }

    fun show() {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg("#0F1117", radiusDp = 22, strokeColor = "#2A3042", strokeWidthDp = 1)
            setPadding(dp(18), dp(18), dp(18), dp(16))
        }

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(12))
        }

        val titleCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val titleView = TextView(context).apply {
            text = "AllMoviesHub Settings"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            setTypeface(null, Typeface.BOLD)
        }

        val subtitleView = TextView(context).apply {
            text = "Domain Controls • Poster Engine • Extractors"
            setTextColor(Color.parseColor("#9AA4BF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        }

        titleCol.addView(titleView)
        titleCol.addView(subtitleView)

        val closeBtn = TextView(context).apply {
            text = "✕"
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            background = roundedBg("#1E2433", radiusDp = 12)
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
            setOnClickListener { dialog.dismiss() }
        }

        headerRow.addView(titleCol)
        headerRow.addView(closeBtn)
        root.addView(headerRow)

        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            isVerticalScrollBarEnabled = false
        }

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        val domainCard = createCard("Domain & Mirror")
        val domainSpinner = Spinner(context).apply {
            background = roundedBg("#111520", radiusDp = 12, strokeColor = "#2E364D")
            setPadding(dp(10), dp(8), dp(10), dp(8))
            adapter = object : ArrayAdapter<String>(
                context,
                android.R.layout.simple_spinner_dropdown_item,
                AllMoviesHubSettings.defaultDomains
            ) {
                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                    val v = super.getView(position, convertView, parent) as TextView
                    v.setTextColor(Color.WHITE)
                    v.textSize = 14f
                    return v
                }

                override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                    val v = super.getDropDownView(position, convertView, parent) as TextView
                    v.setTextColor(Color.WHITE)
                    v.setBackgroundColor(Color.parseColor("#181C28"))
                    v.setPadding(dp(12), dp(10), dp(12), dp(10))
                    return v
                }
            }
            val currentIdx = AllMoviesHubSettings.defaultDomains.indexOf(
                AllMoviesHubSettings.getSelectedDomain(context)
            ).coerceAtLeast(0)
            setSelection(currentIdx)
        }

        val customDomainInput = createEditText(
            hint = "Custom Domain (optional, e.g. https://allmovies.cam)",
            initial = AllMoviesHubSettings.getCustomDomain(context)
        )

        domainCard.addView(createFieldLabel("Primary Mirror"))
        domainCard.addView(domainSpinner)
        domainCard.addView(space(10))
        domainCard.addView(createFieldLabel("Custom Domain Override"))
        domainCard.addView(customDomainInput)
        content.addView(domainCard)
        content.addView(space(12))

        val posterCard = createCard("Poster & TMDB Engine")
        val tmdbSwitch = createSwitchRow(
            "TMDB High-Res Posters",
            "Broken site posters ko TMDB se replace karein",
            AllMoviesHubSettings.isTmdbEnabled(context)
        )
        val rpdbSwitch = createSwitchRow(
            "RPDB Rating Posters",
            "IMDb/TMDB rating badges ke saath posters dikhayein",
            AllMoviesHubSettings.isRpdbEnabled(context)
        )
        val fastHomeSwitch = createSwitchRow(
            "Fast Home Mode",
            "Home page par TMDB skip karein (zero timeout)",
            AllMoviesHubSettings.isFastHomeEnabled(context)
        )
        val rpdbKeyInput = createEditText(
            hint = "RPDB API Key",
            initial = AllMoviesHubSettings.getRpdbKey(context)
        )

        posterCard.addView(tmdbSwitch.first)
        posterCard.addView(divider())
        posterCard.addView(rpdbSwitch.first)
        posterCard.addView(divider())
        posterCard.addView(fastHomeSwitch.first)
        posterCard.addView(space(10))
        posterCard.addView(createFieldLabel("RPDB Key"))
        posterCard.addView(rpdbKeyInput)
        content.addView(posterCard)
        content.addView(space(12))

        val serverCard = createCard("Servers & Extractors")
        val bollyDriveSwitch = createSwitchRow(
            "BollyDrive (10Gbps & Workers)",
            "Direct Cloudflare Workers + Google Photos 10Gbps links",
            AllMoviesHubSettings.isBollyDriveEnabled(context)
        )
        val xCloudSwitch = createSwitchRow(
            "xCloud Extractor",
            "Odin, GoFile, 15GBPS & 20GBPS redirects",
            AllMoviesHubSettings.isXCloudEnabled(context)
        )
        val filePressSwitch = createSwitchRow(
            "FilePress / FileBee",
            "Cloud R2, DotFlix & Fast Download mirrors",
            AllMoviesHubSettings.isFilePressEnabled(context)
        )
        val gdFlixSwitch = createSwitchRow(
            "GDFlix Extractor",
            "Direct Server, Cloud & Instant POST links",
            AllMoviesHubSettings.isGDFlixEnabled(context)
        )
        val hlsUnwrapSwitch = createSwitchRow(
            "HTML HLS Unwrap",
            "Signed m3u8 / shedv455ess challenge pages unwrap karein",
            AllMoviesHubSettings.isHlsUnwrapEnabled(context)
        )

        serverCard.addView(bollyDriveSwitch.first)
        serverCard.addView(divider())
        serverCard.addView(xCloudSwitch.first)
        serverCard.addView(divider())
        serverCard.addView(filePressSwitch.first)
        serverCard.addView(divider())
        serverCard.addView(gdFlixSwitch.first)
        serverCard.addView(divider())
        serverCard.addView(hlsUnwrapSwitch.first)
        content.addView(serverCard)
        content.addView(space(12))

        val diagCard = createCard("Diagnostics & Cache")
        val diagBtnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val clearCacheBtn = createActionButton("Clear TMDB Cache", "#252B3D", "#E2E8F0").apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                marginEnd = dp(8)
            }
            setOnClickListener {
                AllMoviesHubProvider.clearCache()
                onClearCache?.invoke()
                Toast.makeText(context, "TMDB cache cleared", Toast.LENGTH_SHORT).show()
            }
        }

        val resetBtn = createActionButton("Reset Defaults", "#3B1D24", "#FCA5A5").apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
            setOnClickListener {
                AllMoviesHubSettings.reset(context)
                AllMoviesHubProvider.clearCache()
                Toast.makeText(context, "Settings reset to default", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
                onSaved?.invoke()
            }
        }

        diagBtnRow.addView(clearCacheBtn)
        diagBtnRow.addView(resetBtn)
        diagCard.addView(diagBtnRow)
        content.addView(diagCard)

        scroll.addView(content)
        root.addView(scroll)

        val saveBtn = createActionButton("Save & Apply", "#E50914", "#FFFFFF").apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(46)
            ).apply {
                topMargin = dp(14)
            }
            setOnClickListener {
                val selectedDomain = domainSpinner.selectedItem?.toString()
                    ?: AllMoviesHubSettings.defaultDomains.first()

                AllMoviesHubSettings.save(
                    context = context,
                    domain = selectedDomain,
                    customDomain = customDomainInput.text.toString(),
                    useTmdb = tmdbSwitch.second.isChecked,
                    useRpdb = rpdbSwitch.second.isChecked,
                    rpdbKey = rpdbKeyInput.text.toString(),
                    fastHome = fastHomeSwitch.second.isChecked,
                    enableBollyDrive = bollyDriveSwitch.second.isChecked,
                    enableXCloud = xCloudSwitch.second.isChecked,
                    enableFilePress = filePressSwitch.second.isChecked,
                    enableGDFlix = gdFlixSwitch.second.isChecked,
                    enableHlsUnwrap = hlsUnwrapSwitch.second.isChecked
                )

                AllMoviesHubProvider.applySettings(context)
                Toast.makeText(context, "AllMoviesHub settings saved", Toast.LENGTH_SHORT).show()
                onSaved?.invoke()
                dialog.dismiss()
            }
        }
        root.addView(saveBtn)

        dialog.setContentView(root)
        val width = (context.resources.displayMetrics.widthPixels * 0.92f).toInt()
        val height = (context.resources.displayMetrics.heightPixels * 0.84f).toInt()
        dialog.window?.setLayout(width, height)
        dialog.show()
    }

    private fun createCard(title: String): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg("#171B26", radiusDp = 16, strokeColor = "#252C3D", strokeWidthDp = 1)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        val header = TextView(context).apply {
            text = title.uppercase()
            setTextColor(Color.parseColor("#FF4D57"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(8))
        }
        card.addView(header)
        return card
    }

    private fun createFieldLabel(label: String): TextView = TextView(context).apply {
        text = label
        setTextColor(Color.parseColor("#CBD5E1"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        setPadding(0, 0, 0, dp(4))
    }

    private fun createEditText(hint: String, initial: String): EditText = EditText(context).apply {
        this.hint = hint
        setText(initial)
        setTextColor(Color.WHITE)
        setHintTextColor(Color.parseColor("#64748B"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        background = roundedBg("#111520", radiusDp = 12, strokeColor = "#2E364D")
        setPadding(dp(12), dp(10), dp(12), dp(10))
        isSingleLine = true
    }

    private fun createSwitchRow(
        title: String,
        subtitle: String,
        checked: Boolean
    ): Pair<LinearLayout, Switch> {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
        }

        val textCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(10)
            }
        }

        val titleTv = TextView(context).apply {
            text = title
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(null, Typeface.BOLD)
        }

        val subTv = TextView(context).apply {
            text = subtitle
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
        }

        textCol.addView(titleTv)
        textCol.addView(subTv)

        val sw = Switch(context).apply {
            isChecked = checked
        }

        row.addView(textCol)
        row.addView(sw)
        return row to sw
    }

    private fun createActionButton(label: String, bgHex: String, textHex: String): TextView =
        TextView(context).apply {
            text = label
            setTextColor(Color.parseColor(textHex))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = roundedBg(bgHex, radiusDp = 12)
        }

    private fun divider(): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
            topMargin = dp(4)
            bottomMargin = dp(4)
        }
        setBackgroundColor(Color.parseColor("#23293A"))
    }

    private fun space(heightDp: Int): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp))
    }
}
