package com.hungrysturdy.support

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.annotation.SuppressLint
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
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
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

/** Native, resource-free advanced aurora-glass dialog for HungrySturdy plugins (phone & TV). */
object DonationDialogFragment {

    @SuppressLint("ClickableViewAccessibility")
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

        fun pillDrawable(
            fill: String = "#1B233B",
            border: String = "#314166",
            radiusDp: Float = 12f,
            strokeDp: Float = 1f
        ): GradientDrawable = GradientDrawable().apply {
            setColor(color(fill))
            cornerRadius = dpf(radiusDp)
            setStroke(dpf(strokeDp).toInt().coerceAtLeast(1), color(border))
        }

        fun glassCard(
            topHex: String = "#1A233A",
            bottomHex: String = "#131A2C",
            borderHex: String = "#2E3D60",
            radiusDp: Float = 14f
        ): GradientDrawable = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(color(topHex), color(bottomHex))
        ).apply {
            cornerRadius = dpf(radiusDp)
            setStroke(dp(1).coerceAtLeast(1), color(borderHex))
        }

        fun circleDrawable(fill: String = "#1B233B", border: String = "#334368"): GradientDrawable =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color(fill))
                setStroke(dp(1).coerceAtLeast(1), color(border))
            }

        fun rippleBg(
            normal: Drawable,
            focused: Drawable = pillDrawable("#253659", "#7DD3FC", 14f, 1.5f),
            rippleHex: String = "#3BFFFFFF"
        ): Drawable {
            val states = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), focused)
                addState(intArrayOf(), normal)
            }
            return RippleDrawable(ColorStateList.valueOf(color(rippleHex)), states, null)
        }

        fun attachSpringPress(view: View) {
            view.setOnTouchListener { v, ev ->
                when (ev.action) {
                    MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(80).start()
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                        v.animate().scaleX(1f).scaleY(1f).setDuration(130).start()
                }
                false
            }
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
            setLineSpacing(dpf(3.2f), 1f)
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
                cornerRadius = dpf(15f)
                setStroke(dp(1), Color.argb(56, 255, 255, 255))
            }
            val focused = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(color(startHex), color(endHex))
            ).apply {
                cornerRadius = dpf(15f)
                setStroke(dp(2), color("#E0F2FE"))
            }
            return LinearLayout(host).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                minimumHeight = dp(52)
                setPadding(dp(16), dp(12), dp(16), dp(12))
                background = rippleBg(normal, focused, "#44FFFFFF")
                elevation = dpf(9f)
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
                attachSpringPress(this)
                setOnClickListener { onClick() }
            }
        }

        fun subtleButton(labelText: String, onClick: () -> Unit): TextView =
            text(labelText, 13.2f, "#DCE4F2", bold = true, center = true).apply {
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                minHeight = dp(44)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                background = rippleBg(
                    glassCard("#1A233A", "#131A2D", "#2F3E61", 13f),
                    glassCard("#243354", "#1B2844", "#7DD3FC", 13f)
                )
                attachSpringPress(this)
                setOnClickListener { onClick() }
            }

        val root = column().apply {
            setPadding(dp(18), dp(16), dp(18), dp(14))
            background = AuroraCardDrawable(density)
            clipToOutline = true
        }

        val scroll = ScrollView(host).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = false
            addView(root)
        }
        val dialog = AlertDialog.Builder(host).setView(scroll).create()

        // ── Top Header Bar: [HungrySturdy · Plugin]  [Month Year]  [✕] ──
        val monthYear = SimpleDateFormat("MMM yyyy", Locale.US).format(Date())
        val topBar = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val brandPill = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pillDrawable("#1D2642", "#3A4B73", 12f)
            setPadding(dp(10), dp(6), dp(12), dp(6))
            minimumHeight = dp(34)
            addView(ImageView(host).apply {
                setImageDrawable(HungrySturdyBoltDrawable(density))
            }, LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(7) })
            addView(text("HungrySturdy", 12.8f, "#F8FAFC", bold = true).apply {
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            })
            if (pluginName.isNotBlank() && !pluginName.equals("HungrySturdy", true)) {
                addView(text(" · $pluginName", 11.8f, "#7DD3FC", bold = true).apply {
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                })
            }
        }
        topBar.addView(brandPill, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(8)
        })

        val dateBadge = text(monthYear, 11.8f, "#9FB0CE", bold = true, center = true).apply {
            gravity = Gravity.CENTER
            isSingleLine = true
            background = pillDrawable("#1B233D", "#324166", 12f)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            minHeight = dp(34)
        }
        topBar.addView(dateBadge, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(8)
        })

        val closeBtn = TextView(host).apply {
            text = "✕"
            textSize = 13.5f
            setTextColor(color("#9FB0CE"))
            gravity = Gravity.CENTER
            contentDescription = "Close dialog"
            isClickable = true
            isFocusable = true
            background = rippleBg(
                circleDrawable("#1B233D", "#334368"),
                circleDrawable("#2C3D63", "#7DD3FC")
            )
            attachSpringPress(this)
            setOnClickListener { dialog.dismiss() }
        }
        topBar.addView(closeBtn, LinearLayout.LayoutParams(dp(34), dp(34)))
        root.addItem(topBar, 0)

        // ── Center Luminous 3D-Glass Emblem with Subtle Breathing Pulse ──
        val emblem = ImageView(host).apply {
            setImageDrawable(HungrySturdyEmblemDrawable(density))
            contentDescription = "HungrySturdy emblem"
        }
        val emblemWrap = LinearLayout(host).apply {
            gravity = Gravity.CENTER
            addView(emblem, LinearLayout.LayoutParams(dp(100), dp(100)))
        }
        root.addItem(emblemWrap, 16)

        val pulseAnim = ObjectAnimator.ofPropertyValuesHolder(
            emblem,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.045f, 1f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.045f, 1f)
        ).apply {
            duration = 2800L
            repeatCount = ValueAnimator.INFINITE
            interpolator = DecelerateInterpolator()
        }

        // ── Community View (Unique HungrySturdy Copy + Advanced Bento Cards) ──
        val communityView = column().apply { gravity = Gravity.CENTER_HORIZONTAL }

        communityView.addItem(
            text("Welcome to HungrySturdy.", 21.5f, "#FFFFFF", bold = true, center = true),
            12
        )
        communityView.addItem(
            text("Stream smoother, together.", 20.5f, "#38BDF8", bold = true, center = true),
            1
        )
        communityView.addItem(
            text(
                "Spot a dead link, want a fresh source, or need a quick patch? Hop into the HungrySturdy hub for live updates, bug fixes & new drops.",
                13.2f,
                "#A5B5D0",
                bold = false,
                center = true
            ).apply { setPadding(dp(4), 0, dp(4), 0) },
            10
        )

        val bentoRow = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        fun bentoTile(emoji: String, title: String, sub: String, accentHex: String): LinearLayout =
            LinearLayout(host).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = glassCard("#182138", "#12192A", accentHex, 14f)
                setPadding(dp(10), dp(10), dp(10), dp(10))
                addView(text(emoji, 15f, "#FFFFFF", center = true).apply {
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.argb(40, Color.red(color(accentHex)), Color.green(color(accentHex)), Color.blue(color(accentHex))))
                    }
                }, LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(9) })
                addView(column().apply {
                    addView(text(title, 12.4f, "#F1F5F9", bold = true).apply {
                        isSingleLine = true
                        ellipsize = TextUtils.TruncateAt.END
                    })
                    addView(text(sub, 10.5f, "#8EA0BE").apply {
                        isSingleLine = true
                        ellipsize = TextUtils.TruncateAt.END
                    })
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }

        bentoRow.addView(
            bentoTile("⚡", "Quick Fixes", "Dead link reports", "#3B4F78"),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
        )
        bentoRow.addView(
            bentoTile("🧩", "New Drops", "Plugin requests", "#463F7A"),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        communityView.addItem(bentoRow, 16)

        val communityStatus = text("", 12f, "#7DD3FC", center = true).apply {
            visibility = View.GONE
        }

        val telegramBtn = ctaButton(
            labelText = "Join Telegram Group",
            startHex = "#2EB2EB",
            endHex = "#1E88C7",
            glowHex = "#29A9E5",
            icon = TelegramIconDrawable(density)
        ) {
            communityStatus.text = DonationManager.openTelegram(host)
            communityStatus.visibility = View.VISIBLE
        }
        communityView.addItem(telegramBtn, 16)

        lateinit var showMode: (Boolean, Boolean) -> Unit

        val supportCtaBtn = ctaButton(
            labelText = "Support HungrySturdy",
            startHex = "#7A6CF8",
            endHex = "#5B5CE6",
            glowHex = "#6C63FF",
            icon = HeartIconDrawable(density)
        ) {
            showMode(true, true)
        }
        communityView.addItem(supportCtaBtn, 10)
        communityView.addItem(communityStatus, 6)

        // ── Support HungrySturdy View (Direct HungrySturdy Creator Support) ──
        val supportView = column().apply { gravity = Gravity.CENTER_HORIZONTAL }

        supportView.addItem(
            text("Fuel HungrySturdy.", 21.5f, "#FFFFFF", bold = true, center = true),
            12
        )
        supportView.addItem(
            text("Power the next release.", 20f, "#8E8BFF", bold = true, center = true),
            1
        )
        supportView.addItem(
            text(
                "Your support keeps sources fast, fresh & ad-free through late-night builds. Always 100% optional.",
                13f,
                "#A5B5D0",
                bold = false,
                center = true
            ).apply { setPadding(dp(4), 0, dp(4), 0) },
            10
        )

        val feedback = text("Pick a preset or enter any amount you like.", 11.6f, "#93A4C2", center = true).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }

        val creatorCard = column().apply {
            background = rippleBg(
                glassCard("#1B243E", "#131A2D", "#3B4A75", 16f),
                glassCard("#243154", "#19223B", "#818CF8", 16f)
            )
            setPadding(dp(14), dp(12), dp(14), dp(12))
            gravity = Gravity.CENTER_HORIZONTAL
            isClickable = true
            isFocusable = true
            attachSpringPress(this)

            val badgeRow = LinearLayout(host).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                addView(text("HUNGRYSTURDY  ·  DIRECT", 10f, "#A5B4FC", bold = true).apply {
                    letterSpacing = 0.08f
                })
                addView(text("✓ Verified", 9.5f, "#34D399", bold = true).apply {
                    background = pillDrawable("#122B29", "#1E564C", 8f)
                    setPadding(dp(7), dp(2), dp(7), dp(2))
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(8)
                })
            }
            addItem(badgeRow, 0, LinearLayout.LayoutParams.WRAP_CONTENT)
            addItem(text(options.upiId, 18.5f, "#FFFFFF", bold = true, center = true).apply {
                setTextIsSelectable(true)
            }, 6)
            addItem(text("${options.payeeName}  ·  Tap card to copy ID", 11.2f, "#93A4C2", center = true), 2)

            setOnClickListener {
                feedback.text = if (DonationManager.copyToClipboard(host, "HungrySturdy ID", options.upiId)) {
                    "HungrySturdy ID copied! Paste it in your payment app."
                } else {
                    "Unable to copy. Use ${options.upiId} manually."
                }
            }
        }
        supportView.addItem(creatorCard, 14)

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
            background = pillDrawable("#101728", "#324366", 13f)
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
                    minHeight = dp(43)
                    contentDescription = "Select $value rupees"
                    background = rippleBg(glassCard("#192238", "#131A2C", "#2E3D60", 12f))
                    attachSpringPress(this)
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

        lateinit var payLabelTv: TextView
        val payNormal = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(color("#7A6CF8"), color("#5B5CE6"))
        ).apply {
            cornerRadius = dpf(15f)
            setStroke(dp(1), Color.argb(56, 255, 255, 255))
        }
        val payFocused = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(color("#7A6CF8"), color("#5B5CE6"))
        ).apply {
            cornerRadius = dpf(15f)
            setStroke(dp(2), color("#E0F2FE"))
        }
        val payBtn = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            minimumHeight = dp(52)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = rippleBg(payNormal, payFocused, "#44FFFFFF")
            elevation = dpf(9f)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                outlineSpotShadowColor = color("#6C63FF")
                outlineAmbientShadowColor = color("#6C63FF")
            }
            addView(ImageView(host).apply {
                setImageDrawable(HeartIconDrawable(density))
            }, LinearLayout.LayoutParams(dp(19), dp(19)).apply { marginEnd = dp(9) })
            payLabelTv = text("Support HungrySturdy", 15f, "#FFFFFF", bold = true)
            addView(payLabelTv)
            attachSpringPress(this)
        }

        fun refreshAmountState() {
            val raw = amountInput.text.toString()
            val amount = DonationManager.amount(raw)
            payBtn.isEnabled = amount != null
            payBtn.alpha = if (amount != null) 1f else 0.48f
            payLabelTv.text = if (amount != null) {
                "Support HungrySturdy · ₹${amount.stripTrailingZeros().toPlainString()}  ↗"
            } else {
                "Support HungrySturdy"
            }
            amountInput.error = if (raw.isNotBlank() && amount == null) "Enter a valid positive amount" else null
            chips.forEach { (value, chip) ->
                val selected = amount?.compareTo(value.toBigDecimal()) == 0
                chip.text = if (selected) "✓ ₹$value" else "₹$value"
                chip.setTextColor(color(if (selected) "#DDD6FE" else "#E2E8F0"))
                chip.background = rippleBg(
                    if (selected) glassCard("#323476", "#232559", "#8B84FF", 12f)
                    else glassCard("#192238", "#131A2C", "#2E3D60", 12f)
                )
            }
            feedback.text = if (amount == null) {
                "Pick a preset or enter any amount you like."
            } else {
                "Confirm amount & HungrySturdy in your payment app."
            }
        }

        amountInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = refreshAmountState()
            override fun afterTextChanged(s: Editable?) {}
        })
        val defaultAmt = options.initialAmount?.takeIf { it > 0 } ?: 51
        amountInput.setText(defaultAmt.toString())
        refreshAmountState()

        payBtn.setOnClickListener {
            val amount = DonationManager.amount(amountInput.text.toString())
            if (amount != null) {
                feedback.text = try {
                    DonationManager.launchUpi(host, options, amount)
                } catch (_: IllegalArgumentException) {
                    "Unable to start payment. Please reach out on Telegram."
                }
            }
        }
        supportView.addItem(payBtn, 14)

        val supportActions = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        supportActions.addView(
            subtleButton("Copy ID") {
                feedback.text = if (DonationManager.copyToClipboard(host, "HungrySturdy ID", options.upiId)) {
                    "HungrySturdy ID copied! Paste it in your payment app."
                } else {
                    "Unable to copy. Use ${options.upiId} manually."
                }
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
        )
        supportActions.addView(
            subtleButton("← Community") { showMode(false, true) },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        supportView.addItem(supportActions, 10)
        supportView.addItem(feedback, 8)

        root.addItem(communityView, 0)
        root.addItem(supportView, 0)

        showMode = { donate, animate ->
            val target = if (donate) supportView else communityView
            val other = if (donate) communityView else supportView
            other.visibility = View.GONE
            target.visibility = View.VISIBLE
            if (animate) {
                target.alpha = 0f
                target.translationY = dpf(10f)
                target.animate().alpha(1f).translationY(0f).setDuration(190L).start()
            } else {
                target.alpha = 1f
                target.translationY = 0f
            }
            scroll.post { scroll.smoothScrollTo(0, 0) }
        }
        showMode(startOnSupport, false)

        if (settings != null) {
            root.addItem(subtleButton("⚙  Open Plugin Settings") {
                dialog.dismiss()
                settings()
            }, 12)
        }

        // ── Centered Borderless "Maybe Later" ──
        val maybeLater = text("Maybe Later", 14.2f, "#9AA8C4", bold = true, center = true).apply {
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            minHeight = dp(40)
            background = RippleDrawable(
                ColorStateList.valueOf(color("#26FFFFFF")),
                null,
                GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dpf(10f) }
            )
            attachSpringPress(this)
            setOnClickListener { dialog.dismiss() }
        }
        root.addItem(maybeLater, 8)

        // ── Sleek Luminous Divider + Single-Line Footer ──
        root.addView(View(host).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.TRANSPARENT, color("#2D3B5E"), Color.TRANSPARENT)
            )
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1).coerceAtLeast(1)).apply {
            topMargin = dp(6)
            bottomMargin = dp(9)
        })

        val footer = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(ImageView(host).apply {
                setImageDrawable(LockIconDrawable(density))
            }, LinearLayout.LayoutParams(dp(12), dp(12)).apply { marginEnd = dp(6) })
            addView(text(
                "HungrySturdy Hub · Updates, fixes & community chat",
                11.2f,
                "#7D8DAC",
                bold = false,
                center = true
            ).apply {
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            })
        }
        root.addItem(footer, 0)

        dialog.setCanceledOnTouchOutside(true)
        dialog.setOnDismissListener {
            pulseAnim.cancel()
        }
        dialog.setOnShowListener {
            dialog.window?.apply {
                setBackgroundDrawableResource(android.R.color.transparent)
                addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                setDimAmount(0.74f)
                setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
                        WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                )
                val metrics = host.resources.displayMetrics
                val width = minOf((metrics.widthPixels * 0.92f).toInt(), dp(424))
                setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT)
            }
            root.alpha = 0f
            root.scaleX = 0.94f
            root.scaleY = 0.94f
            root.translationY = dpf(18f)
            root.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(250L)
                .setInterpolator(DecelerateInterpolator())
                .start()
            pulseAnim.start()
            if (!startOnSupport) telegramBtn.requestFocus() else payBtn.requestFocus()
        }
        return dialog
    }

    /** Layered dark glass card with top atmospheric aurora bloom and specular edge highlight. */
    private class AuroraCardDrawable(private val density: Float) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()
        private val clipPath = Path()

        override fun draw(canvas: Canvas) {
            val b = bounds
            if (b.isEmpty) return
            rect.set(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
            val radius = 26f * density
            clipPath.reset()
            clipPath.addRoundRect(rect, radius, radius, Path.Direction.CW)

            canvas.save()
            canvas.clipPath(clipPath)

            paint.style = Paint.Style.FILL
            paint.shader = LinearGradient(
                0f, rect.top, 0f, rect.bottom,
                intArrayOf(
                    Color.parseColor("#1C2540"),
                    Color.parseColor("#131A2D"),
                    Color.parseColor("#0C111E")
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(rect, paint)

            paint.shader = RadialGradient(
                rect.centerX(), rect.top + rect.height() * 0.19f, rect.width() * 0.58f,
                intArrayOf(Color.argb(56, 56, 189, 248), Color.argb(18, 124, 92, 252), Color.TRANSPARENT),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(rect, paint)

            paint.shader = RadialGradient(
                rect.right * 0.85f, rect.bottom * 0.78f, rect.width() * 0.55f,
                intArrayOf(Color.argb(34, 108, 99, 255), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(rect, paint)

            paint.shader = LinearGradient(
                rect.left, rect.top, rect.right, rect.top,
                intArrayOf(Color.TRANSPARENT, Color.argb(72, 224, 242, 254), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(rect.left, rect.top, rect.right, rect.top + 1.4f * density, paint)

            canvas.restore()

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = (1.15f * density).coerceAtLeast(1.5f)
            val inset = paint.strokeWidth / 2f
            val borderRect = RectF(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
            paint.shader = LinearGradient(
                borderRect.left, borderRect.top, borderRect.right, borderRect.bottom,
                intArrayOf(
                    Color.parseColor("#475E8F"),
                    Color.parseColor("#2B3858"),
                    Color.parseColor("#3B3B73")
                ),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawRoundRect(borderRect, radius, radius, paint)
            paint.shader = null
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    /** Vibrant neon ring + 3D glassy Indian Tricolour & 24-spoke Ashoka Chakra emblem. */
    private class HungrySturdyEmblemDrawable(private val density: Float) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun draw(canvas: Canvas) {
            val b = bounds
            val cx = b.exactCenterX()
            val cy = b.exactCenterY()
            val radius = minOf(b.width(), b.height()) / 2f
            val ringWidth = 4.2f * density
            val ringRadius = radius - ringWidth - 3f * density

            paint.style = Paint.Style.FILL
            paint.shader = RadialGradient(
                cx, cy, radius,
                intArrayOf(
                    Color.argb(88, 56, 189, 248),
                    Color.argb(44, 124, 92, 252),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0.52f, 0.78f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, radius, paint)
            paint.shader = null

            paint.style = Paint.Style.STROKE
            paint.strokeWidth = ringWidth
            paint.shader = SweepGradient(
                cx, cy,
                intArrayOf(
                    Color.parseColor("#FF9933"),
                    Color.parseColor("#38BDF8"),
                    Color.parseColor("#8B5CF6"),
                    Color.parseColor("#10B981"),
                    Color.parseColor("#F59E0B"),
                    Color.parseColor("#FF9933")
                ),
                null
            )
            canvas.drawCircle(cx, cy, ringRadius, paint)
            paint.shader = null

            val innerOuterR = ringRadius - ringWidth / 2f - 2.3f * density
            paint.style = Paint.Style.FILL
            paint.color = Color.parseColor("#0D1322")
            canvas.drawCircle(cx, cy, innerOuterR + 1.9f * density, paint)

            paint.color = Color.WHITE
            canvas.drawCircle(cx, cy, innerOuterR, paint)

            val flagR = innerOuterR - 2.5f * density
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

            paint.shader = LinearGradient(
                cx, topY, cx, cy,
                intArrayOf(Color.argb(68, 255, 255, 255), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawOval(RectF(cx - flagR * 0.9f, topY - flagR * 0.1f, cx + flagR * 0.9f, cy + flagR * 0.08f), paint)
            paint.shader = null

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

    /** Crisp white heart icon for the Support HungrySturdy CTA button. */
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

    /** Glowing lightning-circle badge mark for HungrySturdy header pill. */
    private class HungrySturdyBoltDrawable(private val density: Float) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun draw(canvas: Canvas) {
            val b = bounds
            val cx = b.exactCenterX()
            val cy = b.exactCenterY()
            val r = minOf(b.width(), b.height()) / 2f
            paint.style = Paint.Style.FILL
            paint.shader = LinearGradient(
                cx - r, cy - r, cx + r, cy + r,
                intArrayOf(Color.parseColor("#38BDF8"), Color.parseColor("#8B5CF6")),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, r * 0.95f, paint)
            paint.shader = null

            paint.color = Color.WHITE
            val w = b.width().toFloat()
            val h = b.height().toFloat()
            val ox = b.left.toFloat()
            val oy = b.top.toFloat()
            val bolt = Path().apply {
                moveTo(ox + w * 0.56f, oy + h * 0.16f)
                lineTo(ox + w * 0.27f, oy + h * 0.54f)
                lineTo(ox + w * 0.49f, oy + h * 0.54f)
                lineTo(ox + w * 0.43f, oy + h * 0.84f)
                lineTo(ox + w * 0.73f, oy + h * 0.46f)
                lineTo(ox + w * 0.51f, oy + h * 0.46f)
                close()
            }
            canvas.drawPath(bolt, paint)
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    /** Minimal outline lock icon for the bottom footer caption. */
    private class LockIconDrawable(private val density: Float) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#7D8DAC")
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        override fun draw(canvas: Canvas) {
            val w = bounds.width().toFloat()
            val h = bounds.height().toFloat()
            val ox = bounds.left.toFloat()
            val oy = bounds.top.toFloat()
            paint.strokeWidth = (1.2f * density).coerceAtLeast(1.4f)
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
