package com.hstech.hsbrowser

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

object UiKit {
    // Apple HIG System Grouped Light Palette + HS Browser Emerald Accent
    val bgCanvas = Color.rgb(242, 242, 247)      // #F2F2F7 (iOS System Grouped Background)
    val cardBg = Color.WHITE                     // #FFFFFF (iOS Secondary System Grouped Background)
    val cardAlt = Color.rgb(242, 242, 247)       // #F2F2F7
    val fieldFill = Color.argb(26, 118, 118, 128)// #767680 @ ~10% (iOS Tertiary Fill)
    val trackFill = Color.argb(31, 118, 118, 128)// #767680 @ 12% (iOS Segmented / Search track)

    val ink = Color.rgb(28, 28, 30)              // #1C1C1E (iOS Label)
    val inkSoft = Color.rgb(60, 60, 67)          // #3C3C43
    val muted = Color.rgb(142, 142, 147)         // #8E8E93 (iOS Secondary Label)
    val subtleText = Color.rgb(174, 174, 178)    // #AEAEB2 (iOS Tertiary Label)
    val border = Color.rgb(229, 229, 234)        // #E5E5EA (iOS Separator)
    val divider = Color.rgb(229, 229, 234)       // #E5E5EA

    val emerald = Color.rgb(11, 132, 87)         // #0B8457 (Primary HS Emerald)
    val emerald2 = Color.rgb(16, 163, 127)       // #10A37F
    val emeraldDeep = Color.rgb(8, 92, 61)       // #085C3D
    val emeraldTint = Color.argb(28, 11, 132, 87)
    val emeraldBorder = Color.argb(50, 11, 132, 87)
    val iosGreen = Color.rgb(52, 199, 89)        // #34C759 (iOS System Green)

    val sky = Color.rgb(0, 122, 255)             // #007AFF (iOS System Blue)
    val skyTint = Color.argb(26, 0, 122, 255)
    val violet = Color.rgb(88, 86, 214)          // #5856D6 (iOS Indigo)
    val violetTint = Color.argb(24, 88, 86, 214)
    val amber = Color.rgb(255, 149, 0)           // #FF9500 (iOS Orange)
    val amberTint = Color.argb(26, 255, 149, 0)
    val rose = Color.rgb(255, 59, 48)            // #FF3B30 (iOS System Red)
    val roseTint = Color.argb(24, 255, 59, 48)
    val slate = Color.rgb(142, 142, 147)         // #8E8E93
    val slateTint = Color.argb(24, 142, 142, 147)

    private var cachedMonoFont: Typeface? = null

    fun monoFont(context: Context, bold: Boolean = false): Typeface {
        val base = cachedMonoFont ?: runCatching {
            ResourcesCompat.getFont(context, R.font.jetbrains_mono)
        }.getOrNull()?.also { cachedMonoFont = it } ?: Typeface.MONOSPACE
        return Typeface.create(base, if (bold) Typeface.BOLD else Typeface.NORMAL)
    }

    enum class IconKind {
        HOME, PROFILES, SYNC, DETAILS, USER, BELL, MENU, BACK, FORWARD,
        FILTER, MORE, SHARE, DELETE, LAUNCH, LOCK, GLOBE, SHIELD, CPU,
        CLOCK, CHEVRON_RIGHT, CLOSE, RELOAD, WINDOWS, MAC, LINUX, ANDROID, BROWSER,
        BOOKMARK, STAR, COOKIE, DESKTOP, PHONE, SLIDERS, COPY, PLUS, EYE, SEARCH,
        SORT, CHECK, CHEVRON_DOWN
    }

    fun dp(context: Context, value: Int): Int = (value * context.resources.displayMetrics.density).toInt()
    fun dpf(context: Context, value: Float): Float = value * context.resources.displayMetrics.density

    fun rounded(
        context: Context,
        fill: Int = cardBg,
        stroke: Int = border,
        radiusDp: Int = 14,
        strokeDp: Int = 1,
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dpf(context, radiusDp.toFloat())
        setColor(fill)
        if (strokeDp > 0 && Color.alpha(stroke) > 0) {
            setStroke(dp(context, strokeDp).coerceAtLeast(1), stroke)
        }
    }

