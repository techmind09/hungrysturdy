package com.hungrysturdy

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

class AllMoviesHubSettingsDialog(
    private val context: Context,
    private val onClearCache: (() -> Unit)? = null,
    private val onSaved: (() -> Unit)? = null
) {
    companion object {
        const val PREFS_NAME = "allmovieshub_prefs"
        const val KEY_MIRROR_URL = "mirror_url"
        const val KEY_USE_DIRECT_MIRRORS = "use_direct_mirrors"
        const val KEY_AUTO_QUALITY = "auto_quality"
        const val KEY_DEDUPE_POSTERS = "dedupe_posters"
        const val DEFAULT_MIRROR_URL = "https://allmovies.cam"

        private val mirrors = listOf(
            "https://allmovies.cam",
            "https://allmovieshub.ac",
            "https://allmovieshub.in"
        )

        fun getMirrorUrl(context: Context): String =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_MIRROR_URL, DEFAULT_MIRROR_URL)
                ?.trim()?.trimEnd('/')?.ifBlank { DEFAULT_MIRROR_URL }
                ?: DEFAULT_MIRROR_URL

        fun isDirectMirrorsEnabled(context: Context): Boolean =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_USE_DIRECT_MIRRORS, true)

        fun isAutoQualityEnabled(context: Context): Boolean =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_AUTO_QUALITY, true)

        fun isDedupePostersEnabled(context: Context): Boolean =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_DEDUPE_POSTERS, true)

        fun show(
            context: Context,
            onClearCache: (() -> Unit)? = null,
            onSaved: (() -> Unit)? = null
        ) {
            AllMoviesHubSettingsDialog(context, onClearCache, onSaved).show()
        }
    }

    fun show() {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val selectedMirror = getMirrorUrl(context)

        val dialog = Dialog(context).apply {
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window?.setGravity(Gravity.CENTER)
            window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 40, 48, 36)
            setBackgroundColor(Color.parseColor("#18181B"))
        }

        root.addView(TextView(context).apply {
            text = "AllMoviesHub Settings"
            textSize = 18f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, 20)
        })

        mirrors.forEach { mirror ->
            root.addView(Button(context).apply {
                text = mirror.removePrefix("https://")
                isAllCaps = false
                setBackgroundColor(
                    if (mirror == selectedMirror) Color.parseColor("#2563EB")
                    else Color.parseColor("#27272A")
                )
                setTextColor(Color.WHITE)
                setOnClickListener {
                    prefs.edit().putString(KEY_MIRROR_URL, mirror).apply()
                    onSaved?.invoke()
                    dialog.dismiss()
                }
            }, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 10 })
        }

        root.addView(Switch(context).apply {
            text = "Deduplicate posters across categories"
            isChecked = isDedupePostersEnabled(context)
            setTextColor(Color.WHITE)
            setPadding(0, 12, 0, 12)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean(KEY_DEDUPE_POSTERS, checked).apply()
            }
        })

        root.addView(Switch(context).apply {
            text = "Resolve direct mirrors"
            isChecked = isDirectMirrorsEnabled(context)
            setTextColor(Color.WHITE)
            setPadding(0, 8, 0, 12)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean(KEY_USE_DIRECT_MIRRORS, checked).apply()
            }
        })

        root.addView(Switch(context).apply {
            text = "Prefer quality badges"
            isChecked = isAutoQualityEnabled(context)
            setTextColor(Color.WHITE)
            setPadding(0, 8, 0, 20)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean(KEY_AUTO_QUALITY, checked).apply()
            }
        })

        root.addView(Button(context).apply {
            text = "Clear Cache"
            isAllCaps = false
            setBackgroundColor(Color.parseColor("#3F3F46"))
            setTextColor(Color.WHITE)
            setOnClickListener { onClearCache?.invoke() }
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = 10 })

        root.addView(Button(context).apply {
            text = "Save & Done"
            isAllCaps = false
            setBackgroundColor(Color.parseColor("#16A34A"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                onSaved?.invoke()
                dialog.dismiss()
            }
        })

        dialog.setContentView(root)
        dialog.window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        dialog.show()
    }
}

