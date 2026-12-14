package com.hstech.hsbrowser

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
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
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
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
    // Reference light canvas + HS Browser emerald & forest ink theme
    val bgCanvas = Color.rgb(245, 247, 250)      // #F5F7FA
    val cardBg = Color.WHITE
    val cardAlt = Color.rgb(248, 250, 252)       // #F8FAFC
    val ink = Color.rgb(17, 23, 22)              // #111716
    val inkSoft = Color.rgb(53, 68, 62)          // #35443E
    val muted = Color.rgb(100, 116, 139)         // #64748B
    val subtleText = Color.rgb(148, 163, 184)    // #94A3B8
    val border = Color.rgb(229, 234, 240)        // #E5EAF0
    val divider = Color.rgb(241, 245, 249)       // #F1F5F9

    val emerald = Color.rgb(14, 124, 91)         // #0E7C5B
    val emerald2 = Color.rgb(17, 148, 107)       // #11946B
    val emeraldDeep = Color.rgb(19, 78, 58)      // #134E3A
    val emeraldTint = Color.rgb(232, 245, 239)   // #E8F5EF
    val emeraldBorder = Color.argb(65, 17, 148, 107)

    val sky = Color.rgb(14, 165, 233)
    val skyTint = Color.rgb(224, 242, 254)
    val violet = Color.rgb(124, 58, 237)
    val violetTint = Color.rgb(237, 233, 254)
    val amber = Color.rgb(217, 119, 6)
    val amberTint = Color.rgb(254, 243, 199)
    val rose = Color.rgb(225, 29, 72)
    val roseTint = Color.rgb(255, 228, 230)
    val slate = Color.rgb(71, 85, 105)
    val slateTint = Color.rgb(241, 245, 249)

    // Obsidian architectural console tokens (used for Login / Register)
    val obsidian = Color.rgb(9, 13, 12)          // #090D0C
    val obsidianSurface = Color.rgb(16, 22, 20)  // #101614
    val obsidianBorder = Color.rgb(34, 48, 43)   // #22302B
    val obsidianText = Color.rgb(238, 244, 241)  // #EEF4F1
    val obsidianMuted = Color.rgb(130, 148, 141) // #82948D
    val signalEmerald = Color.rgb(16, 185, 129)  // #10B981
    val signalInk = Color.rgb(4, 28, 19)         // #041C13

    private var cachedDisplayFont: Typeface? = null
    private var cachedBodyFont: Typeface? = null
    private var cachedMonoFont: Typeface? = null

    fun displayFont(context: Context, bold: Boolean = true): Typeface {
        val base = cachedDisplayFont ?: runCatching {
            ResourcesCompat.getFont(context, R.font.space_grotesk)
        }.getOrNull()?.also { cachedDisplayFont = it } ?: Typeface.DEFAULT
        return Typeface.create(base, if (bold) Typeface.BOLD else Typeface.NORMAL)
    }

    fun bodyFont(context: Context, bold: Boolean = false): Typeface {
        val base = cachedBodyFont ?: runCatching {
            ResourcesCompat.getFont(context, R.font.plus_jakarta_sans)
        }.getOrNull()?.also { cachedBodyFont = it } ?: Typeface.DEFAULT
        return Typeface.create(base, if (bold) Typeface.BOLD else Typeface.NORMAL)
    }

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
        BOOKMARK, STAR, COOKIE, DESKTOP, PHONE, SLIDERS, COPY, PLUS, EYE
    }

    fun dp(context: Context, value: Int): Int = (value * context.resources.displayMetrics.density).toInt()
    fun dpf(context: Context, value: Float): Float = value * context.resources.displayMetrics.density

    fun rounded(
        context: Context,
        fill: Int = cardBg,
        stroke: Int = border,
        radiusDp: Int = 18,
        strokeDp: Int = 1,
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dpf(context, radiusDp.toFloat())
        setColor(fill)
        if (strokeDp > 0 && Color.alpha(stroke) > 0) {
            setStroke(dp(context, strokeDp).coerceAtLeast(1), stroke)
        }
    }

    fun glassCard(context: Context, radiusDp: Int = 20): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dpf(context, radiusDp.toFloat())
        setColor(Color.argb(236, 255, 255, 255))
        setStroke(dp(context, 1).coerceAtLeast(1), Color.argb(210, 232, 239, 246))
    }

    fun emeraldHero(context: Context, radiusDp: Int = 24): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(Color.rgb(34, 193, 144), emerald2, Color.rgb(12, 92, 68)),
    ).apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dpf(context, radiusDp.toFloat())
        setStroke(dp(context, 1).coerceAtLeast(1), Color.argb(90, 255, 255, 255))
    }

    fun emeraldPill(context: Context, radiusDp: Int = 24): Drawable {
        val base = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(emerald2, emerald),
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpf(context, radiusDp.toFloat())
        }
        return RippleDrawable(ColorStateList.valueOf(Color.argb(48, 255, 255, 255)), base, null)
    }

    fun circleSurface(context: Context, fill: Int = cardBg, stroke: Int = border): Drawable {
        val base = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill)
            if (Color.alpha(stroke) > 0) setStroke(dp(context, 1).coerceAtLeast(1), stroke)
        }
        return RippleDrawable(ColorStateList.valueOf(Color.argb(30, 17, 23, 22)), base, null)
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
            bold && sizeSp >= 16f -> displayFont(context, bold = true)
            bold -> bodyFont(context, bold = true)
            medium -> bodyFont(context, bold = false)
            else -> bodyFont(context, bold = false)
        }
        includeFontPadding = false
    }

    fun badge(context: Context, label: String, fg: Int = emerald, bg: Int = emeraldTint, radiusDp: Int = 10): TextView {
        return text(context, label, 10.5f, fg, bold = true).apply {
            background = rounded(context, bg, Color.TRANSPARENT, radiusDp, 0)
            setPadding(dp(context, 8), dp(context, 4), dp(context, 8), dp(context, 4))
            gravity = Gravity.CENTER
            maxLines = 1
        }
    }

    fun noteColors(colorName: String): Triple<Int, Int, Int> = when (colorName.lowercase()) {
        "mint" -> Triple(Color.rgb(220, 252, 231), Color.rgb(20, 83, 45), Color.rgb(34, 197, 94))
        "sky" -> Triple(Color.rgb(224, 242, 254), Color.rgb(7, 89, 133), Color.rgb(2, 132, 199))
        "violet" -> Triple(Color.rgb(237, 233, 254), Color.rgb(76, 29, 149), Color.rgb(124, 58, 237))
        "rose" -> Triple(Color.rgb(255, 228, 230), Color.rgb(136, 19, 55), Color.rgb(225, 29, 72))
        "slate" -> Triple(Color.rgb(241, 245, 249), Color.rgb(51, 65, 85), Color.rgb(100, 116, 139))
        else -> Triple(Color.rgb(255, 246, 216), Color.rgb(124, 79, 0), Color.rgb(244, 165, 28))
    }

    fun osPalette(osName: String): Triple<IconKind, Int, Int> {
        val lc = osName.lowercase()
        return when {
            lc.contains("windows") -> Triple(IconKind.WINDOWS, sky, skyTint)
            lc.contains("mac") || lc.contains("ios") -> Triple(IconKind.MAC, slate, slateTint)
            lc.contains("linux") -> Triple(IconKind.LINUX, amber, amberTint)
            lc.contains("android") -> Triple(IconKind.ANDROID, emerald, emeraldTint)
            else -> Triple(IconKind.BROWSER, violet, violetTint)
        }
    }

    fun input(context: Context, hint: String, value: String = "", password: Boolean = false): EditText {
        return EditText(context).apply {
            this.hint = hint
            setText(value)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            setTextColor(ink)
            setHintTextColor(subtleText)
            setSingleLine(true)
            if (password) {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            background = rounded(context, cardAlt, border, 14, 1)
            setPadding(dp(context, 14), dp(context, 13), dp(context, 14), dp(context, 13))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(context, 10)
            }
        }
    }

    fun primaryButton(context: Context, label: String): Button {
        return Button(context).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(Color.WHITE)
            typeface = displayFont(context, bold = true)
            letterSpacing = 0.02f
            background = emeraldPill(context, 10)
            isAllCaps = false
            stateListAnimator = null
            minHeight = dp(context, 48)
            attachPressScale(this)
        }
    }

    fun softButton(context: Context, label: String, textColor: Int = ink, fill: Int = cardBg): Button {
        return Button(context).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTextColor(textColor)
            typeface = bodyFont(context, bold = true)
            background = RippleDrawable(
                ColorStateList.valueOf(Color.argb(24, 17, 23, 22)),
                rounded(context, fill, border, 10, 1),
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
        iconColor: Int = ink,
        bgColor: Int = cardBg,
        strokeColor: Int = border,
        sizeDp: Int = 40,
        iconDp: Int = 18,
        onClick: () -> Unit,
    ): FrameLayout {
        return FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(context, sizeDp), dp(context, sizeDp))
            background = circleSurface(context, bgColor, strokeColor)
            isClickable = true
            isFocusable = true
            addView(ImageView(context).apply {
                setImageDrawable(vectorIcon(context, kind, iconColor, iconDp))
                layoutParams = FrameLayout.LayoutParams(dp(context, iconDp), dp(context, iconDp), Gravity.CENTER)
            })
            attachPressScale(this)
            setOnClickListener { onClick() }
        }
    }

    fun pastelBadgeIcon(
        context: Context,
        kind: IconKind,
        fgColor: Int,
        bgColor: Int,
        boxDp: Int = 42,
        iconDp: Int = 20,
        circle: Boolean = true,
    ): FrameLayout {
        return FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(context, boxDp), dp(context, boxDp))
            background = if (circle) {
                GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(bgColor) }
            } else {
                rounded(context, bgColor, Color.TRANSPARENT, 13, 0)
            }
            addView(ImageView(context).apply {
                setImageDrawable(vectorIcon(context, kind, fgColor, iconDp))
                layoutParams = FrameLayout.LayoutParams(dp(context, iconDp), dp(context, iconDp), Gravity.CENTER)
            })
        }
    }

    fun dividerView(context: Context, horizontalMarginDp: Int = 0): View = View(context).apply {
        setBackgroundColor(divider)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 1).coerceAtLeast(1)).apply {
            setMargins(dp(context, horizontalMarginDp), 0, dp(context, horizontalMarginDp), 0)
        }
    }

    fun spinner(context: Context, sizeDp: Int = 40): ProgressBar = ProgressBar(context).apply {
        isIndeterminate = true
        indeterminateTintList = ColorStateList.valueOf(emerald2)
        layoutParams = LinearLayout.LayoutParams(dp(context, sizeDp), dp(context, sizeDp))
    }

    fun spacer(context: Context, heightDp: Int): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(context, heightDp))
    }

    fun animateIn(view: View, delayMs: Long = 0, fromYDp: Int = 14) {
        view.animate().cancel()
        view.alpha = 0f
        view.translationY = dpf(view.context, fromYDp.toFloat())
        view.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay(delayMs)
            .setDuration(260)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    fun crossfadeContent(container: ViewGroup, newChild: View, slideRight: Boolean = true) {
        val offset = dpf(container.context, if (slideRight) 22f else -22f)
        container.removeAllViews()
        newChild.alpha = 0f
        newChild.translationX = offset
        container.addView(newChild)
        newChild.animate()
            .alpha(1f)
            .translationX(0f)
            .setDuration(240)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    fun fadeOut(view: View, durationMs: Long = 220) {
        view.animate()
            .alpha(0f)
            .setDuration(durationMs)
            .withEndAction { view.visibility = View.GONE }
            .start()
    }

    @SuppressLint("ClickableViewAccessibility")
    fun attachPressScale(view: View) {
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    v.animate().scaleX(1f).scaleY(1f).setDuration(140).setInterpolator(OvershootInterpolator(1.2f)).start()
            }
            false
        }
    }

    /** Applies top/bottom system bar & display cutout insets safely for targetSdk 35 edge-to-edge. */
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

    /** Soft animated pastel atmospheric aura backdrop aligned with the reference UI. */
    class AmbientBackdropView(
        context: Context,
        private val topBias: Boolean = true,
    ) : View(context) {
        private val orbPaint1 = Paint(Paint.ANTI_ALIAS_FLAG)
        private val orbPaint2 = Paint(Paint.ANTI_ALIAS_FLAG)
        private val orbPaint3 = Paint(Paint.ANTI_ALIAS_FLAG)
        private val m1 = Matrix()
        private val m2 = Matrix()
        private val m3 = Matrix()
        private var phase = 0f
        private var animator: ValueAnimator? = null
        private var cx1 = 0f
        private var cy1 = 0f
        private var cx2 = 0f
        private var cy2 = 0f
        private var cx3 = 0f
        private var cy3 = 0f
        private val drift = dpf(context, 18f)

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (w <= 0 || h <= 0) return
            val yScale = if (topBias) 1f else 0.7f
            cx1 = w * 0.16f
            cy1 = h * 0.10f * yScale
            val r1 = (w * 0.72f).coerceAtLeast(120f)
            orbPaint1.shader = RadialGradient(
                0f, 0f, r1,
                intArrayOf(Color.argb(64, 17, 184, 132), Color.argb(24, 52, 211, 153), Color.TRANSPARENT),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP,
            )

            cx2 = w * 0.86f
            cy2 = h * 0.16f * yScale
            val r2 = (w * 0.68f).coerceAtLeast(120f)
            orbPaint2.shader = RadialGradient(
                0f, 0f, r2,
                intArrayOf(Color.argb(58, 56, 189, 248), Color.argb(20, 125, 211, 252), Color.TRANSPARENT),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )

            cx3 = w * 0.52f
            cy3 = h * 0.30f * yScale
            val r3 = (w * 0.60f).coerceAtLeast(120f)
            orbPaint3.shader = RadialGradient(
                0f, 0f, r3,
                intArrayOf(Color.argb(38, 139, 92, 246), Color.argb(12, 167, 139, 250), Color.TRANSPARENT),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP,
            )
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(bgCanvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            val sinA = kotlin.math.sin(phase * Math.PI * 2.0).toFloat()
            val cosA = kotlin.math.cos(phase * Math.PI * 2.0).toFloat()

            m1.setTranslate(cx1 + drift * sinA, cy1 + drift * 0.6f * cosA)
            orbPaint1.shader?.setLocalMatrix(m1)
            canvas.drawRect(0f, 0f, w, h, orbPaint1)

            m2.setTranslate(cx2 - drift * 0.8f * cosA, cy2 + drift * 0.8f * sinA)
            orbPaint2.shader?.setLocalMatrix(m2)
            canvas.drawRect(0f, 0f, w, h, orbPaint2)

            m3.setTranslate(cx3 + drift * 0.6f * cosA, cy3 - drift * 0.5f * sinA)
            orbPaint3.shader?.setLocalMatrix(m3)
            canvas.drawRect(0f, 0f, w, h, orbPaint3)
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            startLoop()
        }

        override fun onDetachedFromWindow() {
            stopLoop()
            super.onDetachedFromWindow()
        }

        override fun onVisibilityChanged(changedView: View, visibility: Int) {
            super.onVisibilityChanged(changedView, visibility)
            if (visibility == VISIBLE) startLoop() else stopLoop()
        }

        private fun startLoop() {
            if (animator != null || visibility != VISIBLE) return
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 9000L
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.RESTART
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener {
                    phase = it.animatedValue as Float
                    postInvalidateOnAnimation()
                }
                start()
            }
        }

        private fun stopLoop() {
            animator?.cancel()
            animator = null
        }
    }

    /** Crisp animated toggle pill for GeckoView sidebar controls. */
    class AnimatedSwitch(
        context: Context,
        initialChecked: Boolean = false,
        private val onToggle: (Boolean) -> Unit,
    ) : FrameLayout(context) {
        private val track = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpf(context, 13f)
        }
        private val thumb = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.WHITE)
            }
            elevation = dpf(context, 2f)
        }
        private val trackOff = Color.rgb(203, 213, 225)
        private val trackOn = emerald2
        private val eval = ArgbEvaluator()
        private val wPx = dp(context, 46)
        private val hPx = dp(context, 26)
        private val thumbSize = dp(context, 20)
        private val pad = dp(context, 3)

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
                interpolator = OvershootInterpolator(1.15f)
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

    /** Sliding segmented pill bar matching the reference UI's All / Income / Expense toggle. */
    class AnimatedPillSwitch(
        context: Context,
        private val labels: List<String>,
        initialIndex: Int = 0,
        textSizeSp: Float = 12.5f,
        private val onSelect: (Int) -> Unit,
    ) : FrameLayout(context) {
        private val pillIndicator = View(context)
        private val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        private val buttons = mutableListOf<TextView>()
        var selectedIndex: Int = initialIndex.coerceIn(0, (labels.size - 1).coerceAtLeast(0))
            private set

        init {
            background = rounded(context, cardBg, border, 24, 1)
            setPadding(dp(context, 4), dp(context, 4), dp(context, 4), dp(context, 4))
            pillIndicator.background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(emerald2, emerald),
            ).apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpf(context, 20f)
            }
            addView(pillIndicator, LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(row)

            labels.forEachIndexed { idx, label ->
                val btn = text(context, label, textSizeSp, if (idx == selectedIndex) Color.WHITE else muted, bold = true).apply {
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
                tv.setTextColor(if (i == safe) Color.WHITE else muted)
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
                pillIndicator.animate().translationX(targetX).setDuration(220).setInterpolator(DecelerateInterpolator()).start()
            } else {
                pillIndicator.translationX = targetX
            }
        }
    }

    /** Smooth rounded progress bar matching Screen 3's budget & category progress tracks. */
    class AnimatedProgressBar(
        context: Context,
        private val barColor: Int = emerald2,
        private val trackColor: Int = Color.rgb(233, 238, 245),
        heightDp: Int = 8,
    ) : FrameLayout(context) {
        private val fill = View(context)
        private var fraction = 0f

        init {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, heightDp))
            background = rounded(context, trackColor, Color.TRANSPARENT, heightDp, 0)
            fill.background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(barColor, emerald),
            ).apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpf(context, heightDp.toFloat())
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
                        duration = 420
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

    /** Draws crisp vector-style icons directly on a Bitmap so zero drawable assets are needed. */
    fun vectorIcon(context: Context, kind: IconKind, color: Int, sizeDp: Int = 20): Drawable {
        val px = dp(context, sizeDp).coerceAtLeast(24)
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = px * 0.085f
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
                c.drawCircle(p(12f, 1f), p(6f, 1f), p(1.4f, 1f), fill)
                c.drawCircle(p(12f, 1f), p(12f, 1f), p(1.4f, 1f), fill)
                c.drawCircle(p(12f, 1f), p(18f, 1f), p(1.4f, 1f), fill)
            }
            IconKind.SHARE -> {
                c.drawCircle(p(18f, 1f), p(5.5f, 1f), p(2.4f, 1f), stroke)
                c.drawCircle(p(6f, 1f), p(12f, 1f), p(2.4f, 1f), stroke)
                c.drawCircle(p(18f, 1f), p(18.5f, 1f), p(2.4f, 1f), stroke)
                c.drawLine(p(8.2f, 1f), p(10.8f, 1f), p(15.8f, 1f), p(6.7f, 1f), stroke)
                c.drawLine(p(8.2f, 1f), p(13.2f, 1f), p(15.8f, 1f), p(17.3f, 1f), stroke)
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
        }
        return BitmapDrawable(context.resources, bmp)
    }
}