    /** Clean Apple Inset Grouped white surface with whisper-thin stroke. */
    fun groupedCard(context: Context, radiusDp: Int = 16): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dpf(context, radiusDp.toFloat())
        setColor(cardBg)
        setStroke(dp(context, 1).coerceAtLeast(1), Color.argb(14, 0, 0, 0))
    }

    fun glassCard(context: Context, radiusDp: Int = 16): GradientDrawable = groupedCard(context, radiusDp)

    fun emeraldHero(context: Context, radiusDp: Int = 20): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(emerald2, emerald, Color.rgb(9, 102, 68)),
    ).apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dpf(context, radiusDp.toFloat())
        setStroke(dp(context, 1).coerceAtLeast(1), Color.argb(40, 255, 255, 255))
    }

    fun emeraldPill(context: Context, radiusDp: Int = 14): Drawable {
        val base = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpf(context, radiusDp.toFloat())
            setColor(emerald)
        }
        return RippleDrawable(ColorStateList.valueOf(Color.argb(44, 255, 255, 255)), base, null)
    }

    fun circleSurface(context: Context, fill: Int = cardBg, stroke: Int = border): Drawable {
        val base = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill)
            if (Color.alpha(stroke) > 0) setStroke(dp(context, 1).coerceAtLeast(1), stroke)
        }
        return RippleDrawable(ColorStateList.valueOf(Color.argb(26, 0, 0, 0)), base, null)
    }

    fun text(
        context: Context,
        value: String,
        sizeSp: Float,
        color: Int = ink,
        bold: Boolean = false,
        medium: Boolean = false,
        mono: Boolean = false,
    ): TextView = TextView(context).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        typeface = when {
            mono -> monoFont(context, bold = bold)
            bold -> Typeface.create("sans-serif", Typeface.BOLD)
            medium -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
            else -> Typeface.create("sans-serif", Typeface.NORMAL)
        }
        if (sizeSp >= 22f && bold && !mono) {
            letterSpacing = -0.02f
        }
        includeFontPadding = false
    }

    fun badge(context: Context, label: String, fg: Int = emerald, bg: Int = emeraldTint, radiusDp: Int = 100): TextView {
        return text(context, label, 11f, fg, medium = true).apply {
            background = rounded(context, bg, Color.TRANSPARENT, radiusDp, 0)
            setPadding(dp(context, 9), dp(context, 4), dp(context, 9), dp(context, 4))
            gravity = Gravity.CENTER
            maxLines = 1
        }
    }

    fun noteColors(colorName: String): Triple<Int, Int, Int> = when (colorName.lowercase()) {
        "mint" -> Triple(Color.argb(28, 52, 199, 89), Color.rgb(20, 108, 46), Color.TRANSPARENT)
        "sky" -> Triple(Color.argb(24, 0, 122, 255), Color.rgb(0, 86, 179), Color.TRANSPARENT)
        "violet" -> Triple(Color.argb(24, 88, 86, 214), Color.rgb(67, 65, 168), Color.TRANSPARENT)
        "rose" -> Triple(Color.argb(22, 255, 59, 48), Color.rgb(190, 38, 30), Color.TRANSPARENT)
        "slate" -> Triple(fieldFill, inkSoft, Color.TRANSPARENT)
        else -> Triple(Color.argb(28, 255, 149, 0), Color.rgb(168, 92, 0), Color.TRANSPARENT)
    }

    fun osPalette(osName: String): Triple<IconKind, Int, Int> {
        val lc = osName.lowercase()
        return when {
            lc.contains("windows") -> Triple(IconKind.WINDOWS, sky, skyTint)
            lc.contains("mac") || lc.contains("ios") -> Triple(IconKind.MAC, Color.rgb(58, 58, 60), slateTint)
            lc.contains("linux") -> Triple(IconKind.LINUX, amber, amberTint)
            lc.contains("android") -> Triple(IconKind.ANDROID, emerald, emeraldTint)
            else -> Triple(IconKind.BROWSER, violet, violetTint)
        }
    }

    fun input(context: Context, hint: String, value: String = "", password: Boolean = false): EditText {
        return EditText(context).apply {
            this.hint = hint
            setText(value)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(ink)
            setHintTextColor(muted)
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            setSingleLine(true)
            if (password) {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            background = rounded(context, fieldFill, Color.TRANSPARENT, 12, 0)
            setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(context, 10)
            }
        }
    }

    /** Authentic iOS rounded Search Bar with leading magnifying-glass icon. */
    fun searchBar(context: Context, hintText: String, initialValue: String = ""): Pair<LinearLayout, EditText> {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(context, trackFill, Color.TRANSPARENT, 12, 0)
            setPadding(dp(context, 12), 0, dp(context, 8), 0)
            minimumHeight = dp(context, 40)
        }
        row.addView(
            ImageView(context).apply {
                setImageDrawable(vectorIcon(context, IconKind.SEARCH, muted, 16))
                layoutParams = LinearLayout.LayoutParams(dp(context, 16), dp(context, 16)).apply {
                    rightMargin = dp(context, 8)
                }
            },
        )
        val edit = EditText(context).apply {
            hint = hintText
            setText(initialValue)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(ink)
            setHintTextColor(muted)
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            setSingleLine(true)
            background = null
            setPadding(0, dp(context, 9), 0, dp(context, 9))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val clearBtn = ImageView(context).apply {
            setImageDrawable(vectorIcon(context, IconKind.CLOSE, muted, 14))
            visibility = if (initialValue.isNotBlank()) View.VISIBLE else View.GONE
            setPadding(dp(context, 6), dp(context, 6), dp(context, 6), dp(context, 6))
            setOnClickListener { edit.setText("") }
        }
        edit.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                clearBtn.visibility = if (!s.isNullOrEmpty()) View.VISIBLE else View.GONE
            }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        row.addView(edit)
        row.addView(clearBtn)
        return row to edit
    }

    fun primaryButton(context: Context, label: String): Button {
        return Button(context).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
            setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            background = emeraldPill(context, 14)
            isAllCaps = false
            stateListAnimator = null
            minHeight = dp(context, 50)
            attachPressScale(this)
        }
    }

    fun softButton(context: Context, label: String, textColor: Int = ink, fill: Int = fieldFill): Button {
        return Button(context).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            setTextColor(textColor)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            background = RippleDrawable(
                ColorStateList.valueOf(Color.argb(24, 0, 0, 0)),
                rounded(context, fill, Color.TRANSPARENT, 12, 0),
                null,
            )
            isAllCaps = false
            stateListAnimator = null
            minHeight = dp(context, 44)
            attachPressScale(this)
        }
    }

    fun iconCircleButton(
        context: Context,
        kind: IconKind,
        iconColor: Int = emerald,
        bgColor: Int = cardBg,
        strokeColor: Int = Color.argb(14, 0, 0, 0),
        sizeDp: Int = 36,
        iconDp: Int = 17,
        onClick: () -> Unit,
    ): FrameLayout {
        return FrameLayout(context).apply {
            background = circleSurface(context, bgColor, strokeColor)
            layoutParams = LinearLayout.LayoutParams(dp(context, sizeDp), dp(context, sizeDp))
            val iv = ImageView(context).apply {
                setImageDrawable(vectorIcon(context, kind, iconColor, iconDp))
                layoutParams = FrameLayout.LayoutParams(dp(context, iconDp), dp(context, iconDp), Gravity.CENTER)
            }
            addView(iv)
            attachPressScale(this)
            setOnClickListener { onClick() }
        }
    }

    /** Crisp iOS Settings-style squircle / circle icon tile. */
    fun pastelBadgeIcon(
        context: Context,
        kind: IconKind,
        fg: Int,
        bg: Int,
        boxDp: Int = 34,
        iconDp: Int = 17,
        circle: Boolean = false,
    ): FrameLayout {
        return FrameLayout(context).apply {
            val radius = if (circle) boxDp / 2 else (boxDp * 0.26f).toInt().coerceAtLeast(8)
            background = rounded(context, bg, Color.TRANSPARENT, radius, 0)
            layoutParams = LinearLayout.LayoutParams(dp(context, boxDp), dp(context, boxDp))
            addView(ImageView(context).apply {
                setImageDrawable(vectorIcon(context, kind, fg, iconDp))
                layoutParams = FrameLayout.LayoutParams(dp(context, iconDp), dp(context, iconDp), Gravity.CENTER)
            })
        }
    }

    /** Solid saturated iOS Settings squircle tile with crisp white icon inside. */
    fun iosSettingsIcon(
        context: Context,
        kind: IconKind,
        bg: Int,
        boxDp: Int = 30,
        iconDp: Int = 16,
    ): FrameLayout = pastelBadgeIcon(context, kind, Color.WHITE, bg, boxDp, iconDp, circle = false)

    fun spacer(context: Context, heightDp: Int): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, heightDp))
    }

    fun dividerView(context: Context, horizontalMarginDp: Int = 0): View = View(context).apply {
        setBackgroundColor(divider)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
            leftMargin = dp(context, horizontalMarginDp)
            rightMargin = dp(context, horizontalMarginDp)
        }
    }

    fun insetDividerView(context: Context, startMarginDp: Int = 56): View = View(context).apply {
        setBackgroundColor(divider)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
            leftMargin = dp(context, startMarginDp)
        }
    }

    fun spinner(context: Context, sizeDp: Int = 36): ProgressBar = ProgressBar(context).apply {
        indeterminateTintList = ColorStateList.valueOf(emerald)
        layoutParams = LinearLayout.LayoutParams(dp(context, sizeDp), dp(context, sizeDp))
    }

    fun animateIn(view: View, delayMs: Long = 0, fromYDp: Int = 10) {
        view.alpha = 0f
        view.translationY = dpf(view.context, fromYDp.toFloat())
        view.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay(delayMs)
            .setDuration(280)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    fun fadeOut(view: View, durationMs: Long = 220) {
        view.animate()
            .alpha(0f)
            .setDuration(durationMs)
            .withEndAction {
                view.visibility = View.GONE
                view.alpha = 1f
            }
            .start()
    }

    fun crossfadeContent(container: ViewGroup, nextView: View, slideRight: Boolean = true) {
        val offset = dpf(container.context, if (slideRight) 14f else -14f)
        container.removeAllViews()
        nextView.alpha = 0f
        nextView.translationX = offset
        container.addView(nextView)
        nextView.animate()
            .alpha(1f)
            .translationX(0f)
            .setDuration(220)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    @SuppressLint("ClickableViewAccessibility")
    fun attachPressScale(view: View) {
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.97f).scaleY(0.97f).alpha(0.86f).setDuration(80).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    v.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(140).setInterpolator(DecelerateInterpolator()).start()
            }
            false
        }
    }

    /** Applies top/bottom system bar & display cutout insets safely for edge-to-edge. */
    fun applySystemInsets(topTarget: View, bottomTarget: View) {
        val topPad = topTarget.paddingTop
        val botPad = bottomTarget.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(topTarget) { v, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(v.paddingLeft, topPad + sys.top, v.paddingRight, v.paddingBottom)
            insets
        }
        ViewCompat.setOnApplyWindowInsetsListener(bottomTarget) { v, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, botPad + sys.bottom)
            insets
        }
    }

    /** Clean Apple Alert-style centered Yes/No confirmation dialog. */
    fun showConfirmDialog(
        context: Context,
        title: String,
        message: String,
        confirmLabel: String = "Yes",
        cancelLabel: String = "No",
        destructive: Boolean = false,
        onConfirm: () -> Unit,
    ) {
        val dialog = Dialog(context).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
        }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = rounded(context, Color.argb(248, 255, 255, 255), Color.argb(20, 0, 0, 0), 20, 1)
            elevation = dpf(context, 12f)
            setPadding(0, dp(context, 22), 0, 0)
        }
        card.addView(
            text(context, title, 17f, ink, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(context, 22), 0, dp(context, 22), 0)
            },
        )
        card.addView(
            text(context, message, 13.5f, inkSoft).apply {
                gravity = Gravity.CENTER
                setLineSpacing(dpf(context, 2f), 1f)
                setPadding(dp(context, 22), dp(context, 6), dp(context, 22), dp(context, 20))
            },
        )
        card.addView(dividerView(context))

        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 48))
        }
        val cancelBtn = TextView(context).apply {
            text = cancelLabel
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(sky)
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            gravity = Gravity.CENTER
            background = RippleDrawable(ColorStateList.valueOf(Color.argb(24, 0, 0, 0)), null, null)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            setOnClickListener { dialog.dismiss() }
        }
        val vSep = View(context).apply {
            setBackgroundColor(divider)
            layoutParams = LinearLayout.LayoutParams(1, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val confirmBtn = TextView(context).apply {
            text = confirmLabel
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(if (destructive) rose else emerald)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            background = RippleDrawable(ColorStateList.valueOf(Color.argb(24, 0, 0, 0)), null, null)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            setOnClickListener {
                dialog.dismiss()
                onConfirm()
            }
        }
        actions.addView(cancelBtn)
        actions.addView(vSep)
        actions.addView(confirmBtn)
        card.addView(actions)

        val wrap = FrameLayout(context).apply {
            setPadding(dp(context, 38), 0, dp(context, 38), 0)
            addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        }
        dialog.setContentView(wrap)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.CENTER)
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
            attributes = attributes.apply { dimAmount = 0.36f }
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        animateIn(card, 0, 8)
        dialog.show()
    }

    /** Whisper-quiet Cupertino light canvas with ultra-soft atmospheric top glow. */
    class AmbientBackdropView(
        context: Context,
        private val topBias: Boolean = true,
    ) : View(context) {
        private val orbPaint1 = Paint(Paint.ANTI_ALIAS_FLAG)
        private val orbPaint2 = Paint(Paint.ANTI_ALIAS_FLAG)
        private val m1 = Matrix()
        private val m2 = Matrix()
        private var cx1 = 0f
        private var cy1 = 0f
        private var cx2 = 0f
        private var cy2 = 0f

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (w <= 0 || h <= 0) return
            val yScale = if (topBias) 1f else 0.7f
            cx1 = w * 0.2f
            cy1 = h * 0.08f * yScale
            orbPaint1.shader = RadialGradient(
                0f, 0f, (w * 0.8f).coerceAtLeast(120f),
                intArrayOf(Color.argb(22, 16, 163, 127), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP,
            )
            cx2 = w * 0.85f
            cy2 = h * 0.14f * yScale
            orbPaint2.shader = RadialGradient(
                0f, 0f, (w * 0.7f).coerceAtLeast(120f),
                intArrayOf(Color.argb(18, 0, 122, 255), Color.TRANSPARENT),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP,
            )
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(bgCanvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            m1.setTranslate(cx1, cy1)
            orbPaint1.shader?.setLocalMatrix(m1)
            canvas.drawRect(0f, 0f, w, h, orbPaint1)
            m2.setTranslate(cx2, cy2)
            orbPaint2.shader?.setLocalMatrix(m2)
            canvas.drawRect(0f, 0f, w, h, orbPaint2)
        }
    }

    /** Authentic Apple UISwitch toggle. */
    class AnimatedSwitch(
        context: Context,
        initialChecked: Boolean = false,
        private val onToggle: (Boolean) -> Unit,
    ) : FrameLayout(context) {
        private val track = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpf(context, 15f)
        }
        private val thumb = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.WHITE)
            }
            elevation = dpf(context, 2.5f)
        }
        private val trackOff = Color.rgb(230, 230, 235)
        private val trackOn = iosGreen
        private val eval = ArgbEvaluator()
        private val wPx = dp(context, 50)
        private val hPx = dp(context, 30)
        private val thumbSize = dp(context, 26)
        private val pad = dp(context, 2)

        var checked: Boolean = initialChecked
            private set

        init {
            layoutParams = LinearLayout.LayoutParams(wPx, hPx)
            background = track
            addView(thumb, LayoutParams(thumbSize, thumbSize, Gravity.CENTER_VERTICAL))
            applyVisual(if (checked) 1f else 0f)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                setChecked(!checked, animate = true)
                onToggle(checked)
            }
        }

        fun setChecked(next: Boolean, animate: Boolean = true) {
            checked = next
            val target = if (next) 1f else 0f
            if (!animate) {
                applyVisual(target)
                return
            }
            val start = if (next) 0f else 1f
            ValueAnimator.ofFloat(start, target).apply {
                duration = 200
                interpolator = DecelerateInterpolator()
                addUpdateListener { applyVisual((it.animatedValue as Float).coerceIn(0f, 1f)) }
                start()
            }
        }

        private fun applyVisual(progress: Float) {
            val col = eval.evaluate(progress, trackOff, trackOn) as Int
            track.setColor(col)
            val travel = (wPx - thumbSize - pad * 2).toFloat()
            thumb.translationX = pad + travel * progress
        }
    }

    /** Authentic iOS UISegmentedControl: matte translucent track with sliding white pill. */
    class AnimatedPillSwitch(
        context: Context,
        private val labels: List<String>,
        initialIndex: Int = 0,
        textSizeSp: Float = 13f,
        private val onSelect: (Int) -> Unit,
    ) : FrameLayout(context) {
        private val pillIndicator = View(context)
        private val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            elevation = dpf(context, 2f)
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        private val buttons = mutableListOf<TextView>()
        var selectedIndex: Int = initialIndex.coerceIn(0, (labels.size - 1).coerceAtLeast(0))
            private set

        init {
            background = rounded(context, trackFill, Color.TRANSPARENT, 10, 0)
            setPadding(dp(context, 3), dp(context, 3), dp(context, 3), dp(context, 3))
            pillIndicator.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpf(context, 8f)
                setColor(Color.WHITE)
                setStroke(dp(context, 1), Color.argb(24, 0, 0, 0))
            }
            pillIndicator.elevation = 0f
            addView(pillIndicator, LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(row)

            labels.forEachIndexed { idx, label ->
                val isSel = idx == selectedIndex
                val btn = text(
                    context,
                    label,
                    textSizeSp,
                    if (isSel) ink else inkSoft,
                    bold = isSel,
                    medium = !isSel,
                ).apply {
                    gravity = Gravity.CENTER
                    maxLines = 1
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                    setOnClickListener {
                        if (selectedIndex != idx) {
                            setSelected(idx, animate = true)
                            onSelect(idx)
                        }
                    }
                }
                buttons += btn
                row.addView(btn)
            }
            post { positionIndicator(animate = false) }
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                if (buttons.isNotEmpty() && buttons[selectedIndex].width != pillIndicator.width) {
                    positionIndicator(animate = false)
                }
            }
        }

        fun setSelected(index: Int, animate: Boolean = true) {
            val safe = index.coerceIn(0, (labels.size - 1).coerceAtLeast(0))
            selectedIndex = safe
            buttons.forEachIndexed { i, tv ->
                val sel = i == safe
                tv.setTextColor(if (sel) ink else inkSoft)
                tv.typeface = Typeface.create(if (sel) "sans-serif" else "sans-serif-medium", if (sel) Typeface.BOLD else Typeface.NORMAL)
            }
            positionIndicator(animate)
        }

        private fun positionIndicator(animate: Boolean) {
            if (buttons.isEmpty()) return
            val target = buttons[selectedIndex]
            val targetW = target.width
            if (targetW <= 0) return
            val targetX = target.left.toFloat()
            val lp = pillIndicator.layoutParams
            if (lp.width != targetW) {
                lp.width = targetW
                pillIndicator.layoutParams = lp
            }
            if (animate) {
                pillIndicator.animate().translationX(targetX).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
            } else {
                pillIndicator.translationX = targetX
            }
        }
    }

    /** Clean Apple-thin rounded progress bar. */
    class AnimatedProgressBar(
        context: Context,
        private val barColor: Int = emerald,
        private val trackColor: Int = Color.rgb(229, 229, 234),
        heightDp: Int = 5,
    ) : FrameLayout(context) {
        private val fill = View(context)
        private var fraction = 0f

        init {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, heightDp))
            background = rounded(context, trackColor, Color.TRANSPARENT, heightDp, 0)
            fill.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpf(context, heightDp.toFloat())
                setColor(barColor)
            }
            addView(fill, LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT))
        }

        fun setProgress(value: Float, animate: Boolean = true) {
            val clamped = value.coerceIn(0f, 1f)
            post {
                val totalW = width
                if (totalW <= 0) return@post
                val start = fraction
                fraction = clamped
                if (!animate) {
                    fill.layoutParams = (fill.layoutParams as LayoutParams).apply { width = (totalW * clamped).toInt() }
                } else {
                    ValueAnimator.ofFloat(start, clamped).apply {
                        duration = 360
                        interpolator = DecelerateInterpolator()
                        addUpdateListener { anim ->
                            val v = anim.animatedValue as Float
                            fill.layoutParams = (fill.layoutParams as LayoutParams).apply { width = (totalW * v).toInt() }
                        }
                        start()
                    }
                }
            }
        }
    }

    /** Draws crisp SF-style stroke icons directly on a Bitmap. */
    fun vectorIcon(context: Context, kind: IconKind, color: Int, sizeDp: Int = 20): Drawable {
        val px = dp(context, sizeDp).coerceAtLeast(24)
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = px * 0.08f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.FILL
        }
        val s = px.toFloat()
        fun p(x: Float, y: Float) = x * s / 24f

        when (kind) {
            IconKind.HOME -> {
                val path = Path().apply {
                    moveTo(p(3f, 1f), p(10f, 1f))
                    lineTo(p(12f, 1f), p(3f, 1f))
                    lineTo(p(21f, 1f), p(10f, 1f))
                    lineTo(p(21f, 1f), p(20f, 1f))
                    lineTo(p(15f, 1f), p(20f, 1f))
                    lineTo(p(15f, 1f), p(14f, 1f))
                    lineTo(p(9f, 1f), p(14f, 1f))
                    lineTo(p(9f, 1f), p(20f, 1f))
                    lineTo(p(3f, 1f), p(20f, 1f))
                    close()
                }
                c.drawPath(path, stroke)
            }
            IconKind.PROFILES -> {
                c.drawRoundRect(RectF(p(3f, 1f), p(4f, 1f), p(21f, 1f), p(17f, 1f)), p(2.5f, 1f), p(2.5f, 1f), stroke)
                c.drawLine(p(8f, 1f), p(21f, 1f), p(16f, 1f), p(21f, 1f), stroke)
                c.drawLine(p(12f, 1f), p(17f, 1f), p(12f, 1f), p(21f, 1f), stroke)
            }
            IconKind.SYNC, IconKind.RELOAD -> {
                val arc = RectF(p(4f, 1f), p(4f, 1f), p(20f, 1f), p(20f, 1f))
                c.drawArc(arc, -40f, 290f, false, stroke)
                c.drawLine(p(19.5f, 1f), p(4f, 1f), p(19.5f, 1f), p(9.5f, 1f), stroke)
                c.drawLine(p(14.5f, 1f), p(9.5f, 1f), p(19.5f, 1f), p(9.5f, 1f), stroke)
            }
            IconKind.DETAILS, IconKind.SHIELD -> {
                val path = Path().apply {
                    moveTo(p(12f, 1f), p(2.5f, 1f))
                    lineTo(p(19.5f, 1f), p(5.5f, 1f))
                    lineTo(p(19.5f, 1f), p(11.5f, 1f))
                    quadTo(p(19.5f, 1f), p(17.5f, 1f), p(12f, 1f), p(21.5f, 1f))
                    quadTo(p(4.5f, 1f), p(17.5f, 1f), p(4.5f, 1f), p(11.5f, 1f))
                    lineTo(p(4.5f, 1f), p(5.5f, 1f))
                    close()
                }
                c.drawPath(path, stroke)
                c.drawLine(p(9f, 1f), p(12f, 1f), p(11f, 1f), p(14f, 1f), stroke)
                c.drawLine(p(11f, 1f), p(14f, 1f), p(15.5f, 1f), p(9.5f, 1f), stroke)
            }
            IconKind.USER -> {
                c.drawCircle(p(12f, 1f), p(7.5f, 1f), p(3.8f, 1f), stroke)
                val arc = RectF(p(5f, 1f), p(14f, 1f), p(19f, 1f), p(25f, 1f))
                c.drawArc(arc, 180f, 180f, false, stroke)
            }
            IconKind.BELL -> {
                val path = Path().apply {
                    moveTo(p(6f, 1f), p(16f, 1f))
                    lineTo(p(6f, 1f), p(10f, 1f))
                    quadTo(p(6f, 1f), p(4f, 1f), p(12f, 1f), p(4f, 1f))
                    quadTo(p(18f, 1f), p(4f, 1f), p(18f, 1f), p(10f, 1f))
                    lineTo(p(18f, 1f), p(16f, 1f))
                    lineTo(p(20f, 1f), p(18f, 1f))
                    lineTo(p(4f, 1f), p(18f, 1f))
                    close()
                }
                c.drawPath(path, stroke)
                c.drawLine(p(10f, 1f), p(20.5f, 1f), p(14f, 1f), p(20.5f, 1f), stroke)
            }
            IconKind.MENU -> {
                c.drawLine(p(4f, 1f), p(7f, 1f), p(20f, 1f), p(7f, 1f), stroke)
                c.drawLine(p(4f, 1f), p(12f, 1f), p(16f, 1f), p(12f, 1f), stroke)
                c.drawLine(p(4f, 1f), p(17f, 1f), p(20f, 1f), p(17f, 1f), stroke)
            }
            IconKind.BACK -> {
                c.drawLine(p(15f, 1f), p(6f, 1f), p(9f, 1f), p(12f, 1f), stroke)
                c.drawLine(p(9f, 1f), p(12f, 1f), p(15f, 1f), p(18f, 1f), stroke)
            }
            IconKind.FORWARD, IconKind.CHEVRON_RIGHT -> {
                c.drawLine(p(9f, 1f), p(6f, 1f), p(15f, 1f), p(12f, 1f), stroke)
                c.drawLine(p(15f, 1f), p(12f, 1f), p(9f, 1f), p(18f, 1f), stroke)
            }
            IconKind.FILTER -> {
                val path = Path().apply {
                    moveTo(p(4f, 1f), p(5f, 1f))
                    lineTo(p(20f, 1f), p(5f, 1f))
                    lineTo(p(14f, 1f), p(12.5f, 1f))
                    lineTo(p(14f, 1f), p(19f, 1f))
                    lineTo(p(10f, 1f), p(17f, 1f))
                    lineTo(p(10f, 1f), p(12.5f, 1f))
                    close()
                }
                c.drawPath(path, stroke)
            }
            IconKind.MORE -> {
                c.drawCircle(p(6f, 1f), p(12f, 1f), p(1.4f, 1f), fill)
                c.drawCircle(p(12f, 1f), p(12f, 1f), p(1.4f, 1f), fill)
                c.drawCircle(p(18f, 1f), p(12f, 1f), p(1.4f, 1f), fill)
            }
            IconKind.SHARE -> {
                c.drawRoundRect(RectF(p(5f, 1f), p(10f, 1f), p(19f, 1f), p(20.5f, 1f)), p(2.2f, 1f), p(2.2f, 1f), stroke)
                c.drawLine(p(12f, 1f), p(3.5f, 1f), p(12f, 1f), p(14f, 1f), stroke)
                c.drawLine(p(8.5f, 1f), p(7f, 1f), p(12f, 1f), p(3.5f, 1f), stroke)
                c.drawLine(p(15.5f, 1f), p(7f, 1f), p(12f, 1f), p(3.5f, 1f), stroke)
            }
            IconKind.DELETE -> {
                c.drawLine(p(4f, 1f), p(6.5f, 1f), p(20f, 1f), p(6.5f, 1f), stroke)
                c.drawLine(p(9f, 1f), p(4f, 1f), p(15f, 1f), p(4f, 1f), stroke)
                c.drawRoundRect(RectF(p(6.5f, 1f), p(6.5f, 1f), p(17.5f, 1f), p(20f, 1f)), p(2f, 1f), p(2f, 1f), stroke)
                c.drawLine(p(10f, 1f), p(10f, 1f), p(10f, 1f), p(16.5f, 1f), stroke)
                c.drawLine(p(14f, 1f), p(10f, 1f), p(14f, 1f), p(16.5f, 1f), stroke)
            }
            IconKind.LAUNCH -> {
                val path = Path().apply {
                    moveTo(p(7f, 1f), p(5f, 1f))
                    lineTo(p(19f, 1f), p(12f, 1f))
                    lineTo(p(7f, 1f), p(19f, 1f))
                    close()
                }
                c.drawPath(path, fill)
            }
            IconKind.LOCK -> {
                c.drawRoundRect(RectF(p(5f, 1f), p(11f, 1f), p(19f, 1f), p(20f, 1f)), p(2.5f, 1f), p(2.5f, 1f), stroke)
                c.drawArc(RectF(p(8f, 1f), p(4.5f, 1f), p(16f, 1f), p(12.5f, 1f)), 180f, 180f, false, stroke)
            }
            IconKind.GLOBE, IconKind.BROWSER -> {
                c.drawCircle(p(12f, 1f), p(12f, 1f), p(8.5f, 1f), stroke)
                c.drawLine(p(3.5f, 1f), p(12f, 1f), p(20.5f, 1f), p(12f, 1f), stroke)
                c.drawOval(RectF(p(8.2f, 1f), p(3.5f, 1f), p(15.8f, 1f), p(20.5f, 1f)), stroke)
            }
            IconKind.CPU -> {
                c.drawRoundRect(RectF(p(6.5f, 1f), p(6.5f, 1f), p(17.5f, 1f), p(17.5f, 1f)), p(2f, 1f), p(2f, 1f), stroke)
                c.drawRect(RectF(p(10f, 1f), p(10f, 1f), p(14f, 1f), p(14f, 1f)), stroke)
                c.drawLine(p(9.5f, 1f), p(3.5f, 1f), p(9.5f, 1f), p(6.5f, 1f), stroke)
                c.drawLine(p(14.5f, 1f), p(3.5f, 1f), p(14.5f, 1f), p(6.5f, 1f), stroke)
                c.drawLine(p(9.5f, 1f), p(17.5f, 1f), p(9.5f, 1f), p(20.5f, 1f), stroke)
                c.drawLine(p(14.5f, 1f), p(17.5f, 1f), p(14.5f, 1f), p(20.5f, 1f), stroke)
            }
            IconKind.CLOCK -> {
                c.drawCircle(p(12f, 1f), p(12f, 1f), p(8.5f, 1f), stroke)
                c.drawLine(p(12f, 1f), p(7.5f, 1f), p(12f, 1f), p(12.5f, 1f), stroke)
                c.drawLine(p(12f, 1f), p(12.5f, 1f), p(15.5f, 1f), p(14.5f, 1f), stroke)
            }
            IconKind.CLOSE -> {
                c.drawLine(p(6f, 1f), p(6f, 1f), p(18f, 1f), p(18f, 1f), stroke)
                c.drawLine(p(18f, 1f), p(6f, 1f), p(6f, 1f), p(18f, 1f), stroke)
            }
            IconKind.WINDOWS -> {
                c.drawRect(RectF(p(4f, 1f), p(4.5f, 1f), p(11f, 1f), p(11f, 1f)), fill)
                c.drawRect(RectF(p(13f, 1f), p(4.5f, 1f), p(20f, 1f), p(11f, 1f)), fill)
                c.drawRect(RectF(p(4f, 1f), p(13f, 1f), p(11f, 1f), p(19.5f, 1f)), fill)
                c.drawRect(RectF(p(13f, 1f), p(13f, 1f), p(20f, 1f), p(19.5f, 1f)), fill)
            }
            IconKind.MAC -> {
                c.drawCircle(p(12f, 1f), p(13.5f, 1f), p(6.2f, 1f), stroke)
                c.drawLine(p(12f, 1f), p(7f, 1f), p(14.5f, 1f), p(4f, 1f), stroke)
            }
            IconKind.LINUX, IconKind.ANDROID -> {
                c.drawArc(RectF(p(5.5f, 1f), p(5f, 1f), p(18.5f, 1f), p(16f, 1f)), 180f, 180f, true, stroke)
                c.drawRoundRect(RectF(p(5.5f, 1f), p(10.5f, 1f), p(18.5f, 1f), p(19f, 1f)), p(2f, 1f), p(2f, 1f), stroke)
                c.drawLine(p(8f, 1f), p(5.8f, 1f), p(6.5f, 1f), p(3.5f, 1f), stroke)
                c.drawLine(p(16f, 1f), p(5.8f, 1f), p(17.5f, 1f), p(3.5f, 1f), stroke)
            }
            IconKind.BOOKMARK -> {
                val path = Path().apply {
                    moveTo(p(6f, 1f), p(3.5f, 1f))
                    lineTo(p(18f, 1f), p(3.5f, 1f))
                    lineTo(p(18f, 1f), p(20.5f, 1f))
                    lineTo(p(12f, 1f), p(15.5f, 1f))
                    lineTo(p(6f, 1f), p(20.5f, 1f))
                    close()
                }
                c.drawPath(path, stroke)
            }
            IconKind.STAR -> {
                val path = Path().apply {
                    moveTo(p(12f, 1f), p(3f, 1f))
                    lineTo(p(14.7f, 1f), p(8.6f, 1f))
                    lineTo(p(20.8f, 1f), p(9.5f, 1f))
                    lineTo(p(16.4f, 1f), p(13.8f, 1f))
                    lineTo(p(17.4f, 1f), p(19.9f, 1f))
                    lineTo(p(12f, 1f), p(17f, 1f))
                    lineTo(p(6.6f, 1f), p(19.9f, 1f))
                    lineTo(p(7.6f, 1f), p(13.8f, 1f))
                    lineTo(p(3.2f, 1f), p(9.5f, 1f))
                    lineTo(p(9.3f, 1f), p(8.6f, 1f))
                    close()
                }
                c.drawPath(path, stroke)
            }
            IconKind.COOKIE -> {
                c.drawCircle(p(12f, 1f), p(12f, 1f), p(8.5f, 1f), stroke)
                c.drawCircle(p(9.2f, 1f), p(9.2f, 1f), p(1.3f, 1f), fill)
                c.drawCircle(p(14.5f, 1f), p(9.8f, 1f), p(1.2f, 1f), fill)
                c.drawCircle(p(10.5f, 1f), p(14.8f, 1f), p(1.3f, 1f), fill)
                c.drawCircle(p(15f, 1f), p(14.6f, 1f), p(1.1f, 1f), fill)
            }
            IconKind.DESKTOP -> {
                c.drawRoundRect(RectF(p(3f, 1f), p(4f, 1f), p(21f, 1f), p(16f, 1f)), p(2f, 1f), p(2f, 1f), stroke)
                c.drawLine(p(8f, 1f), p(20f, 1f), p(16f, 1f), p(20f, 1f), stroke)
                c.drawLine(p(12f, 1f), p(16f, 1f), p(12f, 1f), p(20f, 1f), stroke)
            }
            IconKind.PHONE -> {
                c.drawRoundRect(RectF(p(7f, 1f), p(2.8f, 1f), p(17f, 1f), p(21.2f, 1f)), p(2.4f, 1f), p(2.4f, 1f), stroke)
                c.drawCircle(p(12f, 1f), p(18f, 1f), p(0.9f, 1f), fill)
            }
            IconKind.SLIDERS -> {
                c.drawLine(p(4f, 1f), p(7f, 1f), p(20f, 1f), p(7f, 1f), stroke)
                c.drawCircle(p(9f, 1f), p(7f, 1f), p(2f, 1f), fill)
                c.drawLine(p(4f, 1f), p(12f, 1f), p(20f, 1f), p(12f, 1f), stroke)
                c.drawCircle(p(15f, 1f), p(12f, 1f), p(2f, 1f), fill)
                c.drawLine(p(4f, 1f), p(17f, 1f), p(20f, 1f), p(17f, 1f), stroke)
                c.drawCircle(p(10f, 1f), p(17f, 1f), p(2f, 1f), fill)
            }
            IconKind.COPY -> {
                c.drawRoundRect(RectF(p(8.5f, 1f), p(8.5f, 1f), p(19.5f, 1f), p(19.5f, 1f)), p(2f, 1f), p(2f, 1f), stroke)
                val back = Path().apply {
                    moveTo(p(15.5f, 1f), p(8.5f, 1f))
                    lineTo(p(15.5f, 1f), p(5f, 1f))
                    lineTo(p(5f, 1f), p(5f, 1f))
                    lineTo(p(5f, 1f), p(15.5f, 1f))
                    lineTo(p(8.5f, 1f), p(15.5f, 1f))
                }
                c.drawPath(back, stroke)
            }
            IconKind.PLUS -> {
                c.drawLine(p(12f, 1f), p(5f, 1f), p(12f, 1f), p(19f, 1f), stroke)
                c.drawLine(p(5f, 1f), p(12f, 1f), p(19f, 1f), p(12f, 1f), stroke)
            }
            IconKind.EYE -> {
                val eye = Path().apply {
                    moveTo(p(2.5f, 1f), p(12f, 1f))
                    quadTo(p(12f, 1f), p(5f, 1f), p(21.5f, 1f), p(12f, 1f))
                    quadTo(p(12f, 1f), p(19f, 1f), p(2.5f, 1f), p(12f, 1f))
                    close()
                }
                c.drawPath(eye, stroke)
                c.drawCircle(p(12f, 1f), p(12f, 1f), p(2.6f, 1f), stroke)
            }
            IconKind.SEARCH -> {
                c.drawCircle(p(10.5f, 1f), p(10.5f, 1f), p(6f, 1f), stroke)
                c.drawLine(p(15f, 1f), p(15f, 1f), p(20f, 1f), p(20f, 1f), stroke)
            }
            IconKind.SORT -> {
                c.drawLine(p(4f, 1f), p(7f, 1f), p(20f, 1f), p(7f, 1f), stroke)
                c.drawLine(p(6.5f, 1f), p(12f, 1f), p(17.5f, 1f), p(12f, 1f), stroke)
                c.drawLine(p(9.5f, 1f), p(17f, 1f), p(14.5f, 1f), p(17f, 1f), stroke)
            }
            IconKind.CHECK -> {
                c.drawLine(p(5f, 1f), p(12.5f, 1f), p(9.5f, 1f), p(17f, 1f), stroke)
                c.drawLine(p(9.5f, 1f), p(17f, 1f), p(19f, 1f), p(7.5f, 1f), stroke)
            }
            IconKind.CHEVRON_DOWN -> {
                c.drawLine(p(6.5f, 1f), p(9.5f, 1f), p(12f, 1f), p(15f, 1f), stroke)
                c.drawLine(p(12f, 1f), p(15f, 1f), p(17.5f, 1f), p(9.5f, 1f), stroke)
            }
        }
        return BitmapDrawable(context.resources, bmp)
    }

    fun showUpdateDialog(
        activity: Activity,
        info: VersionChecker.UpdateInfo,
        onDismissLater: (() -> Unit)? = null,
    ) {
        val dialog = Dialog(activity).apply { requestWindowFeature(Window.FEATURE_NO_TITLE) }
        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = groupedCard(activity, 22)
            setPadding(dp(22), dp(22), dp(22), dp(18))
            elevation = dpf(activity, 8f)
        }
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(iosSettingsIcon(activity, IconKind.SHIELD, emerald, 38, 20))
        header.addView(
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(
                    text(
                        activity,
                        if (info.isRequired) "Update Required" else "Update Available",
                        17.5f,
                        ink,
                        bold = true,
                    ),
                )
                addView(
                    text(
                        activity,
                        "Version ${info.latestName} is ready (installed ${info.currentName})",
                        12.5f,
                        muted,
                    ).apply { setPadding(0, dp(2), 0, 0) },
                )
            },
        )
        card.addView(header)

        if (info.releaseNotes.isNotBlank()) {
            card.addView(
                LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    background = rounded(activity, bgCanvas, border, 14, 1)
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = dp(14)
                    }
                    addView(text(activity, "WHAT'S NEW", 11f, muted, bold = true).apply { letterSpacing = 0.04f })
                    addView(
                        text(activity, info.releaseNotes, 13f, inkSoft).apply {
                            setPadding(0, dp(6), 0, 0)
                            setLineSpacing(dpf(activity, 3f), 1f)
                        },
                    )
                },
            )
        }

        val btnRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(18)
            }
        }
        if (!info.isRequired) {
            val laterBtn = softButton(activity, "Later", inkSoft, fieldFill).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply { rightMargin = dp(10) }
                setOnClickListener {
                    dialog.dismiss()
                    onDismissLater?.invoke()
                }
            }
            btnRow.addView(laterBtn)
        }
        val updateBtn = primaryButton(activity, "Update Now").apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
            setOnClickListener {
                runCatching {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(info.downloadUrl)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    activity.startActivity(intent)
                }
                if (!info.isRequired) dialog.dismiss()
            }
        }
        btnRow.addView(updateBtn)
        card.addView(btnRow)

        val outer = FrameLayout(activity).apply {
            setPadding(dp(24), dp(24), dp(24), dp(24))
            addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        }
        dialog.setContentView(outer)
        dialog.setCancelable(!info.isRequired)
        dialog.setCanceledOnTouchOutside(!info.isRequired)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }
}
