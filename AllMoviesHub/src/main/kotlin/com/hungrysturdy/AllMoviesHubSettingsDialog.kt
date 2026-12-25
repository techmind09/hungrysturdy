package com.hungrysturdy

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.DialogFragment

class AllMoviesHubSettingsDialog : DialogFragment() {

    companion object {
        const val TAG = "AllMoviesHubSettingsDialog"
        const val PREFS_NAME = "allmovieshub_prefs"
        const val KEY_MIRROR_URL = "mirror_url"
        const val KEY_USE_DIRECT_MIRRORS = "use_direct_mirrors"
        const val KEY_AUTO_QUALITY = "auto_quality"
        const val DEFAULT_MIRROR_URL = "https://allmovies.cam"

        fun show(activity: AppCompatActivity) {
            val existing = activity.supportFragmentManager.findFragmentByTag(TAG)
            if (existing == null) {
                AllMoviesHubSettingsDialog().show(activity.supportFragmentManager, TAG)
            }
        }

        fun getMirrorUrl(context: Context): String {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return prefs.getString(KEY_MIRROR_URL, DEFAULT_MIRROR_URL)
                ?.trim()
                ?.trimEnd('/')
                ?.ifBlank { DEFAULT_MIRROR_URL }
                ?: DEFAULT_MIRROR_URL
        }

        fun isDirectMirrorsEnabled(context: Context): Boolean {
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_USE_DIRECT_MIRRORS, true)
        }

        fun isAutoQualityEnabled(context: Context): Boolean {
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_AUTO_QUALITY, true)
        }
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val ctx = requireContext()
        val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 40, 48, 36)
            setBackgroundColor(Color.parseColor("#18181B"))
        }

        val titleView = TextView(ctx).apply {
            text = "AllMoviesHub Settings"
            textSize = 18f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, 24)
        }
        root.addView(titleView)

        val mirrorLabel = TextView(ctx).apply {
            text = "Active Domain / Mirror"
            textSize = 13f
            setTextColor(Color.parseColor("#A1A1AA"))
            setPadding(0, 0, 0, 12)
        }
        root.addView(mirrorLabel)

        val mirrors = listOf(
            "https://allmovies.cam",
            "https://allmovieshub.ac",
            "https://allmovieshub.in"
        )
        var selectedMirror = getMirrorUrl(ctx)

        val mirrorButtons = mirrors.map { mirror ->
            Button(ctx).apply {
                text = mirror.removePrefix("https://")
                isAllCaps = false
                setBackgroundColor(
                    if (mirror == selectedMirror) Color.parseColor("#2563EB")
                    else Color.parseColor("#27272A")
                )
                setTextColor(Color.WHITE)
                setOnClickListener {
                    selectedMirror = mirror
                    prefs.edit().putString(KEY_MIRROR_URL, mirror).apply()
                    dismiss()
                }
            }
        }
        mirrorButtons.forEach { btn ->
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 12 }
            root.addView(btn, lp)
        }

        val directSwitch = Switch(ctx).apply {
            text = "Resolve BollyDrive / xCloud / GDFlix mirrors"
            isChecked = isDirectMirrorsEnabled(ctx)
            setTextColor(Color.WHITE)
            setPadding(0, 16, 0, 16)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean(KEY_USE_DIRECT_MIRRORS, checked).apply()
            }
        }
        root.addView(directSwitch)

        val qualitySwitch = Switch(ctx).apply {
            text = "Prefer high-bitrate quality tags"
            isChecked = isAutoQualityEnabled(ctx)
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, 24)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean(KEY_AUTO_QUALITY, checked).apply()
            }
        }
        root.addView(qualitySwitch)

        val closeBtn = Button(ctx).apply {
            text = "Done"
            isAllCaps = false
            setBackgroundColor(Color.parseColor("#3F3F46"))
            setTextColor(Color.WHITE)
            setOnClickListener { dismiss() }
        }
        root.addView(closeBtn)

        return Dialog(ctx).apply {
            setContentView(root)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window?.setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            window?.setGravity(Gravity.CENTER)
            window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
    }
}

