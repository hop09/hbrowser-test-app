package com.hstech.hsbrowser

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView

/**
 * Architectural Obsidian & Signal-Emerald authentication screen for HS Browser.
 * Replaces generic pastel cards with a precision drafting-grid canvas, bundled
 * Space Grotesk / Plus Jakarta Sans / JetBrains Mono typography, and an animated
 * underline tab rail.
 */
object AuthScreen {

    fun build(
        context: Context,
        initialRegister: Boolean,
        onSubmit: (
            registerMode: Boolean,
            username: String,
            email: String,
            password: String,
            onError: (String) -> Unit,
            onReset: () -> Unit,
        ) -> Unit,
    ): Pair<View, Pair<View, View>> {
        var registerMode = initialRegister
        var passwordVisible = false

        val root = FrameLayout(context).apply {
            setBackgroundColor(UiKit.obsidian)
        }
        val backdrop = AuthGridBackdropView(context)
        root.addView(
            backdrop,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )

        val scroll = ScrollView(context).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
        }

        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 24), dp(context, 24), dp(context, 24), dp(context, 28))
        }

        // 1. Minimal Editorial Masthead
        val masthead = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val brandLockup = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        brandLockup.addView(
            View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(UiKit.signalEmerald)
                }
                layoutParams = LinearLayout.LayoutParams(dp(context, 8), dp(context, 8)).apply {
                    rightMargin = dp(context, 10)
                }
            },
        )
        brandLockup.addView(
            TextView(context).apply {
                text = "HS"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                setTextColor(UiKit.obsidianText)
                typeface = UiKit.displayFont(context, bold = true)
                letterSpacing = 0.08f
                includeFontPadding = false
            },
        )
        brandLockup.addView(
            TextView(context).apply {
                text = " // VAULT"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(UiKit.obsidianMuted)
                typeface = UiKit.monoFont(context, bold = false)
                letterSpacing = 0.12f
                includeFontPadding = false
            },
        )
        masthead.addView(brandLockup)
        masthead.addView(
            TextView(context).apply {
                text = "V1.0.8"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                setTextColor(UiKit.signalEmerald)
                typeface = UiKit.monoFont(context, bold = true)
                letterSpacing = 0.1f
                includeFontPadding = false
                background = UiKit.rounded(context, Color.argb(26, 16, 185, 129), Color.argb(90, 16, 185, 129), 4, 1)
                setPadding(dp(context, 8), dp(context, 5), dp(context, 8), dp(context, 5))
            },
        )
        column.addView(masthead)

        // Subtle spacer pushed proportionally so composition breathes
        column.addView(UiKit.spacer(context, 38))

        // 2. Oversized Editorial Headline
        val eyebrow = TextView(context).apply {
            text = if (registerMode) "NEW WORKSPACE IDENTITY" else "HBROWSER.APP COMPANION"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            setTextColor(UiKit.signalEmerald)
            typeface = UiKit.monoFont(context, bold = true)
            letterSpacing = 0.16f
            includeFontPadding = false
        }
        val headline = TextView(context).apply {
            text = if (registerMode) "Create\nyour vault." else "Isolated\nbrowsing."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 42f)
            setTextColor(UiKit.obsidianText)
            typeface = UiKit.displayFont(context, bold = true)
            letterSpacing = -0.035f
            setLineSpacing(0f, 0.94f)
            includeFontPadding = false
            setPadding(0, dp(context, 12), 0, 0)
        }
        val accentRule = View(context).apply {
            setBackgroundColor(UiKit.signalEmerald)
            layoutParams = LinearLayout.LayoutParams(dp(context, 42), dp(context, 3)).apply {
                topMargin = dp(context, 16)
            }
        }
        val subtitle = TextView(context).apply {
            text = if (registerMode) {
                "Register an account synced across desktop and mobile sessions."
            } else {
                "Launch synced cloud profiles with isolated cookies and mobile fingerprint controls."
            }
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTextColor(UiKit.obsidianMuted)
            typeface = UiKit.bodyFont(context, bold = false)
            setLineSpacing(dp(context, 4).toFloat(), 1f)
            setPadding(0, dp(context, 14), dp(context, 12), 0)
        }
        column.addView(eyebrow)
        column.addView(headline)
        column.addView(accentRule)
        column.addView(subtitle)

        column.addView(UiKit.spacer(context, 30))

        // 3. Sharp Architectural Form Container (hairline rule, zero bubbly shadow)
        val formPanel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.rounded(context, Color.argb(215, 13, 18, 16), UiKit.obsidianBorder, 10, 1)
            setPadding(dp(context, 20), dp(context, 18), dp(context, 20), dp(context, 22))
        }

        val emailFieldBlock = buildDarkField(
            context = context,
            indexLabel = "02",
            label = "EMAIL ADDRESS",
            hint = "you@domain.com",
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            passwordToggle = false,
        )
        val userFieldBlock = buildDarkField(
            context = context,
            indexLabel = "01",
            label = "USERNAME",
            hint = "Enter workspace handle",
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            passwordToggle = false,
        )
        val passFieldBlock = buildDarkField(
            context = context,
            indexLabel = if (registerMode) "03" else "02",
            label = "PASSWORD",
            hint = "Enter passphrase",
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            passwordToggle = true,
        )

        emailFieldBlock.container.visibility = if (registerMode) View.VISIBLE else View.GONE

        val errorBanner = TextView(context).apply {
            visibility = View.GONE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(Color.rgb(253, 164, 175))
            typeface = UiKit.monoFont(context, bold = false)
            background = UiKit.rounded(context, Color.argb(40, 225, 29, 72), Color.argb(120, 225, 29, 72), 6, 1)
            setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(context, 14)
            }
        }

        val actionBtn = Button(context).apply {
            text = if (registerMode) "CREATE ACCOUNT  \u2192" else "SIGN IN  \u2192"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTextColor(UiKit.signalInk)
            typeface = UiKit.displayFont(context, bold = true)
            letterSpacing = 0.08f
            isAllCaps = false
            stateListAnimator = null
            background = RippleDrawable(
                ColorStateList.valueOf(Color.argb(60, 4, 28, 19)),
                UiKit.rounded(context, UiKit.signalEmerald, Color.TRANSPARENT, 6, 0),
                null,
            )
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 52)).apply {
                topMargin = dp(context, 18)
            }
            UiKit.attachPressScale(this)
        }

        val spinner = ProgressBar(context).apply {
            visibility = View.GONE
            indeterminateTintList = ColorStateList.valueOf(UiKit.signalEmerald)
            layoutParams = LinearLayout.LayoutParams(dp(context, 24), dp(context, 24)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(context, 14)
            }
        }

        // Animated Underline Tab Rail (Sign In | Register)
        val tabRail = UnderlineTabSwitch(
            context = context,
            labels = listOf("SIGN IN", "REGISTER"),
            initialIndex = if (registerMode) 1 else 0,
        ) { idx ->
            registerMode = idx == 1
            errorBanner.visibility = View.GONE
            eyebrow.text = if (registerMode) "NEW WORKSPACE IDENTITY" else "HBROWSER.APP COMPANION"
            headline.text = if (registerMode) "Create\nyour vault." else "Isolated\nbrowsing."
            subtitle.text = if (registerMode) {
                "Register an account synced across desktop and mobile sessions."
            } else {
                "Launch synced cloud profiles with isolated cookies and mobile fingerprint controls."
            }
            passFieldBlock.indexView.text = if (registerMode) "03" else "02"
            emailFieldBlock.container.visibility = if (registerMode) View.VISIBLE else View.GONE
            if (registerMode) UiKit.animateIn(emailFieldBlock.container, 0, 10)
            actionBtn.text = if (registerMode) "CREATE ACCOUNT  \u2192" else "SIGN IN  \u2192"
            UiKit.animateIn(headline, 0, 8)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 42)).apply {
                bottomMargin = dp(context, 18)
            }
        }

        // Password eye toggle
        passFieldBlock.eyeBtn?.setOnClickListener {
            passwordVisible = !passwordVisible
            val sel = passFieldBlock.input.selectionEnd
            passFieldBlock.input.inputType = if (passwordVisible) {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            } else {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            passFieldBlock.input.typeface = UiKit.bodyFont(context, bold = false)
            if (sel >= 0) passFieldBlock.input.setSelection(sel.coerceAtMost(passFieldBlock.input.text.length))
            passFieldBlock.eyeIcon?.setImageDrawable(
                UiKit.vectorIcon(
                    context,
                    UiKit.IconKind.EYE,
                    if (passwordVisible) UiKit.signalEmerald else UiKit.obsidianMuted,
                    18,
                ),
            )
        }

        passFieldBlock.input.imeOptions = EditorInfo.IME_ACTION_DONE
        passFieldBlock.input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                actionBtn.performClick()
                true
            } else false
        }

        formPanel.addView(tabRail)
        formPanel.addView(userFieldBlock.container)
        formPanel.addView(emailFieldBlock.container)
        formPanel.addView(passFieldBlock.container)
        formPanel.addView(errorBanner)
        formPanel.addView(spinner)
        formPanel.addView(actionBtn)

        actionBtn.setOnClickListener {
            val u = userFieldBlock.input.text.toString().trim()
            val e = emailFieldBlock.input.text.toString().trim()
            val p = passFieldBlock.input.text.toString()
            if (u.isBlank() || p.isBlank() || (registerMode && e.isBlank())) {
                errorBanner.text = "ERR // Fill all required fields."
                errorBanner.visibility = View.VISIBLE
                return@setOnClickListener
            }
            errorBanner.visibility = View.GONE
            actionBtn.isEnabled = false
            actionBtn.alpha = 0.72f
            actionBtn.text = "AUTHENTICATING..."
            spinner.visibility = View.VISIBLE
            onSubmit(
                registerMode,
                u,
                e,
                p,
                { msg ->
                    errorBanner.text = "ERR // $msg"
                    errorBanner.visibility = View.VISIBLE
                },
                {
                    actionBtn.isEnabled = true
                    actionBtn.alpha = 1f
                    actionBtn.text = if (registerMode) "CREATE ACCOUNT  \u2192" else "SIGN IN  \u2192"
                    spinner.visibility = View.GONE
                },
            )
        }

        column.addView(formPanel)

        // Push footer specs cleanly toward the bottom on tall screens
        column.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(1, 0, 1f).apply {
                topMargin = dp(context, 24)
            }
        })

        // 4. Bottom Hardware Spec Strip
        column.addView(View(context).apply {
            setBackgroundColor(UiKit.obsidianBorder)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 1).coerceAtLeast(1)).apply {
                bottomMargin = dp(context, 14)
            }
        })
        val specRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun addSpec(top: String, bottom: String, align: Int) {
            specRow.addView(
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    gravity = align
                    addView(
                        TextView(context).apply {
                            text = top
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                            setTextColor(UiKit.obsidianText)
                            typeface = UiKit.monoFont(context, bold = true)
                            letterSpacing = 0.08f
                            includeFontPadding = false
                        },
                    )
                    addView(
                        TextView(context).apply {
                            text = bottom
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
                            setTextColor(UiKit.obsidianMuted)
                            typeface = UiKit.monoFont(context, bold = false)
                            letterSpacing = 0.06f
                            includeFontPadding = false
                            setPadding(0, dp(context, 3), 0, 0)
                        },
                    )
                },
            )
        }
        addSpec("AES-GCM", "KEYSTORE", Gravity.START)
        addSpec("GECKOVIEW", "ENGINE", Gravity.CENTER_HORIZONTAL)
        addSpec("READ-ONLY", "CLOUD SYNC", Gravity.END)
        column.addView(specRow)

        scroll.addView(column)
        root.addView(scroll)

        UiKit.animateIn(masthead, 0, 10)
        UiKit.animateIn(eyebrow, 40, 10)
        UiKit.animateIn(headline, 80, 18)
        UiKit.animateIn(formPanel, 140, 22)

        return root to (scroll to column)
    }

    private data class FieldBlock(
        val container: LinearLayout,
        val indexView: TextView,
        val input: EditText,
        val eyeBtn: FrameLayout?,
        val eyeIcon: ImageView?,
    )

    private fun buildDarkField(
        context: Context,
        indexLabel: String,
        label: String,
        hint: String,
        inputType: Int,
        passwordToggle: Boolean,
    ): FieldBlock {
        val wrap = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(context, 14)
            }
        }
        val labelRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(context, 7))
        }
        val indexTv = TextView(context).apply {
            text = indexLabel
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
            setTextColor(UiKit.signalEmerald)
            typeface = UiKit.monoFont(context, bold = true)
            letterSpacing = 0.08f
            includeFontPadding = false
            setPadding(0, 0, dp(context, 8), 0)
        }
        labelRow.addView(indexTv)
        labelRow.addView(
            TextView(context).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f)
                setTextColor(UiKit.obsidianMuted)
                typeface = UiKit.monoFont(context, bold = true)
                letterSpacing = 0.14f
                includeFontPadding = false
            },
        )
        wrap.addView(labelRow)

        val fieldRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiKit.rounded(context, UiKit.obsidianSurface, UiKit.obsidianBorder, 6, 1)
            setPadding(dp(context, 14), 0, dp(context, if (passwordToggle) 6 else 14), 0)
            minimumHeight = dp(context, 48)
        }
        val edit = EditText(context).apply {
            this.hint = hint
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            setTextColor(UiKit.obsidianText)
            setHintTextColor(Color.rgb(79, 98, 91))
            typeface = UiKit.bodyFont(context, bold = false)
            setSingleLine(true)
            this.inputType = inputType
            background = null
            setPadding(0, dp(context, 12), 0, dp(context, 12))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnFocusChangeListener { _, hasFocus ->
                fieldRow.background = UiKit.rounded(
                    context,
                    if (hasFocus) Color.rgb(18, 26, 23) else UiKit.obsidianSurface,
                    if (hasFocus) UiKit.signalEmerald else UiKit.obsidianBorder,
                    6,
                    if (hasFocus) 1 else 1,
                )
            }
        }
        fieldRow.addView(edit)

        var eyeBtn: FrameLayout? = null
        var eyeIcon: ImageView? = null
        if (passwordToggle) {
            eyeIcon = ImageView(context).apply {
                setImageDrawable(UiKit.vectorIcon(context, UiKit.IconKind.EYE, UiKit.obsidianMuted, 18))
                layoutParams = FrameLayout.LayoutParams(dp(context, 18), dp(context, 18), Gravity.CENTER)
            }
            eyeBtn = FrameLayout(context).apply {
                isClickable = true
                isFocusable = true
                contentDescription = "Toggle password visibility"
                layoutParams = LinearLayout.LayoutParams(dp(context, 42), dp(context, 42))
                addView(eyeIcon)
            }
            fieldRow.addView(eyeBtn)
        }
        wrap.addView(fieldRow)
        return FieldBlock(wrap, indexTv, edit, eyeBtn, eyeIcon)
    }

    /** Crisp architectural tab rail with animated sliding signal-emerald bottom bar. */
    private class UnderlineTabSwitch(
        context: Context,
        private val labels: List<String>,
        initialIndex: Int = 0,
        private val onSelect: (Int) -> Unit,
    ) : FrameLayout(context) {
        private val track = View(context)
        private val indicator = View(context)
        private val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        private val tabs = mutableListOf<TextView>()
        private var selected = initialIndex.coerceIn(0, (labels.size - 1).coerceAtLeast(0))

        init {
            track.setBackgroundColor(UiKit.obsidianBorder)
            addView(track, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 1).coerceAtLeast(1), Gravity.BOTTOM))
            indicator.setBackgroundColor(UiKit.signalEmerald)
            addView(indicator, LayoutParams(0, dp(context, 2).coerceAtLeast(2), Gravity.BOTTOM))
            addView(row)

            labels.forEachIndexed { idx, label ->
                val tv = TextView(context).apply {
                    text = label
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                    setTextColor(if (idx == selected) UiKit.obsidianText else UiKit.obsidianMuted)
                    typeface = UiKit.monoFont(context, bold = true)
                    letterSpacing = 0.14f
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                    setOnClickListener {
                        if (selected != idx) {
                            selected = idx
                            tabs.forEachIndexed { i, t ->
                                t.setTextColor(if (i == selected) UiKit.obsidianText else UiKit.obsidianMuted)
                            }
                            moveIndicator(animate = true)
                            onSelect(idx)
                        }
                    }
                }
                tabs += tv
                row.addView(tv)
            }
            post { moveIndicator(animate = false) }
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                if (tabs.isNotEmpty() && tabs[selected].width != indicator.width) {
                    moveIndicator(animate = false)
                }
            }
        }

        private fun moveIndicator(animate: Boolean) {
            if (tabs.isEmpty()) return
            val target = tabs[selected]
            val targetW = target.width
            if (targetW <= 0) return
            val lp = indicator.layoutParams
            if (lp.width != targetW) {
                lp.width = targetW
                indicator.layoutParams = lp
            }
            val x = target.left.toFloat()
            if (animate) {
                indicator.animate().translationX(x).setDuration(220).setInterpolator(DecelerateInterpolator()).start()
            } else {
                indicator.translationX = x
            }
        }
    }

    /** Custom architectural Canvas backdrop: drafting grid, corner crosshairs, subtle signal glow & scanline. */
    private class AuthGridBackdropView(context: Context) : View(context) {
        private val density = context.resources.displayMetrics.density
        private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(26, 148, 179, 168)
            strokeWidth = density * 0.6f
        }
        private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(95, 16, 185, 129)
            strokeWidth = density * 1.1f
        }
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val scanPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var sweep = 0f
        private var animator: ValueAnimator? = null

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            animator?.cancel()
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 7000L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    sweep = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        override fun onDetachedFromWindow() {
            animator?.cancel()
            animator = null
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            canvas.drawColor(UiKit.obsidian)

            // Restrained signal-emerald top-right halo
            glowPaint.shader = RadialGradient(
                w * 0.88f,
                h * 0.08f,
                w * 0.72f,
                intArrayOf(Color.argb(46, 16, 185, 129), Color.argb(12, 16, 185, 129), Color.TRANSPARENT),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, w, h, glowPaint)

            // Drafting grid
            val step = 36f * density
            var x = 0f
            while (x <= w) {
                canvas.drawLine(x, 0f, x, h, gridPaint)
                x += step
            }
            var y = 0f
            while (y <= h) {
                canvas.drawLine(0f, y, w, y, gridPaint)
                y += step
            }

            // Corner crosshair registration marks
            val m = 20f * density
            val arm = 8f * density
            canvas.drawLine(m, m, m + arm, m, crossPaint)
            canvas.drawLine(m, m, m, m + arm, crossPaint)
            canvas.drawLine(w - m, m, w - m - arm, m, crossPaint)
            canvas.drawLine(w - m, m, w - m, m + arm, crossPaint)

            // Subtle sweeping scanline
            val scanY = sweep * h
            val band = 90f * density
            scanPaint.shader = LinearGradient(
                0f, scanY - band, 0f, scanY,
                intArrayOf(Color.TRANSPARENT, Color.argb(20, 16, 185, 129)),
                null,
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, (scanY - band).coerceAtLeast(0f), w, scanY, scanPaint)
        }
    }

    private fun dp(context: Context, value: Int): Int = UiKit.dp(context, value)
}
