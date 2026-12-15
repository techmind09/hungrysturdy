package com.hungrysturdy.support

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/** Native, resource-free glassmorphic community & support dialog for phone and TV. */
object DonationDialogFragment {

    fun create(
        host: Activity,
        pluginName: String,
        options: DonationManager.Options = DonationManager.Options(),
        startOnSupport: Boolean = false,
        settings: (() -> Unit)? = null
    ): AlertDialog {
        val density = host.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        fun dpf(v: Float) = v * density
        fun color(v: String) = Color.parseColor(v)

        fun cardDrawable(
            top: String,
            bottom: String = top,
            border: String = "#2B3754",
            radiusDp: Float = 14f,
            strokeDp: Float = 1f
        ): GradientDrawable = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(color(top), color(bottom))
        ).apply {
            cornerRadius = dpf(radiusDp)
            if (strokeDp > 0f) setStroke(dpf(strokeDp).toInt().coerceAtLeast(1), color(border))
        }

        fun pillDrawable(
            fill: String = "#1C243B",
            border: String = "#313F60",
            radiusDp: Float = 11f
        ): GradientDrawable = GradientDrawable().apply {
            setColor(color(fill))
            cornerRadius = dpf(radiusDp)
            setStroke(dp(1).coerceAtLeast(1), color(border))
        }

