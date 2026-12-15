package com.hungrysturdy.support

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Native, resource-free UI shared by phone and TV extensions. */
object DonationDialogFragment {
    fun create(
        host: Activity,
        pluginName: String,
        options: DonationManager.Options = DonationManager.Options(),
        startOnSupport: Boolean = false,
        settings: (() -> Unit)? = null
    ): AlertDialog {
        fun dp(v: Int) = (v * host.resources.displayMetrics.density).toInt()
        fun color(v: String) = Color.parseColor(v)
        fun shape(start: String, end: String = start, border: String = "#2B354B", radius: Int = 18) =
            GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(color(start), color(end))).apply {
                cornerRadius = dp(radius).toFloat()
                setStroke(dp(1), color(border))
            }
        fun column() = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }
        fun label(value: String, size: Float, tint: String = "#E9EEF9", bold: Boolean = false) =
            TextView(host).apply {
                text = value
                textSize = size
                setTextColor(color(tint))
                setLineSpacing(dp(3).toFloat(), 1f)
                if (bold) setTypeface(typeface, Typeface.BOLD)
            }
        fun button(value: String, primary: Boolean = false) = Button(host).apply {
            text = value
            textSize = 14f
            isAllCaps = false
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            minHeight = dp(48)
            minimumWidth = 0
            setPadding(dp(10), dp(10), dp(10), dp(10))
            val states = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), shape("#304C71", border = "#8BDDFF"))
                addState(intArrayOf(), if (primary) shape("#7460EF", "#4D49C7", "#887AFF") else shape("#192337"))
            }
            background = RippleDrawable(ColorStateList.valueOf(color("#447ECFFF")), states, null)
        }
        fun LinearLayout.item(view: View, gap: Int = 12) {
            addView(view, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(gap) })
        }
        val root = column().apply {
            setPadding(dp(20), dp(18), dp(20), dp(18))
            background = shape("#1A2137", "#0D1422", "#3B4660", 26)
        }
        val scroll = ScrollView(host).apply { isFillViewport = false; addView(root) }
        val dialog = AlertDialog.Builder(host).setView(scroll).create()
        val header = LinearLayout(host).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(label("MF", 22f, "#A69AFF", true).apply {
            gravity = Gravity.CENTER
            background = shape("#312C52", border = "#655690", radius = 14)
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        header.addView(column().apply {
            item(label("MOVIEFOX COMMUNITY", 11f, "#A69AFF", true), 0)
            item(label(pluginName, 15f, "#FFFFFF", true), 2)
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
        header.addView(button("×").apply {
            contentDescription = "Close support dialog"
            textSize = 22f
            setOnClickListener { dialog.dismiss() }
        }, LinearLayout.LayoutParams(dp(48), -2))
        root.item(header, 0)

        val tabs = LinearLayout(host)
        val communityTab = button("Community")
        val supportTab = button("Support")
        tabs.addView(communityTab, LinearLayout.LayoutParams(0, -2, 1f))
        tabs.addView(supportTab, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        root.item(tabs, 20)

        val community = column()
        community.item(label("Your plugin crew.\nOne tap away.", 27f, bold = true), 22)
        community.item(label("Broken source? Need a fix? Join MovieFox Chat for help, reports and plugin requests.", 15f, "#B4C0D6"))
        val topics = column().apply {
            background = shape("#161F30")
            setPadding(dp(16), dp(14), dp(16), dp(14))
            item(label("01   REPORT A BROKEN SOURCE", 12f, "#87D8F6", true), 0)
            item(label("02   REQUEST A PLUGIN FIX", 12f, "#C0B3FF", true), 14)
            item(label("03   CHAT WITH THE COMMUNITY", 12f, "#91DFCB", true), 14)
        }
        community.item(topics, 20)
        val communityStatus = label("", 12f, "#9BAAC5")
        community.item(button("Join Telegram  ↗", true).apply {
            setOnClickListener { communityStatus.text = DonationManager.openTelegram(host) }
        }, 18)
        community.item(label("t.me/moviefoxchat", 12f, "#93A4C2").apply { gravity = Gravity.CENTER }, 8)
        community.item(communityStatus, 4)

        val support = column()
        support.item(label("A little support.\nMore late-night builds.", 26f, bold = true), 22)
        support.item(label("Help keep the plugins moving. Every contribution is optional.", 14f, "#B4C0D6"))
        val recipient = column().apply {
            background = shape("#191F36", "#1D2540", "#3A4363")
            setPadding(dp(16), dp(14), dp(16), dp(14))
            item(label("SUPPORT VIA UPI  ·  INR", 11f, "#B3A4FF", true), 0)
            item(label(options.upiId, 19f, "#FFFFFF", true).apply { setTextIsSelectable(true) }, 8)
            item(label(options.payeeName, 12f, "#A6B4CF"), 4)
        }
        support.item(recipient, 18)
        support.item(label("CHOOSE AN AMOUNT", 11f, "#AABAD3", true), 20)
        val input = EditText(host).apply {
            hint = "Custom amount (₹)"
            contentDescription = "Support amount in rupees"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            filters = arrayOf<InputFilter>(InputFilter.LengthFilter(12))
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(color("#8191AD"))
            textSize = 17f
            minHeight = dp(52)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = shape("#10192A", border = "#3D4A65", radius = 12)
        }
        val chips = mutableListOf<Pair<Int, Button>>()
        options.presets.filter { it > 0 }.distinct().take(6).chunked(2).forEach { pair ->
            val row = LinearLayout(host)
            pair.forEachIndexed { index, value ->
                val chip = button("₹$value").apply {
                    contentDescription = "Select $value rupees"
                    setOnClickListener {
                        input.setText(value.toString())
                        input.setSelection(input.text.length)
                    }
                }
                chips.add(value to chip)
                row.addView(chip, LinearLayout.LayoutParams(0, -2, 1f).apply { if (index > 0) marginStart = dp(8) })
            }
            support.item(row, 8)
        }
        support.item(input)
        val feedback = label("Choose a preset or enter your own amount.", 12f, "#9BAAC5").apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val pay = button("Continue to UPI", true)
        fun refresh() {
            val raw = input.text.toString()
            val amount = DonationManager.amount(raw)
            pay.isEnabled = amount != null
            pay.alpha = if (pay.isEnabled) 1f else 0.45f
            pay.text = if (amount != null) "Support ₹" + amount.stripTrailingZeros().toPlainString() + "  ↗" else "Continue to UPI"
            input.error = if (raw.isNotBlank() && amount == null) "Enter a positive amount with up to 2 decimals" else null
            chips.forEach { (value, chip) ->
                val selected = amount?.compareTo(value.toBigDecimal()) == 0
                chip.isSelected = selected
                chip.text = if (selected) "✓ ₹$value" else "₹$value"
                chip.setTextColor(color(if (selected) "#C9BFFF" else "#FFFFFF"))
            }
            feedback.text = if (amount == null) "Choose a preset or enter your own amount."
                else "Confirm the amount and recipient in your UPI app."
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = refresh()
            override fun afterTextChanged(s: Editable?) {}
        })
        options.initialAmount?.takeIf { it > 0 }?.let { input.setText(it.toString()) }
        refresh()
        pay.setOnClickListener {
            val amount = DonationManager.amount(input.text.toString())
            if (amount != null) {
                feedback.text = try { DonationManager.launchUpi(host, options, amount) }
                catch (_: IllegalArgumentException) { "Invalid payment details. Please contact the Telegram group." }
            }
        }
        support.item(pay, 16)
        support.item(button("Copy UPI ID").apply {
            setOnClickListener {
                feedback.text = if (DonationManager.copyToClipboard(host, "UPI ID", options.upiId))
                    "UPI ID copied. Paste it into your payment app." else "Unable to copy. Use the UPI ID shown above."
            }
        }, 8)
        support.item(feedback, 10)
        support.item(label("Optional support · No payment required to use plugins", 11f, "#8496B4"), 10)

        root.item(community, 0)
        root.item(support, 0)
        fun selectTab(donate: Boolean) {
            community.visibility = if (donate) View.GONE else View.VISIBLE
            support.visibility = if (donate) View.VISIBLE else View.GONE
            communityTab.isSelected = !donate
            supportTab.isSelected = donate
            communityTab.text = if (!donate) "● Community" else "Community"
            supportTab.text = if (donate) "● Support" else "Support"
            communityTab.setTextColor(color(if (!donate) "#C1B4FF" else "#93A4C2"))
            supportTab.setTextColor(color(if (donate) "#C1B4FF" else "#93A4C2"))
            scroll.post { scroll.smoothScrollTo(0, 0) }
        }
        communityTab.setOnClickListener { selectTab(false) }
        supportTab.setOnClickListener { selectTab(true) }
        selectTab(startOnSupport)
        if (settings != null) root.item(button("Plugin settings").apply {
            setOnClickListener { dialog.dismiss(); settings() }
        }, 18)
        root.item(button("Maybe later").apply { setOnClickListener { dialog.dismiss() } }, 8)
        dialog.setCanceledOnTouchOutside(true)
        dialog.setOnShowListener {
            dialog.window?.apply {
                setBackgroundDrawableResource(android.R.color.transparent)
                setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                val metrics = host.resources.displayMetrics
                setLayout(minOf((metrics.widthPixels * 0.94f).toInt(), dp(480)),
                    minOf((metrics.heightPixels * 0.88f).toInt(), dp(760)))
            }
            // Keep focus out of the amount field until explicitly selected.
            if (startOnSupport) supportTab.requestFocus() else communityTab.requestFocus()
        }
        return dialog
    }
}
