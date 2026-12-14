package com.hstech.hsbrowser

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Clean Apple-inspired Sign In, Registration, and Saved Accounts screen on an iOS grouped canvas.
 */
object AuthScreen {

    fun build(
        context: Context,
        initialRegister: Boolean,
        savedAccounts: List<ApiClient.SavedAccount> = emptyList(),
        canCancel: Boolean = false,
        onCancel: (() -> Unit)? = null,
        onSelectSavedAccount: ((ApiClient.SavedAccount) -> Unit)? = null,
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
            setBackgroundColor(UiKit.bgCanvas)
        }
        root.addView(
            UiKit.AmbientBackdropView(context, topBias = true),
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )

        val scroll = ScrollView(context).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
        }

        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(context, 22), dp(context, if (canCancel) 14 else 36), dp(context, 22), dp(context, 28))
        }

        if (canCancel && onCancel != null) {
            val topNav = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            topNav.addView(
                UiKit.text(context, "Cancel", 16f, UiKit.emerald, medium = true).apply {
                    setPadding(dp(context, 4), dp(context, 8), dp(context, 12), dp(context, 8))
                    setOnClickListener { onCancel() }
                },
            )
            column.addView(topNav)
        }

        // App Icon Squircle Emblem
        val appIcon = FrameLayout(context).apply {
            background = UiKit.emeraldHero(context, 18)
            elevation = UiKit.dpf(context, 4f)
            layoutParams = LinearLayout.LayoutParams(dp(context, 68), dp(context, 68)).apply {
                topMargin = dp(context, if (canCancel) 6 else 14)
            }
            addView(
                UiKit.text(context, "HS", 24f, Color.WHITE, bold = true).apply {
                    letterSpacing = -0.02f
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER,
                    )
                },
            )
        }
        column.addView(appIcon)

        val titleTv = UiKit.text(
            context,
            when {
                canCancel -> "Add Account"
                registerMode -> "Create Account"
                else -> "HS Browser"
            },
            28f,
            UiKit.ink,
            bold = true,
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(context, 16), 0, 0)
        }
        val subtitleTv = UiKit.text(
            context,
            if (registerMode) "Sync your desktop profiles cleanly on mobile." else "Sign in with your hbrowser.app account.",
            14.5f,
            UiKit.muted,
        ).apply {
            gravity = Gravity.CENTER
            setLineSpacing(UiKit.dpf(context, 2f), 1f)
            setPadding(dp(context, 12), dp(context, 6), dp(context, 12), 0)
        }
        column.addView(titleTv)
        column.addView(subtitleTv)

        // Optional Quick-Switch Saved Accounts Card
        if (savedAccounts.isNotEmpty() && onSelectSavedAccount != null && !canCancel) {
            column.addView(
                UiKit.text(context, "SAVED ACCOUNTS", 12f, UiKit.muted, medium = true).apply {
                    letterSpacing = 0.04f
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    setPadding(dp(context, 12), dp(context, 22), 0, dp(context, 8))
                },
            )
            val accCard = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = UiKit.groupedCard(context, 16)
                elevation = UiKit.dpf(context, 1f)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            savedAccounts.forEachIndexed { idx, acc ->
                if (idx > 0) accCard.addView(UiKit.insetDividerView(context, 62))
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(context, 14), dp(context, 11), dp(context, 14), dp(context, 11))
                    UiKit.attachPressScale(this)
                    setOnClickListener { onSelectSavedAccount(acc) }
                }
                row.addView(
                    FrameLayout(context).apply {
                        background = UiKit.emeraldHero(context, 18)
                        layoutParams = LinearLayout.LayoutParams(dp(context, 36), dp(context, 36))
                        addView(UiKit.text(context, acc.initial, 14f, Color.WHITE, bold = true).apply {
                            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
                        })
                    },
                )
                row.addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(context, 12), 0, dp(context, 8), 0)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    addView(UiKit.text(context, acc.label, 15f, UiKit.ink, medium = true))
                    if (acc.handle.isNotBlank()) {
                        addView(UiKit.text(context, acc.handle, 12f, UiKit.muted).apply {
                            setPadding(0, dp(context, 2), 0, 0)
                        })
                    }
                })
                row.addView(ImageView(context).apply {
                    setImageDrawable(UiKit.vectorIcon(context, UiKit.IconKind.CHEVRON_RIGHT, UiKit.subtleText, 15))
                })
                accCard.addView(row)
            }
            column.addView(accCard)
        }

        // iOS Segmented Control
        lateinit var emailRow: View
        lateinit var emailDivider: View
        lateinit var actionBtn: android.widget.Button
        lateinit var errorBanner: TextView

        val segSwitch = UiKit.AnimatedPillSwitch(
            context = context,
            labels = listOf("Sign In", "Create Account"),
            initialIndex = if (registerMode) 1 else 0,
            textSizeSp = 13f,
        ) { idx ->
            registerMode = idx == 1
            errorBanner.visibility = View.GONE
            titleTv.text = when {
                canCancel && !registerMode -> "Add Account"
                registerMode -> "Create Account"
                else -> "HS Browser"
            }
            subtitleTv.text = if (registerMode) {
                "Sync your desktop profiles cleanly on mobile."
            } else {
                "Sign in with your hbrowser.app account."
            }
            actionBtn.text = if (registerMode) "Create Account" else "Sign In"
            val emailVis = if (registerMode) View.VISIBLE else View.GONE
            emailDivider.visibility = emailVis
            emailRow.visibility = emailVis
            if (registerMode) UiKit.animateIn(emailRow, 0, 6)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 38)).apply {
                topMargin = dp(context, 22)
                bottomMargin = dp(context, 16)
            }
        }
        column.addView(segSwitch)

        // Clean Inset Grouped White Input Card
        val fieldsCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.groupedCard(context, 16)
            elevation = UiKit.dpf(context, 1f)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        val (userRowWrap, userInput) = buildGroupedRow(
            context = context,
            hint = "Username",
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            withEyeToggle = false,
        )
        val (emailRowWrap, emailInput) = buildGroupedRow(
            context = context,
            hint = "Email address",
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            withEyeToggle = false,
        )
        val (passRowWrap, passInput, eyePair) = buildPasswordGroupedRow(context)
        emailRow = emailRowWrap
        emailDivider = UiKit.insetDividerView(context, 16)

        val initialEmailVis = if (registerMode) View.VISIBLE else View.GONE
        emailDivider.visibility = initialEmailVis
        emailRow.visibility = initialEmailVis

        fieldsCard.addView(userRowWrap)
        fieldsCard.addView(emailDivider)
        fieldsCard.addView(emailRow)
        fieldsCard.addView(UiKit.insetDividerView(context, 16))
        fieldsCard.addView(passRowWrap)
        column.addView(fieldsCard)

        errorBanner = UiKit.text(context, "", 13f, UiKit.rose, medium = true).apply {
            visibility = View.GONE
            gravity = Gravity.CENTER
            background = UiKit.rounded(context, UiKit.roseTint, Color.TRANSPARENT, 12, 0)
            setPadding(dp(context, 14), dp(context, 10), dp(context, 14), dp(context, 10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(context, 14)
            }
        }
        column.addView(errorBanner)

        val spinner = UiKit.spinner(context, 28).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(context, 28), dp(context, 28)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(context, 14)
            }
        }
        column.addView(spinner)

        actionBtn = UiKit.primaryButton(context, if (registerMode) "Create Account" else "Sign In").apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 50)).apply {
                topMargin = dp(context, 18)
            }
        }
        column.addView(actionBtn)

        column.addView(
            View(context).apply {
                layoutParams = LinearLayout.LayoutParams(1, 0, 1f).apply {
                    topMargin = dp(context, 24)
                }
            },
        )

        column.addView(
            UiKit.text(
                context,
                "Cloud profiles and cookies stay read-only on mobile.",
                12f,
                UiKit.muted,
            ).apply {
                gravity = Gravity.CENTER
                setPadding(dp(context, 8), dp(context, 12), dp(context, 8), dp(context, 4))
            },
        )

        eyePair.first.setOnClickListener {
            passwordVisible = !passwordVisible
            val sel = passInput.selectionEnd
            passInput.inputType = if (passwordVisible) {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            } else {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            passInput.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            if (sel >= 0) passInput.setSelection(sel.coerceAtMost(passInput.text.length))
            eyePair.second.setImageDrawable(
                UiKit.vectorIcon(
                    context,
                    UiKit.IconKind.EYE,
                    if (passwordVisible) UiKit.emerald else UiKit.muted,
                    18,
                ),
            )
        }

        passInput.imeOptions = EditorInfo.IME_ACTION_DONE
        passInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                actionBtn.performClick()
                true
            } else false
        }

        actionBtn.setOnClickListener {
            val u = userInput.text.toString().trim()
            val e = emailInput.text.toString().trim()
            val p = passInput.text.toString()
            if (u.isBlank() || p.isBlank() || (registerMode && e.isBlank())) {
                errorBanner.text = "Please fill in all required fields."
                errorBanner.visibility = View.VISIBLE
                return@setOnClickListener
            }
            errorBanner.visibility = View.GONE
            actionBtn.isEnabled = false
            actionBtn.alpha = 0.72f
            actionBtn.text = if (registerMode) "Creating Account..." else "Signing In..."
            spinner.visibility = View.VISIBLE
            onSubmit(
                registerMode,
                u,
                e,
                p,
                { msg ->
                    errorBanner.text = msg
                    errorBanner.visibility = View.VISIBLE
                },
                {
                    actionBtn.isEnabled = true
                    actionBtn.alpha = 1f
                    actionBtn.text = if (registerMode) "Create Account" else "Sign In"
                    spinner.visibility = View.GONE
                },
            )
        }

        scroll.addView(column)
        root.addView(scroll)

        UiKit.animateIn(appIcon, 0, 8)
        UiKit.animateIn(titleTv, 30, 8)
        UiKit.animateIn(fieldsCard, 70, 12)
        UiKit.animateIn(actionBtn, 100, 12)

        return root to (scroll to column)
    }

    private fun buildGroupedRow(
        context: Context,
        hint: String,
        inputType: Int,
        withEyeToggle: Boolean,
    ): Pair<LinearLayout, EditText> {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(context, 52)
            setPadding(dp(context, 16), 0, dp(context, if (withEyeToggle) 6 else 16), 0)
        }
        val edit = EditText(context).apply {
            this.hint = hint
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(UiKit.ink)
            setHintTextColor(UiKit.subtleText)
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            setSingleLine(true)
            this.inputType = inputType
            background = null
            setPadding(0, dp(context, 14), 0, dp(context, 14))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        row.addView(edit)
        return row to edit
    }

    private fun buildPasswordGroupedRow(context: Context): Triple<LinearLayout, EditText, Pair<FrameLayout, ImageView>> {
        val (row, edit) = buildGroupedRow(
            context = context,
            hint = "Password",
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            withEyeToggle = true,
        )
        val eyeIcon = ImageView(context).apply {
            setImageDrawable(UiKit.vectorIcon(context, UiKit.IconKind.EYE, UiKit.muted, 18))
            layoutParams = FrameLayout.LayoutParams(dp(context, 18), dp(context, 18), Gravity.CENTER)
        }
        val eyeBtn = FrameLayout(context).apply {
            isClickable = true
            isFocusable = true
            contentDescription = "Toggle password visibility"
            layoutParams = LinearLayout.LayoutParams(dp(context, 42), dp(context, 42))
            addView(eyeIcon)
        }
        row.addView(eyeBtn)
        return Triple(row, edit, eyeBtn to eyeIcon)
    }

    private fun dp(context: Context, value: Int): Int = UiKit.dp(context, value)
}
