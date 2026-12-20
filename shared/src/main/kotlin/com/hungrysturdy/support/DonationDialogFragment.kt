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

/** One polished, resource-free dialog for every Hungry Sturdy extension. */
object DonationDialogFragment {
    fun create(
        host: Activity,
        pluginName: String,
        options: DonationManager.Options = DonationManager.Options(),
        startOnSupport: Boolean = false,
        settings: (() -> Unit)? = null
    ): AlertDialog {
        fun dp(value: Int) = (value * host.resources.displayMetrics.density + .5f).toInt()
        fun tint(hex: String) = Color.parseColor(hex)
        fun panel(fill: String, end: String = fill, line: String = "#35425E", radius: Int = 18) =
            GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(tint(fill), tint(end))).apply {
                cornerRadius = dp(radius).toFloat()
                setStroke(dp(1), tint(line))
            }
        fun text(value: String, size: Float, color: String = "#F8FAFF", weight: Boolean = false) =
            TextView(host).apply {
                this.text = value
                textSize = size
                setTextColor(tint(color))
                includeFontPadding = false
                setLineSpacing(dp(3).toFloat(), 1f)
                if (weight) setTypeface(typeface, Typeface.BOLD)
            }
        fun column() = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }
        fun LinearLayout.add(view: View, gap: Int = 0) {
            addView(view, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(gap) })
        }
        fun action(
            label: String,
            fill: String = "#1D2940",
            end: String = fill,
            line: String = "#35425E",
            height: Int = 52
        ) = text(label, 14f, "#FFFFFF", true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(height)
            isClickable = true
            isFocusable = true
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = RippleDrawable(ColorStateList.valueOf(tint("#55FFFFFF")),
                StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_focused), panel(fill, end, "#B4CDFF", 16))
                    addState(intArrayOf(), panel(fill, end, line, 16))
                }, null)
        }
        fun card() = column().apply {
            setPadding(dp(15), dp(14), dp(15), dp(14))
            background = panel("#1D2940", "#192438", "#35445F", 18)
        }
        val root = column().apply {
            setPadding(dp(20), dp(18), dp(20), dp(18))
            background = panel("#202A45", "#0D1627", "#43516E", 26)
        }
        val scroll = ScrollView(host).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            addView(root)
        }
        val dialog = AlertDialog.Builder(host).setView(scroll).create()

        val header = LinearLayout(host).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(View(host).apply {
            background = IndiaEmblem()
            contentDescription = "India"
        }, LinearLayout.LayoutParams(dp(46), dp(46)))
        header.addView(column().apply {
            add(text("HUNGRY STURDY", 10f, "#9DAFFC", true))
            add(text(pluginName, 18f, "#FFFFFF", true), 3)
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(11) })
        header.addView(action("×", "#25314A", height = 42).apply {
            textSize = 22f
            contentDescription = "Close support"
            setOnClickListener { dialog.dismiss() }
        }, LinearLayout.LayoutParams(dp(42), dp(42)))
        root.add(header)
        root.add(View(host).apply { background = panel("#7280F7", "#2EADE4", "#7280F7", 2) },
            14)
        (root.getChildAt(root.childCount - 1).layoutParams as LinearLayout.LayoutParams).height = dp(2)

        val community = column()
        val support = column()
        root.add(community)
        root.add(support)
        val feedback = text("", 12f, "#A9D8EF").apply {
            gravity = Gravity.CENTER
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        fun showSupport(donate: Boolean) {
            community.visibility = if (donate) View.GONE else View.VISIBLE
            support.visibility = if (donate) View.VISIBLE else View.GONE
            feedback.text = ""
            scroll.post { scroll.scrollTo(0, 0) }
        }
        community.add(View(host).apply {
            background = IndiaEmblem()
            contentDescription = "India"
        }, 20)
        (community.getChildAt(0).layoutParams as LinearLayout.LayoutParams).apply {
            width = dp(88)
            height = dp(88)
            gravity = Gravity.CENTER_HORIZONTAL
        }
        community.add(text("Need help with a plugin?", 23f, "#FFFFFF", true).apply {
            gravity = Gravity.CENTER
        }, 17)
        community.add(text("Join " + pluginName + ".", 22f, "#59C3F7", true).apply {
            gravity = Gravity.CENTER
        }, 3)
        community.add(text("Report broken sources, share bug reports, request plugin fixes or ask the community for help.", 14f, "#B9C8DD").apply {
            gravity = Gravity.CENTER
        }, 12)
        val topics = LinearLayout(host)
        topics.addView(action("♧  Broken Sources", height = 43).apply {
            textSize = 12f
            contentDescription = "Report broken sources in Telegram"
            setOnClickListener { feedback.text = DonationManager.openTelegram(host) }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        topics.addView(action("✦  Plugin Requests", height = 43).apply {
            textSize = 12f
            contentDescription = "Request a plugin in Telegram"
            setOnClickListener { feedback.text = DonationManager.openTelegram(host) }
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        community.add(topics, 18)
        community.add(action("➤   Join Telegram Group   ↗", "#27B0E8", "#168AC8", "#58C4EE", 56).apply {
            contentDescription = "Join MovieFox Telegram group"
            setOnClickListener { feedback.text = DonationManager.openTelegram(host) }
        }, 17)
        community.add(text("t.me/moviefoxchat", 11f, "#8FA8C9").apply { gravity = Gravity.CENTER }, 8)
        val projects = LinearLayout(host)
        projects.addView(action("HungrySturdy  ·  GitHub  ↗", height = 46).apply {
            contentDescription = "Open HungrySturdy GitHub repository"
            setOnClickListener {
                feedback.text = DonationManager.openProject(host, "https://github.com/techmind09/hungrysturdy", "HungrySturdy GitHub")
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        projects.addView(action("Nuvio  ·  GitHub  ↗", height = 46).apply {
            contentDescription = "Open Nuvio HungrySturdy GitHub repository"
            setOnClickListener {
                feedback.text = DonationManager.openProject(host, "https://github.com/techmind09/nuvio-hungrysturdy", "Nuvio GitHub")
            }
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(8) })
        community.add(projects, 10)
        community.add(action("Stremio Add-on  ·  VegaMovies  ↗", "#1C786D", "#14544F", "#43D7C4", 48).apply {
            contentDescription = "Open HungrySturdy VegaMovies Stremio add-on"
            setOnClickListener {
                feedback.text = DonationManager.openProject(host, "https://stremio-addons.net/addons/hungrysturdy-vegamovies?preview=true", "Stremio add-on")
            }
        }, 8)
        community.add(action("♥   Support Development", "#7568F7", "#514BD0", "#9587FF", 54).apply {
            setOnClickListener { showSupport(true) }
        }, 14)

        support.add(text("SUPPORT  /  INDIA", 10f, "#B7A8FF", true), 20)
        support.add(text("Keep the stories\ncoming.", 27f, "#FFFFFF", true), 8)
        support.add(text("A small contribution helps maintain every plugin. Supporting is completely optional.", 14f, "#B9C8DD"), 10)
        val payee = card()
        payee.add(text("UPI  ·  INR", 10f, "#A9A4FF", true))
        payee.add(text(options.upiId, 19f, "#FFFFFF", true).apply { setTextIsSelectable(true) }, 9)
        payee.add(text(options.payeeName, 12f, "#A9BCD3"), 5)
        support.add(payee, 16)
        support.add(text("CHOOSE AMOUNT", 10f, "#A9BCD3", true), 17)

        val amountInput = EditText(host).apply {
            hint = "Enter custom amount in ₹"
            contentDescription = "Donation amount in rupees"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            filters = arrayOf<InputFilter>(InputFilter.LengthFilter(12))
            setSingleLine(true)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setHintTextColor(tint("#8699B4"))
            textSize = 17f
            minHeight = dp(50)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = panel("#121D30", line = "#435475", radius = 14)
        }
        val pay = action("Choose an amount", "#7568F7", "#514BD0", "#9587FF", 54)
        val chips = mutableListOf<Pair<Int, TextView>>()
        val presets = options.presets.filter { it > 0 }.distinct().take(6)
        presets.chunked(if (host.resources.configuration.screenWidthDp >= 360) 4 else 2).forEach { values ->
            val row = LinearLayout(host)
            values.forEachIndexed { index, value ->
                val chip = action("₹" + value, height = 46).apply {
                    textSize = 13f
                    contentDescription = "Select ₹" + value
                    setOnClickListener { amountInput.setText(value.toString()); amountInput.setSelection(amountInput.text.length) }
                }
                chips.add(value to chip)
                row.addView(chip, LinearLayout.LayoutParams(0, -2, 1f).apply {
                    if (index > 0) marginStart = dp(6)
                })
            }
            support.add(row, 8)
        }
        support.add(amountInput, 10)
        fun refreshAmount() {
            val raw = amountInput.text.toString()
            val amount = DonationManager.amount(raw)
            pay.isEnabled = amount != null
            pay.alpha = if (amount == null) .55f else 1f
            pay.text = if (amount == null) "Choose an amount"
                else "♥   Support ₹" + amount.stripTrailingZeros().toPlainString() + "   ↗"
            amountInput.error = if (raw.isNotBlank() && amount == null)
                "Enter a positive amount with up to 2 decimals" else null
            chips.forEach { (value, chip) ->
                val selected = amount?.compareTo(value.toBigDecimal()) == 0
                chip.text = (if (selected) "✓  " else "") + "₹" + value
                chip.background = panel(if (selected) "#47437D" else "#1D2940",
                    line = if (selected) "#A79BFF" else "#35425E", radius = 14)
            }
        }
        amountInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = refreshAmount()
            override fun afterTextChanged(s: Editable?) {}
        })
        options.initialAmount?.takeIf { it > 0 }?.let { amountInput.setText(it.toString()) }
        refreshAmount()
        pay.setOnClickListener {
            DonationManager.amount(amountInput.text.toString())?.let { amount ->
                feedback.text = try { DonationManager.launchUpi(host, options, amount) }
                catch (_: IllegalArgumentException) { "Invalid UPI details. Ask for help in Telegram." }
            }
        }
        support.add(pay, 13)
        support.add(action("Copy UPI ID", height = 44).apply {
            setOnClickListener {
                feedback.text = if (DonationManager.copyToClipboard(host, "UPI ID", options.upiId))
                    "UPI ID copied." else "Unable to copy. Use the ID above."
            }
        }, 8)
        support.add(text("Confirm the recipient and amount in your UPI app.", 11f, "#94A9C5").apply {
            gravity = Gravity.CENTER
        }, 10)
        support.add(action("←  Back to community", height = 44).apply {
            setOnClickListener { showSupport(false) }
        }, 12)

        root.add(feedback, 9)
        if (settings != null) root.add(action("Plugin settings", height = 44).apply {
            setOnClickListener { dialog.dismiss(); settings() }
        }, 13)
        root.add(text("Maybe later", 13f, "#94A9C5", true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(40)
            isClickable = true
            isFocusable = true
            setOnClickListener { dialog.dismiss() }
        }, 9)
        showSupport(startOnSupport)
        dialog.setCanceledOnTouchOutside(true)
        dialog.setOnShowListener {
            dialog.window?.apply {
                setBackgroundDrawableResource(android.R.color.transparent)
                setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                val metrics = host.resources.displayMetrics
                setLayout(minOf((metrics.widthPixels * .94f).toInt(), dp(440)), -2)
            }
            if (startOnSupport) pay.requestFocus() else community.getChildAt(5).requestFocus()
        }
        return dialog
    }
}
