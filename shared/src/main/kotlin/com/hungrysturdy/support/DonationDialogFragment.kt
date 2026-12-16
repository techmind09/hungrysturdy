package com.hungrysturdy.support

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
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
import kotlin.math.cos
import kotlin.math.sin

/** Circular India emblem drawn locally so every extension can use it without resources. */
private class IndiaEmblem : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun draw(canvas: Canvas) {
        val size = minOf(bounds.width(), bounds.height()).toFloat()
        if (size <= 0f) return
        canvas.save()
        canvas.translate(bounds.exactCenterX(), bounds.exactCenterY())
        canvas.scale(size / 100f, size / 100f)
        paint.style = Paint.Style.FILL
        paint.shader = android.graphics.SweepGradient(0f, 0f,
            intArrayOf(0xffffa326.toInt(), 0xff43c88d.toInt(), 0xff55b8ff.toInt(),
                0xff856aff.toInt(), 0xffffa326.toInt()), null)
        canvas.drawCircle(0f, 0f, 49f, paint)
        paint.shader = null
        paint.color = 0xff101827.toInt()
        canvas.drawCircle(0f, 0f, 45f, paint)
        val clip = android.graphics.Path().apply { addCircle(0f, 0f, 41f, android.graphics.Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(clip)
        paint.color = Color.WHITE
        canvas.drawRect(-42f, -42f, 42f, 42f, paint)
        paint.color = 0xffff9427.toInt()
        canvas.drawRect(-42f, -42f, 42f, -14f, paint)
        paint.color = 0xff168b32.toInt()
        canvas.drawRect(-42f, 14f, 42f, 42f, paint)
        paint.color = 0xff173779.toInt()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.3f
        canvas.drawCircle(0f, 0f, 10f, paint)
        paint.strokeWidth = 0.65f
        for (i in 0 until 24) {
            val angle = i * Math.PI / 12
            canvas.drawLine(0f, 0f, (cos(angle) * 9).toFloat(), (sin(angle) * 9).toFloat(), paint)
        }
        paint.style = Paint.Style.FILL
        canvas.drawCircle(0f, 0f, 1.8f, paint)
        canvas.restore()
        canvas.restore()
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Native dialog shared by all extensions. */
object DonationDialogFragment {
    fun create(
        host: Activity,
        pluginName: String,
        options: DonationManager.Options = DonationManager.Options(),
        startOnSupport: Boolean = false,
        settings: (() -> Unit)? = null
    ): AlertDialog {
        fun dp(v: Int) = (v * host.resources.displayMetrics.density + 0.5f).toInt()
        fun color(v: String) = Color.parseColor(v)
        fun shape(a: String, b: String = a, stroke: String = "#34415C", radius: Int = 16) =
            GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(color(a), color(b))).apply {
                cornerRadius = dp(radius).toFloat()
                setStroke(dp(1), color(stroke))
            }
        fun column() = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }
        fun label(value: String, size: Float, tint: String = "#EDF2FC", bold: Boolean = false) =
            TextView(host).apply {
                text = value
                textSize = size
                setTextColor(color(tint))
                gravity = Gravity.CENTER
                setLineSpacing(dp(3).toFloat(), 1f)
                if (bold) setTypeface(typeface, Typeface.BOLD)
            }
        fun button(value: String, a: String = "#202C42", b: String = a, stroke: String = "#34415C") =
            Button(host).apply {
                text = value
                textSize = 14f
                isAllCaps = false
                setTextColor(Color.WHITE)
                setTypeface(typeface, Typeface.BOLD)
                minHeight = dp(48)
                minimumWidth = 0
                setPadding(dp(8), dp(8), dp(8), dp(8))
                background = RippleDrawable(ColorStateList.valueOf(color("#448DD8FF")),
                    StateListDrawable().apply {
                        addState(intArrayOf(android.R.attr.state_focused), shape(a, b, "#A8CFFF"))
                        addState(intArrayOf(), shape(a, b, stroke))
                    }, null)
                stateListAnimator = null
            }
        fun LinearLayout.item(view: View, gap: Int = 0) {
            addView(view, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(gap) })
        }
        val root = column().apply {
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = shape("#202B45", "#101824", "#405071", 26)
        }
        val scroll = ScrollView(host).apply { isVerticalScrollBarEnabled = false; addView(root) }
        val dialog = AlertDialog.Builder(host).setView(scroll).create()
        val header = LinearLayout(host).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(label("▶", 18f, "#B6C8FF", true).apply {
            background = shape("#302D54", stroke = "#63588C", radius = 14)
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        header.addView(column().apply {
            item(label("HUNGRY STURDY", 10f, "#A99CFF", true).apply { gravity = Gravity.START })
            item(label(pluginName, 16f, "#FFFFFF", true).apply { gravity = Gravity.START }, 2)
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(10) })
        header.addView(button("×").apply {
            textSize = 22f
            contentDescription = "Close"
            setOnClickListener { dialog.dismiss() }
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        root.item(header)
        val emblem = View(host).apply {
            background = IndiaEmblem()
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        root.addView(emblem, LinearLayout.LayoutParams(dp(84), dp(84)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(20)
        })

        val community = column()
        val support = column()
        root.item(community)
        root.item(support)
        val status = label("", 12f, "#A9B9D2").apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val supportButton = button("♥  Support Development (UPI)", "#7068FF", "#514DD0", "#8C82FF")
        val back = button("←  Community")
        fun select(donate: Boolean) {
            community.visibility = if (donate) View.GONE else View.VISIBLE
            support.visibility = if (donate) View.VISIBLE else View.GONE
            status.text = ""
            scroll.post { scroll.scrollTo(0, 0) }
        }
        community.item(label("Need help with a plugin?", 23f, "#FFFFFF", true), 16)
        community.item(label("Join the community.", 21f, "#44C3F2", true), 3)
        community.item(label("Report broken sources, request fixes and connect with other users on Telegram.", 14f, "#B8C5DB"), 10)
        val topics = LinearLayout(host)
        topics.addView(label("●  Broken sources", 12f, "#B9DDF4", true).apply {
            background = shape("#1C293D")
            setPadding(dp(4), dp(12), dp(4), dp(12))
        }, LinearLayout.LayoutParams(0, -2, 1f))
        topics.addView(label("◆  Plugin requests", 12f, "#D1C6FF", true).apply {
            background = shape("#1C293D")
            setPadding(dp(4), dp(12), dp(4), dp(12))
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        community.item(topics, 16)
        community.item(button("➤  Join Telegram Group", "#28AAE3", "#168BC7", "#46BCEA").apply {
            setOnClickListener { status.text = DonationManager.openTelegram(host) }
        }, 16)
        community.item(supportButton, 9)
        supportButton.setOnClickListener { select(true) }

        support.item(label("Support $pluginName?", 23f, "#FFFFFF", true), 16)
        support.item(label("Optional UPI support", 21f, "#A39AFF", true), 3)
        support.item(label("Help keep the plugins updated. Every contribution is optional.", 14f, "#B8C5DB"), 10)
        support.item(column().apply {
            background = shape("#1C283C", "#182235")
            setPadding(dp(12), dp(12), dp(12), dp(12))
            item(label("UPI ID  ·  INR", 11f, "#A99CFF", true))
            item(label(options.upiId, 18f, "#FFFFFF", true).apply { setTextIsSelectable(true) }, 5)
            item(label(options.payeeName, 12f, "#A9B9D2"), 3)
        }, 16)
        val input = EditText(host).apply {
            hint = "Custom amount (₹)"
            contentDescription = "Amount in rupees"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            filters = arrayOf<InputFilter>(InputFilter.LengthFilter(12))
            setSingleLine(true)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setHintTextColor(color("#91A0BA"))
            textSize = 16f
            minHeight = dp(48)
            background = shape("#131E30")
        }
        val pay = button("Continue to UPI", "#7068FF", "#514DD0", "#8C82FF")
        val chips = mutableListOf<Pair<Int, Button>>()
        support.item(label("CHOOSE AN AMOUNT", 11f, "#A9B9D2", true), 14)
        val presets = options.presets.filter { it > 0 }.distinct().take(4)
        presets.chunked(if (host.resources.configuration.screenWidthDp >= 360) 4 else 2).forEach { values ->
            val row = LinearLayout(host)
            values.forEachIndexed { index, value ->
                val chip = button("₹" + value).apply {
                    textSize = 13f
                    setOnClickListener { input.setText(value.toString()); input.setSelection(input.text.length) }
                }
                chips.add(value to chip)
                row.addView(chip, LinearLayout.LayoutParams(0, -2, 1f).apply { if (index > 0) marginStart = dp(5) })
            }
            support.item(row, 7)
        }
        support.item(input, 9)
        fun refresh() {
            val raw = input.text.toString()
            val amount = DonationManager.amount(raw)
            pay.isEnabled = amount != null
            pay.alpha = if (amount == null) 0.5f else 1f
            pay.text = if (amount == null) "Continue to UPI" else "♥  Support ₹" + amount.stripTrailingZeros().toPlainString() + "  ↗"
            input.error = if (raw.isNotBlank() && amount == null) "Enter a positive amount with up to 2 decimals" else null
            chips.forEach { (value, chip) ->
                val selected = amount?.compareTo(value.toBigDecimal()) == 0
                chip.text = (if (selected) "✓ " else "") + "₹" + value
                chip.background = RippleDrawable(ColorStateList.valueOf(color("#448DD8FF")),
                    shape(if (selected) "#34376C" else "#202C42", stroke = if (selected) "#9B8FFF" else "#34415C"), null)
            }
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = refresh()
            override fun afterTextChanged(s: Editable?) {}
        })
        options.initialAmount?.takeIf { it > 0 }?.let { input.setText(it.toString()) }
        refresh()
        pay.setOnClickListener {
            DonationManager.amount(input.text.toString())?.let { amount ->
                status.text = try { DonationManager.launchUpi(host, options, amount) }
                catch (_: IllegalArgumentException) { "Invalid payment details. Contact the Telegram group." }
            }
        }
        support.item(pay, 10)
        val actions = LinearLayout(host)
        actions.addView(button("Copy UPI ID").apply {
            setOnClickListener {
                status.text = if (DonationManager.copyToClipboard(host, "UPI ID", options.upiId))
                    "UPI ID copied." else "Unable to copy. Use the ID shown above."
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        actions.addView(back, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        back.setOnClickListener { select(false) }
        support.item(actions, 8)
        support.item(label("Confirm the recipient and amount in your UPI app.", 12f, "#A9B9D2"), 8)
        root.item(status, 5)
        if (settings != null) root.item(button("Plugin settings").apply {
            setOnClickListener { dialog.dismiss(); settings() }
        }, 12)
        root.item(button("Maybe later", "#172236").apply { setOnClickListener { dialog.dismiss() } }, 10)
        root.item(label("Hungry Sturdy  ·  Community support", 11f, "#91A0BA"), 12)
        select(startOnSupport)
        dialog.setCanceledOnTouchOutside(true)
        dialog.setOnShowListener {
            dialog.window?.apply {
                setBackgroundDrawableResource(android.R.color.transparent)
                setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                val metrics = host.resources.displayMetrics
                setLayout(minOf((metrics.widthPixels * 0.94f).toInt(), dp(480)), -2)
            }
            if (startOnSupport) pay.requestFocus() else supportButton.requestFocus()
        }
        return dialog
    }
}