        fun circleDrawable(fill: String = "#1C243B", border: String = "#313F60"): GradientDrawable =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color(fill))
                setStroke(dp(1).coerceAtLeast(1), color(border))
            }

        fun rippleBg(
            normal: Drawable,
            focused: Drawable = cardDrawable("#2A3D61", "#20304F", "#7DD3FC", 14f, 1.5f),
            rippleHex: String = "#38FFFFFF"
        ): Drawable {
            val states = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), focused)
                addState(intArrayOf(), normal)
            }
            return RippleDrawable(ColorStateList.valueOf(color(rippleHex)), states, null)
        }

        fun column() = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL }

        fun text(
            value: String,
            sizeSp: Float,
            tint: String = "#F1F5F9",
            bold: Boolean = false,
            center: Boolean = false
        ) = TextView(host).apply {
            text = value
            textSize = sizeSp
            setTextColor(color(tint))
            setLineSpacing(dpf(3.5f), 1f)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            if (center) gravity = Gravity.CENTER_HORIZONTAL
        }

        fun LinearLayout.addItem(view: View, topDp: Int = 12, width: Int = LinearLayout.LayoutParams.MATCH_PARENT) {
            addView(view, LinearLayout.LayoutParams(width, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(topDp)
            })
        }

        fun ctaButton(
            labelText: String,
            startHex: String,
            endHex: String,
            glowHex: String,
            icon: Drawable?,
            onClick: () -> Unit
        ): LinearLayout {
            val normal = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(color(startHex), color(endHex))
            ).apply {
                cornerRadius = dpf(14f)
                setStroke(dp(1), Color.argb(40, 255, 255, 255))
            }
            val focused = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(color(startHex), color(endHex))
            ).apply {
                cornerRadius = dpf(14f)
                setStroke(dp(2), color("#E0F2FE"))
            }
            return LinearLayout(host).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                minimumHeight = dp(50)
                setPadding(dp(16), dp(12), dp(16), dp(12))
                background = rippleBg(normal, focused, "#40FFFFFF")
                elevation = dpf(8f)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    outlineSpotShadowColor = color(glowHex)
                    outlineAmbientShadowColor = color(glowHex)
                }
                if (icon != null) {
                    addView(ImageView(host).apply {
                        setImageDrawable(icon)
                    }, LinearLayout.LayoutParams(dp(20), dp(20)).apply {
                        marginEnd = dp(10)
                    })
                }
                addView(text(labelText, 15f, "#FFFFFF", bold = true).apply {
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                })
                setOnClickListener { onClick() }
            }
        }

        fun subtleButton(labelText: String, onClick: () -> Unit): TextView =
            text(labelText, 13.5f, "#DCE4F2", bold = true, center = true).apply {
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                minHeight = dp(44)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                background = rippleBg(
                    pillDrawable("#171F33", "#2D3A58", 12f),
                    pillDrawable("#243354", "#7DD3FC", 12f)
                )
                setOnClickListener { onClick() }
            }

        val root = column().apply {
            setPadding(dp(18), dp(16), dp(18), dp(14))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(color("#1C243D"), color("#131A2C"), color("#0D121E"))
            ).apply {
                cornerRadius = dpf(24f)
                setStroke(dp(1).coerceAtLeast(1), color("#2F3D5E"))
            }
        }

        val scroll = ScrollView(host).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = false
            addView(root)
        }
        val dialog = AlertDialog.Builder(host).setView(scroll).create()

        // ── Top Bar: [Repo/Plugin Pill]   [Month Year Pill]  [×] ──
        val monthYear = SimpleDateFormat("MMMM yyyy", Locale.US).format(Date())
        val topBar = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val repoBadge = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pillDrawable("#1E2640", "#344366", 11f)
            setPadding(dp(10), dp(6), dp(14), dp(6))
            minimumHeight = dp(34)
            addView(ImageView(host).apply {
                setImageDrawable(RepoMarkDrawable(density))
            }, LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(8) })
            addView(text(pluginName, 13f, "#E2E8F0", bold = true).apply {
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            })
        }
        topBar.addView(repoBadge, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(10)
        })

        val dateBadge = text(monthYear, 12f, "#94A3B8", bold = false, center = true).apply {
            gravity = Gravity.CENTER
            isSingleLine = true
            background = pillDrawable("#1E2640", "#344366", 11f)
            setPadding(dp(11), dp(6), dp(11), dp(6))
            minHeight = dp(34)
        }
        topBar.addView(dateBadge, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(8)
        })

        val closeBtn = TextView(host).apply {
            text = "✕"
            textSize = 14f
            setTextColor(color("#94A3B8"))
            gravity = Gravity.CENTER
            contentDescription = "Close dialog"
            isClickable = true
            isFocusable = true
            background = rippleBg(
                circleDrawable("#1E2640", "#344366"),
                circleDrawable("#2C3B5E", "#7DD3FC")
            )
            setOnClickListener { dialog.dismiss() }
        }
        topBar.addView(closeBtn, LinearLayout.LayoutParams(dp(34), dp(34)))
        root.addItem(topBar, 0)

        // ── Center Circular Emblem (Vibrant Gradient Ring + Tricolour Chakra) ──
        val emblem = ImageView(host).apply {
            setImageDrawable(DesiRingEmblemDrawable(density))
            contentDescription = "$pluginName emblem"
        }
        val emblemWrap = LinearLayout(host).apply {
            gravity = Gravity.CENTER
            addView(emblem, LinearLayout.LayoutParams(dp(96), dp(96)))
        }
        root.addItem(emblemWrap, 20)

        // ── Community View (Exact Desi Repo style) ──
        val communityView = column().apply { gravity = Gravity.CENTER_HORIZONTAL }

        communityView.addItem(
            text("Need help with a plugin?", 22f, "#FFFFFF", bold = true, center = true),
            16
        )
        communityView.addItem(
            text("Join $pluginName.", 22f, "#29B6F6", bold = true, center = true),
            2
        )
        communityView.addItem(
            text(
                "Report broken sources, share bug reports, request plugin fixes, or ask for help. Join the $pluginName community to connect with other users and stay updated.",
                13.5f,
                "#A3B3CE",
                bold = false,
                center = true
            ).apply { setPadding(dp(4), 0, dp(4), 0) },
            12
        )

        // Two side-by-side feature pills: Broken Sources | Plugin Requests
        val pillsRow = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        fun featurePill(emoji: String, title: String): LinearLayout = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = pillDrawable("#161E31", "#2B3754", 12f)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            minimumHeight = dp(42)
            addView(text(emoji, 14f, "#FFFFFF").apply {
                setPadding(0, 0, dp(7), 0)
            })
            addView(text(title, 12.5f, "#E2E8F0", bold = true).apply {
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            })
        }
        pillsRow.addView(
            featurePill("🐞", "Broken Sources"),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
        )
        pillsRow.addView(
            featurePill("🧩", "Plugin Requests"),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        communityView.addItem(pillsRow, 18)

        val communityStatus = text("", 12f, "#7DD3FC", center = true).apply {
            visibility = View.GONE
        }

        val telegramBtn = ctaButton(
            labelText = "Join Telegram Group",
            startHex = "#2EA7E0",
            endHex = "#2090CB",
            glowHex = "#29A9E5",
            icon = TelegramIconDrawable(density)
        ) {
            communityStatus.text = DonationManager.openTelegram(host)
            communityStatus.visibility = View.VISIBLE
        }
        communityView.addItem(telegramBtn, 16)

        lateinit var showMode: (Boolean) -> Unit

        val supportCtaBtn = ctaButton(
            labelText = "Support Development (UPI)",
            startHex = "#6F70F8",
            endHex = "#5A5BE6",
            glowHex = "#6366F1",
            icon = HeartIconDrawable(density)
        ) {
            showMode(true)
        }
        communityView.addItem(supportCtaBtn, 11)
        communityView.addItem(communityStatus, 8)

        // ── Support / UPI View (Matching sleek glass card style) ──
        val supportView = column().apply { gravity = Gravity.CENTER_HORIZONTAL }

        supportView.addItem(
            text("Support $pluginName?", 21f, "#FFFFFF", bold = true, center = true),
            16
        )
        supportView.addItem(
            text("Optional UPI Support.", 21f, "#7B7CFF", bold = true, center = true),
            2
        )
        supportView.addItem(
            text(
                "Help keep plugins updated & late-night builds running. Every contribution is completely optional.",
                13f,
                "#A3B3CE",
                bold = false,
                center = true
            ).apply { setPadding(dp(4), 0, dp(4), 0) },
            10
        )

        val recipientCard = column().apply {
            background = pillDrawable("#161E31", "#2F3D5E", 14f)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            gravity = Gravity.CENTER_HORIZONTAL
            addItem(text("UPI ID  ·  INR", 10.5f, "#818CF8", bold = true, center = true), 0)
            addItem(text(options.upiId, 18f, "#FFFFFF", bold = true, center = true).apply {
                setTextIsSelectable(true)
            }, 5)
            addItem(text(options.payeeName, 12f, "#94A3B8", center = true), 2)
        }
        supportView.addItem(recipientCard, 14)

        val amountInput = EditText(host).apply {
            hint = "Custom amount (₹)"
            contentDescription = "Support amount in rupees"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            filters = arrayOf<InputFilter>(InputFilter.LengthFilter(12))
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(color("#7C8CA8"))
            textSize = 15.5f
            gravity = Gravity.CENTER
            minHeight = dp(48)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = pillDrawable("#101727", "#334263", 12f)
        }

        val chips = mutableListOf<Pair<Int, TextView>>()
        val presets = options.presets.filter { it > 0 }.distinct().take(4)
        if (presets.isNotEmpty()) {
            val chipRow = LinearLayout(host).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            presets.forEachIndexed { idx, value ->
                val chip = text("₹$value", 13.5f, "#E2E8F0", bold = true, center = true).apply {
                    gravity = Gravity.CENTER
                    isClickable = true
                    isFocusable = true
                    minHeight = dp(42)
                    contentDescription = "Select $value rupees"
                    background = rippleBg(pillDrawable("#161E31", "#2B3754", 11f))
                    setOnClickListener {
                        amountInput.setText(value.toString())
                        amountInput.setSelection(amountInput.text.length)
                    }
                }
                chips.add(value to chip)
                chipRow.addView(chip, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx > 0) marginStart = dp(7)
                })
            }
            supportView.addItem(chipRow, 12)
        }
        supportView.addItem(amountInput, 10)

        val feedback = text("Choose a preset or enter your own amount.", 11.8f, "#94A3B8", center = true).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }

        lateinit var payLabelTv: TextView
        val payNormal = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(color("#6F70F8"), color("#5A5BE6"))
        ).apply {
            cornerRadius = dpf(14f)
            setStroke(dp(1), Color.argb(40, 255, 255, 255))
        }
        val payFocused = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(color("#6F70F8"), color("#5A5BE6"))
        ).apply {
            cornerRadius = dpf(14f)
            setStroke(dp(2), color("#E0F2FE"))
        }
        val payBtn = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            minimumHeight = dp(50)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = rippleBg(payNormal, payFocused, "#40FFFFFF")
            elevation = dpf(8f)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                outlineSpotShadowColor = color("#6366F1")
                outlineAmbientShadowColor = color("#6366F1")
            }
            addView(ImageView(host).apply {
                setImageDrawable(HeartIconDrawable(density))
            }, LinearLayout.LayoutParams(dp(19), dp(19)).apply { marginEnd = dp(9) })
            payLabelTv = text("Continue to UPI", 15f, "#FFFFFF", bold = true)
            addView(payLabelTv)
        }

        fun refreshAmountState() {
            val raw = amountInput.text.toString()
            val amount = DonationManager.amount(raw)
            payBtn.isEnabled = amount != null
            payBtn.alpha = if (amount != null) 1f else 0.45f
            payLabelTv.text = if (amount != null) {
                "Support ₹${amount.stripTrailingZeros().toPlainString()}  ↗"
            } else {
                "Continue to UPI"
            }
            amountInput.error = if (raw.isNotBlank() && amount == null) "Enter a valid positive amount" else null
            chips.forEach { (value, chip) ->
                val selected = amount?.compareTo(value.toBigDecimal()) == 0
                chip.text = if (selected) "✓ ₹$value" else "₹$value"
                chip.setTextColor(color(if (selected) "#C7D2FE" else "#E2E8F0"))
                chip.background = rippleBg(
                    if (selected) pillDrawable("#2A2F63", "#7C7EFF", 11f)
                    else pillDrawable("#161E31", "#2B3754", 11f)
                )
            }
            feedback.text = if (amount == null) {
                "Choose a preset or enter your own amount."
            } else {
                "Confirm the amount and recipient in your UPI app."
            }
        }

        amountInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = refreshAmountState()
            override fun afterTextChanged(s: Editable?) {}
        })
        options.initialAmount?.takeIf { it > 0 }?.let { amountInput.setText(it.toString()) }
        refreshAmountState()

        payBtn.setOnClickListener {
            val amount = DonationManager.amount(amountInput.text.toString())
            if (amount != null) {
                feedback.text = try {
                    DonationManager.launchUpi(host, options, amount)
                } catch (_: IllegalArgumentException) {
                    "Invalid payment details. Please contact the Telegram group."
                }
            }
        }
        supportView.addItem(payBtn, 14)

        val supportActions = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        supportActions.addView(
            subtleButton("Copy UPI ID") {
                feedback.text = if (DonationManager.copyToClipboard(host, "UPI ID", options.upiId)) {
                    "UPI ID copied. Paste it into your payment app."
                } else {
                    "Unable to copy. Use the UPI ID shown above."
                }
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
        )
        supportActions.addView(
            subtleButton("← Community") { showMode(false) },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        supportView.addItem(supportActions, 10)
        supportView.addItem(feedback, 8)

        root.addItem(communityView, 0)
        root.addItem(supportView, 0)

        showMode = { donate ->
            communityView.visibility = if (donate) View.GONE else View.VISIBLE
            supportView.visibility = if (donate) View.VISIBLE else View.GONE
            scroll.post { scroll.smoothScrollTo(0, 0) }
        }
        showMode(startOnSupport)

        // Optional Plugin Settings button when invoked from the settings gear
        if (settings != null) {
            root.addItem(subtleButton("Open Plugin Settings") {
                dialog.dismiss()
                settings()
            }, 14)
        }

        // ── Centered Borderless "Maybe Later" ──
        val maybeLater = text("Maybe Later", 14.5f, "#9AA8C4", bold = true, center = true).apply {
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            minHeight = dp(42)
            background = RippleDrawable(
                ColorStateList.valueOf(color("#26FFFFFF")),
                null,
                GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dpf(10f) }
            )
            setOnClickListener { dialog.dismiss() }
        }
        root.addItem(maybeLater, 10)

        // ── Bottom Divider + Footer ──
        root.addView(View(host).apply {
            setBackgroundColor(color("#222C45"))
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1).coerceAtLeast(1)).apply {
            topMargin = dp(8)
            bottomMargin = dp(10)
        })

        val footer = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(ImageView(host).apply {
                setImageDrawable(LockIconDrawable(density))
            }, LinearLayout.LayoutParams(dp(13), dp(13)).apply { marginEnd = dp(6) })
            addView(text(
                "Community for plugin help, bug reports & discussion.",
                11.8f,
                "#7B8AA8",
                bold = false,
                center = true
            ))
        }
        root.addItem(footer, 0)

        dialog.setCanceledOnTouchOutside(true)
        dialog.setOnShowListener {
            dialog.window?.apply {
                setBackgroundDrawableResource(android.R.color.transparent)
                addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                setDimAmount(0.72f)
                setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
                        WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                )
                val metrics = host.resources.displayMetrics
                val width = minOf((metrics.widthPixels * 0.92f).toInt(), dp(420))
                setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT)
            }
            if (!startOnSupport) telegramBtn.requestFocus() else payBtn.requestFocus()
        }
        return dialog
    }

    /** Colorful gradient ring + crisp Indian Tricolour & 24-spoke Ashoka Chakra emblem. */
    private class DesiRingEmblemDrawable(private val density: Float) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun draw(canvas: Canvas) {
            val b = bounds
            val cx = b.exactCenterX()
            val cy = b.exactCenterY()
            val radius = minOf(b.width(), b.height()) / 2f
            val ringWidth = 4.2f * density
            val ringRadius = radius - ringWidth - 2f * density

            // Subtle outer ambient glow
            paint.style = Paint.Style.FILL
            paint.shader = RadialGradient(
                cx, cy, radius,
                intArrayOf(Color.argb(65, 56, 189, 248), Color.argb(28, 139, 92, 246), Color.TRANSPARENT),
                floatArrayOf(0.55f, 0.82f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, radius, paint)
            paint.shader = null

            // Outer vibrant gradient ring (saffron -> cyan -> purple -> emerald -> saffron)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = ringWidth
            paint.shader = SweepGradient(
                cx, cy,
                intArrayOf(
                    Color.parseColor("#FF9933"),
                    Color.parseColor("#38BDF8"),
                    Color.parseColor("#7C5CFC"),
                    Color.parseColor("#16A34A"),
                    Color.parseColor("#F59E0B"),
                    Color.parseColor("#FF9933")
                ),
                null
            )
            canvas.drawCircle(cx, cy, ringRadius, paint)
            paint.shader = null

            // Dark inset gap
            val innerOuterR = ringRadius - ringWidth / 2f - 2.2f * density
            paint.style = Paint.Style.FILL
            paint.color = Color.parseColor("#0D1322")
            canvas.drawCircle(cx, cy, innerOuterR + 1.8f * density, paint)

            // Crisp white circle rim
            paint.color = Color.WHITE
            canvas.drawCircle(cx, cy, innerOuterR, paint)

            // Clipped Indian Tricolour bands inside the white circle
            val flagR = innerOuterR - 2.6f * density
            val clipPath = Path().apply { addCircle(cx, cy, flagR, Path.Direction.CW) }
            canvas.save()
            canvas.clipPath(clipPath)

            val topY = cy - flagR
            val bandH = (flagR * 2f) / 3f

            paint.style = Paint.Style.FILL
            paint.color = Color.parseColor("#FF9933")
            canvas.drawRect(cx - flagR, topY, cx + flagR, topY + bandH, paint)

            paint.color = Color.WHITE
            canvas.drawRect(cx - flagR, topY + bandH, cx + flagR, topY + bandH * 2f, paint)

            paint.color = Color.parseColor("#138808")
            canvas.drawRect(cx - flagR, topY + bandH * 2f, cx + flagR, cy + flagR, paint)

            // 24-spoke Ashoka Chakra
            val chakraR = bandH * 0.42f
            val navy = Color.parseColor("#1A237E")
            paint.color = navy
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.4f * density
            canvas.drawCircle(cx, cy, chakraR, paint)

            paint.strokeWidth = 0.75f * density
            for (i in 0 until 24) {
                val angle = Math.toRadians(i * 15.0)
                val x2 = cx + (chakraR * cos(angle)).toFloat()
                val y2 = cy + (chakraR * sin(angle)).toFloat()
                canvas.drawLine(cx, cy, x2, y2, paint)
            }
            paint.style = Paint.Style.FILL
            canvas.drawCircle(cx, cy, 1.5f * density, paint)

            canvas.restore()
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    /** Crisp paper-plane Telegram vector icon. */
    private class TelegramIconDrawable(private val density: Float) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }

        override fun draw(canvas: Canvas) {
            val w = bounds.width().toFloat()
            val h = bounds.height().toFloat()
            val ox = bounds.left.toFloat()
            val oy = bounds.top.toFloat()
            val path = Path().apply {
                moveTo(ox + w * 0.94f, oy + h * 0.14f)
                lineTo(ox + w * 0.06f, oy + h * 0.48f)
                lineTo(ox + w * 0.36f, oy + h * 0.59f)
                lineTo(ox + w * 0.78f, oy + h * 0.30f)
                lineTo(ox + w * 0.46f, oy + h * 0.65f)
                lineTo(ox + w * 0.74f, oy + h * 0.86f)
                close()
            }
            canvas.drawPath(path, paint)
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    /** Crisp white heart icon for the Support CTA button. */
    private class HeartIconDrawable(private val density: Float) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }

        override fun draw(canvas: Canvas) {
            val w = bounds.width().toFloat()
            val h = bounds.height().toFloat()
            val ox = bounds.left.toFloat()
            val oy = bounds.top.toFloat()
            val p = Path().apply {
                moveTo(ox + w * 0.50f, oy + h * 0.86f)
                cubicTo(ox + w * 0.14f, oy + h * 0.62f, ox + w * 0.04f, oy + h * 0.36f, ox + w * 0.24f, oy + h * 0.20f)
                cubicTo(ox + w * 0.36f, oy + h * 0.10f, ox + w * 0.47f, oy + h * 0.18f, ox + w * 0.50f, oy + h * 0.28f)
                cubicTo(ox + w * 0.53f, oy + h * 0.18f, ox + w * 0.64f, oy + h * 0.10f, ox + w * 0.76f, oy + h * 0.20f)
                cubicTo(ox + w * 0.96f, oy + h * 0.36f, ox + w * 0.86f, oy + h * 0.62f, ox + w * 0.50f, oy + h * 0.86f)
                close()
            }
            canvas.drawPath(p, paint)
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    /** Minimal circular repo badge mark for the top-left header pill. */
    private class RepoMarkDrawable(private val density: Float) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun draw(canvas: Canvas) {
            val b = bounds
            val cx = b.exactCenterX()
            val cy = b.exactCenterY()
            val r = minOf(b.width(), b.height()) / 2f
            paint.style = Paint.Style.FILL
            paint.color = Color.parseColor("#CBD5E1")
            canvas.drawCircle(cx, cy, r * 0.92f, paint)

            // Play triangle cutout in dark navy
            paint.color = Color.parseColor("#1E2640")
            val p = Path().apply {
                moveTo(cx - r * 0.26f, cy - r * 0.40f)
                lineTo(cx + r * 0.44f, cy)
                lineTo(cx - r * 0.26f, cy + r * 0.40f)
                close()
            }
            canvas.drawPath(p, paint)
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    /** Minimal outline lock icon for the bottom footer caption. */
    private class LockIconDrawable(private val density: Float) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#7B8AA8")
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        override fun draw(canvas: Canvas) {
            val w = bounds.width().toFloat()
            val h = bounds.height().toFloat()
            val ox = bounds.left.toFloat()
            val oy = bounds.top.toFloat()
            paint.strokeWidth = (1.25f * density).coerceAtLeast(1.5f)
            val body = RectF(ox + w * 0.16f, oy + h * 0.46f, ox + w * 0.84f, oy + h * 0.92f)
            canvas.drawRoundRect(body, 2f * density, 2f * density, paint)
            val shackle = RectF(ox + w * 0.28f, oy + h * 0.12f, ox + w * 0.72f, oy + h * 0.56f)
            canvas.drawArc(shackle, 180f, 180f, false, paint)
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
