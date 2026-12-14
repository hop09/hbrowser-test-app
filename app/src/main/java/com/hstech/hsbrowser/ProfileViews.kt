package com.hstech.hsbrowser

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/**
 * Reusable card adapters, Profile Details categorized cards, and bottom-sheet modals
 * aligned with the reference layout in HS Browser's emerald theme.
 */
private fun dp(context: Context, value: Int): Int = UiKit.dp(context, value)

class ProfileAdapter(
    private val onSelect: (Profile) -> Unit,
    private val onLaunch: (Profile) -> Unit,
    private val onMore: (Profile) -> Unit,
) : RecyclerView.Adapter<ProfileAdapter.Holder>() {
    private var items: List<Profile> = emptyList()
    private val launchingIds = mutableSetOf<String>()

    fun submit(next: List<Profile>) {
        items = next
        notifyDataSetChanged()
    }

    fun clearLaunchingState() {
        if (launchingIds.isNotEmpty()) {
            launchingIds.clear()
            notifyDataSetChanged()
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val ctx = parent.context
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.glassCard(ctx, 20)
            elevation = dp(ctx, 2).toFloat()
            setPadding(dp(ctx, 14), dp(ctx, 14), dp(ctx, 14), dp(ctx, 14))
            layoutParams = RecyclerView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = dp(ctx, 10)
            }
        }
        return Holder(card)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class Holder(private val card: LinearLayout) : RecyclerView.ViewHolder(card) {
        private val ctx = card.context
        private val iconWrap = FrameLayout(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 44), dp(ctx, 44))
        }
        private val iconView = ImageView(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(dp(ctx, 20), dp(ctx, 20), Gravity.CENTER)
        }
        private val titleText = UiKit.text(ctx, "", 15.5f, UiKit.ink, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        private val sharedBadge = UiKit.badge(ctx, "", UiKit.violet, UiKit.violetTint, 9).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { leftMargin = dp(ctx, 6) }
        }
        private val subMetaText = UiKit.text(ctx, "", 12f, UiKit.muted).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(ctx, 3), 0, 0)
        }
        private val timeText = UiKit.text(ctx, "", 11f, UiKit.subtleText, medium = true).apply {
            maxLines = 1
        }
        private val launchBtn = Button(ctx).apply {
            textSize = 12f
            setTextColor(Color.WHITE)
            background = UiKit.emeraldPill(ctx, 14)
            isAllCaps = false
            stateListAnimator = null
            setPadding(dp(ctx, 12), 0, dp(ctx, 12), 0)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 34)).apply {
                leftMargin = dp(ctx, 8)
            }
            UiKit.attachPressScale(this)
        }
        private val moreBtn = UiKit.iconCircleButton(
            ctx,
            UiKit.IconKind.MORE,
            iconColor = UiKit.muted,
            bgColor = UiKit.cardAlt,
            strokeColor = UiKit.border,
            sizeDp = 34,
            iconDp = 16,
        ) {}
        private val chipsRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(ctx, 10), 0, 0)
        }
        private val chipsScroll = HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            addView(chipsRow)
        }
        private val noteBanner = UiKit.text(ctx, "", 11.5f, UiKit.inkSoft).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(ctx, 10), dp(ctx, 6), dp(ctx, 10), dp(ctx, 6))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(ctx, 8) }
        }

        init {
            iconWrap.addView(iconView)

            val titleLine = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(titleText)
                addView(sharedBadge)
            }
            val metaLine = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(subMetaText.apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(timeText)
            }
            val middle = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(ctx, 12), 0, dp(ctx, 6), 0)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(titleLine)
                addView(metaLine)
            }
            val topRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(iconWrap)
                addView(middle)
                addView(launchBtn)
                addView(moreBtn.apply {
                    (layoutParams as LinearLayout.LayoutParams).leftMargin = dp(ctx, 6)
                })
            }
            card.addView(topRow)
            card.addView(chipsScroll)
            card.addView(noteBanner)
            UiKit.attachPressScale(card)
        }

        fun bind(profile: Profile) {
            val (osKind, fg, bg) = UiKit.osPalette(profile.osName)
            iconWrap.background = UiKit.rounded(ctx, bg, Color.TRANSPARENT, 22, 0)
            iconView.setImageDrawable(UiKit.vectorIcon(ctx, osKind, fg, 20))

            titleText.text = profile.name
            subMetaText.text = "${profile.osName} • ${profile.browserName} • ${profile.screenLabel}"
            timeText.text = profile.timeLabel

            when {
                profile.isSharedByOther -> {
                    sharedBadge.visibility = View.VISIBLE
                    sharedBadge.text = if (profile.isReadOnly) "From ${profile.sharedBy} • Read" else "From ${profile.sharedBy}"
                    sharedBadge.setTextColor(UiKit.violet)
                    sharedBadge.background = UiKit.rounded(ctx, UiKit.violetTint, Color.TRANSPARENT, 9, 0)
                }
                profile.isSharedWithOthers -> {
                    sharedBadge.visibility = View.VISIBLE
                    sharedBadge.text = "Shared (${profile.sharedWith.size})"
                    sharedBadge.setTextColor(UiKit.sky)
                    sharedBadge.background = UiKit.rounded(ctx, UiKit.skyTint, Color.TRANSPARENT, 9, 0)
                }
                else -> sharedBadge.visibility = View.GONE
            }

            val isLaunching = launchingIds.contains(profile.id)
            launchBtn.isEnabled = !isLaunching
            launchBtn.text = if (isLaunching) "Opening..." else "Open"
            launchBtn.setOnClickListener {
                launchingIds += profile.id
                launchBtn.isEnabled = false
                launchBtn.text = "Opening..."
                onLaunch(profile)
            }
            moreBtn.setOnClickListener { onMore(profile) }
            card.setOnClickListener { onSelect(profile) }

            chipsRow.removeAllViews()
            val routeFg = if (profile.isProxied) UiKit.emerald else UiKit.slate
            val routeBg = if (profile.isProxied) UiKit.emeraldTint else UiKit.slateTint
            val routeChipText = if (profile.hasProxyAuth) "🔒 ${profile.routeLabel}" else profile.routeLabel
            addChip(routeChipText, routeFg, routeBg)
            addChip(profile.tzLabel, UiKit.sky, UiKit.skyTint)
            addChip("RTC: ${profile.rtcLabel}", UiKit.amber, UiKit.amberTint)
            for (tag in profile.tags.take(3)) {
                addChip("#$tag", UiKit.inkSoft, UiKit.cardAlt)
            }

            if (profile.notes.isNotBlank()) {
                val (noteBg, noteText, noteStroke) = UiKit.noteColors(profile.noteColor)
                noteBanner.visibility = View.VISIBLE
                noteBanner.text = profile.notes
                noteBanner.setTextColor(noteText)
                noteBanner.background = UiKit.rounded(ctx, noteBg, noteStroke, 10, 1)
            } else {
                noteBanner.visibility = View.GONE
            }
        }

        private fun addChip(label: String, fg: Int, bg: Int) {
            chipsRow.addView(UiKit.badge(ctx, label, fg, bg, 10).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { rightMargin = dp(ctx, 6) }
            })
        }
    }
}

object ProfileSheets {

    fun buildDetailsView(
        context: Context,
        profile: Profile,
        onLaunch: (Profile) -> Unit,
        onShare: (Profile) -> Unit,
        onRevokeShare: (Profile, String) -> Unit,
        onDelete: (Profile) -> Unit,
    ): LinearLayout {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 16), dp(context, 4), dp(context, 16), dp(context, 24))
        }

        // Top Budget-style Readiness & Action Summary Card (matches Reference Screen 3 top card)
        val (activeCount, totalCount) = profile.readinessScore()
        val summaryCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.glassCard(context, 22)
            elevation = dp(context, 3).toFloat()
            setPadding(dp(context, 18), dp(context, 18), dp(context, 18), dp(context, 18))
        }

        val topMeta = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topMeta.addView(UiKit.text(context, "Profile Readiness", 12.5f, UiKit.muted, medium = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        val permLabel = when {
            profile.isReadOnly -> "Read Only"
            profile.isSharedByOther -> "Read & Write"
            else -> "Owner"
        }
        topMeta.addView(UiKit.badge(
            context,
            permLabel,
            if (profile.isReadOnly) UiKit.violet else UiKit.emerald,
            if (profile.isReadOnly) UiKit.violetTint else UiKit.emeraldTint,
        ))
        summaryCard.addView(topMeta)

        val heroRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(context, 10), 0, dp(context, 12))
        }
        heroRow.addView(UiKit.text(context, profile.name, 22f, UiKit.ink, bold = true).apply {
            maxLines = 2
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        heroRow.addView(UiKit.text(context, "$activeCount / $totalCount active", 14f, UiKit.emerald, bold = true))
        summaryCard.addView(heroRow)

        val progressBar = UiKit.AnimatedProgressBar(context, heightDp = 9)
        summaryCard.addView(progressBar)
        progressBar.setProgress(activeCount.toFloat() / totalCount.toFloat(), animate = true)

        summaryCard.addView(
            UiKit.text(
                context,
                "${profile.routeLabel}  •  ${profile.osName}  •  ${profile.timeLabel}",
                12f,
                UiKit.muted,
            ).apply { setPadding(0, dp(context, 10), 0, 0) },
        )

        if (profile.usesUnsupportedSocksAuth) {
            summaryCard.addView(
                UiKit.text(
                    context,
                    "Warning: Authenticated ${profile.proxyType.uppercase()} proxy is not supported on mobile yet; HTTP/HTTPS auth or open proxies are recommended.",
                    11.5f,
                    UiKit.amber,
                    medium = true,
                ).apply {
                    background = UiKit.rounded(context, UiKit.amberTint, Color.TRANSPARENT, 12, 0)
                    setPadding(dp(context, 10), dp(context, 8), dp(context, 10), dp(context, 8))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = dp(context, 10) }
                },
            )
        }

        val actionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(context, 14), 0, 0)
        }
        val launchBtn = UiKit.primaryButton(context, "Launch Profile").apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(context, 44), 1.4f)
            setOnClickListener { onLaunch(profile) }
        }
        actionRow.addView(launchBtn)
        if (!profile.isReadOnly) {
            val shareBtn = UiKit.softButton(context, "Share", UiKit.emerald, UiKit.emeraldTint).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(context, 44), 0.9f).apply { leftMargin = dp(context, 8) }
                setOnClickListener { onShare(profile) }
            }
            val delBtn = UiKit.softButton(context, "Delete", UiKit.rose, UiKit.roseTint).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(context, 44), 0.9f).apply { leftMargin = dp(context, 8) }
                setOnClickListener { onDelete(profile) }
            }
            actionRow.addView(shareBtn)
            actionRow.addView(delBtn)
        }
        summaryCard.addView(actionRow)
        root.addView(summaryCard)

        // Categories Header (matches Reference Screen 3)
        root.addView(
            UiKit.text(context, "Profile Configuration", 16f, UiKit.ink, bold = true).apply {
                setPadding(dp(context, 4), dp(context, 18), 0, dp(context, 10))
            },
        )

        val categoriesCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.glassCard(context, 22)
            elevation = dp(context, 2).toFloat()
            setPadding(dp(context, 14), dp(context, 8), dp(context, 14), dp(context, 8))
        }

        val (osKind, osFg, osBg) = UiKit.osPalette(profile.osName)
        val sections = listOf(
            CategorySection(
                title = "Identity & Notes",
                summary = if (profile.tags.isEmpty()) profile.startUrl else "${profile.tags.joinToString(", ")} • ${profile.startUrl}",
                badge = if (profile.tags.isEmpty()) "No tags" else "${profile.tags.size} tags",
                icon = UiKit.IconKind.PROFILES,
                fg = UiKit.emerald,
                bg = UiKit.emeraldTint,
                barFraction = if (profile.startUrl.isNotBlank()) 1f else 0.5f,
                rows = listOf(
                    "Start URL" to profile.startUrl,
                    "Tags" to profile.tags.joinToString(", ").ifBlank { "None" },
                    "Notes" to profile.notes.ifBlank { "—" },
                    "Last Used" to (profile.lastUsed.ifBlank { "Never" }),
                    "Updated" to (profile.updatedAt.ifBlank { "—" }),
                    "Profile ID" to profile.id,
                ),
            ),
            CategorySection(
                title = "Proxy & Network",
                summary = profile.routeLabel,
                badge = if (profile.isProxied) (if (profile.hasProxyAuth) "Auth" else "Open") else "Direct",
                icon = UiKit.IconKind.GLOBE,
                fg = UiKit.amber,
                bg = UiKit.amberTint,
                barFraction = if (profile.isProxied) 1f else 0.35f,
                rows = listOf(
                    "Enabled" to if (profile.isProxied) "Yes" else "No (Direct)",
                    "Protocol" to profile.proxyType.uppercase(),
                    "Endpoint" to if (profile.isProxied) "${profile.proxyHost}:${profile.proxyPort}" else "—",
                    "Authentication" to if (profile.hasProxyAuth) "Username & password set" else "None",
                ),
            ),
            CategorySection(
                title = "Browser & Display",
                summary = "${profile.osName} • ${profile.browserName} • ${profile.screenLabel}",
                badge = profile.screenLabel,
                icon = osKind,
                fg = osFg,
                bg = osBg,
                barFraction = 0.85f,
                rows = listOf(
                    "OS / Platform" to "${profile.osName} (${profile.platform.ifBlank { "Auto" }})",
                    "Browser" to profile.browserName,
                    "Screen" to "${profile.screenLabel} (${profile.pixelRatio}x DPR)",
                    "Vendor" to profile.vendor,
                    "User Agent" to profile.userAgent,
                ),
            ),
            CategorySection(
                title = "Region & Auto-IP",
                summary = "${profile.language} • ${profile.tzLabel}",
                badge = if (profile.timezoneMode == "auto" || profile.languagesMode == "auto" || profile.geolocationMode == "auto") "Auto IP" else "Manual",
                icon = UiKit.IconKind.CLOCK,
                fg = UiKit.violet,
                bg = UiKit.violetTint,
                barFraction = 0.9f,
                rows = listOf(
                    "Language (${profile.languagesMode})" to profile.languages.joinToString(", "),
                    "Timezone (${profile.timezoneMode})" to profile.tzLabel,
                    "Geolocation (${profile.geolocationMode})" to profile.geoLabel,
                    "Geo Accuracy" to "${profile.geoAccuracy} m",
                ),
            ),
            CategorySection(
                title = "Privacy & Hardware",
                summary = "RTC: ${profile.rtcLabel} • ${profile.cpuCores}c / ${profile.deviceMemory}GB",
                badge = "${profile.cpuCores}C/${profile.deviceMemory}G",
                icon = UiKit.IconKind.SHIELD,
                fg = UiKit.rose,
                bg = UiKit.roseTint,
                barFraction = if (profile.canvasNoise && profile.audioNoise) 1f else 0.6f,
                rows = listOf(
                    "WebRTC" to "${profile.rtcLabel} (${profile.effectiveWebRtc})",
                    "Canvas" to "${profile.canvasMode} (enabled=${profile.canvasEnabled})",
                    "Audio" to "${profile.audioMode} (enabled=${profile.audioEnabled})",
                    "ClientRects / Fonts" to "${profile.clientRectsMode} / ${profile.fontsMode}",
                    "WebGL" to (listOf(profile.webglVendor, profile.webglRenderer).filter { it.isNotBlank() }.joinToString(" • ").ifBlank { profile.webglMetaMode }),
                    "Hardware" to "${profile.cpuCores} CPU cores, ${profile.deviceMemory} GB RAM",
                    "Do Not Track" to profile.doNotTrack.ifBlank { "Default" },
                ),
            ),
        )

        sections.forEachIndexed { idx, section ->
            if (idx > 0) categoriesCard.addView(UiKit.dividerView(context, 4))
            categoriesCard.addView(buildExpandableCategoryRow(context, section, initiallyOpen = idx == 1))
        }

        // Sharing & Storage Section with interactive Revoke Share buttons
        categoriesCard.addView(UiKit.dividerView(context, 4))
        categoriesCard.addView(buildSharingAndStorageSection(context, profile, onShare, onRevokeShare))

        root.addView(categoriesCard)
        return root
    }

    private data class CategorySection(
        val title: String,
        val summary: String,
        val badge: String,
        val icon: UiKit.IconKind,
        val fg: Int,
        val bg: Int,
        val barFraction: Float,
        val rows: List<Pair<String, String>>,
    )

    private fun buildExpandableCategoryRow(context: Context, section: CategorySection, initiallyOpen: Boolean = false): LinearLayout {
        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 2), dp(context, 10), dp(context, 2), dp(context, 10))
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(UiKit.pastelBadgeIcon(context, section.icon, section.fg, section.bg, boxDp = 42, iconDp = 19, circle = true))

        val mid = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 12), 0, dp(context, 8), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val titleLine = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleLine.addView(UiKit.text(context, section.title, 14.5f, UiKit.ink, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        titleLine.addView(UiKit.badge(context, section.badge, section.fg, section.bg, 9))
        mid.addView(titleLine)
        mid.addView(UiKit.text(context, section.summary, 11.5f, UiKit.muted).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(context, 3), 0, dp(context, 6))
        })
        val bar = UiKit.AnimatedProgressBar(context, barColor = section.fg, heightDp = 5)
        mid.addView(bar)
        bar.setProgress(section.barFraction, animate = false)
        header.addView(mid)

        val detailsBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (initiallyOpen) View.VISIBLE else View.GONE
            background = UiKit.rounded(context, UiKit.cardAlt, UiKit.border, 14, 1)
            setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(context, 10)
            }
        }
        section.rows.forEachIndexed { rIdx, (k, v) ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                if (rIdx > 0) setPadding(0, dp(context, 6), 0, 0)
            }
            row.addView(UiKit.text(context, k, 10.5f, UiKit.muted, bold = true))
            row.addView(UiKit.text(context, v, 12.5f, UiKit.ink).apply {
                setTextIsSelectable(true)
                setPadding(0, dp(context, 2), 0, 0)
            })
            detailsBox.addView(row)
        }

        header.setOnClickListener {
            detailsBox.visibility = if (detailsBox.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            if (detailsBox.visibility == View.VISIBLE) UiKit.animateIn(detailsBox, 0, 6)
        }
        wrapper.addView(header)
        wrapper.addView(detailsBox)
        return wrapper
    }

    private fun buildSharingAndStorageSection(
        context: Context,
        profile: Profile,
        onShare: (Profile) -> Unit,
        onRevokeShare: (Profile, String) -> Unit,
    ): LinearLayout {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 2), dp(context, 10), dp(context, 2), dp(context, 10))
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(UiKit.pastelBadgeIcon(context, UiKit.IconKind.SHARE, UiKit.slate, UiKit.slateTint, 42, 18, true))
        header.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 12), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(UiKit.text(context, "Sharing & Storage", 14.5f, UiKit.ink, bold = true))
            val shareDesc = when {
                profile.isSharedByOther -> "Shared by ${profile.sharedBy} (${profile.permission})"
                profile.isSharedWithOthers -> "Shared with ${profile.sharedWith.size} user(s)"
                else -> "Private profile • DevTools=${profile.allowDevTools}"
            }
            addView(UiKit.text(context, shareDesc, 11.5f, UiKit.muted).apply { setPadding(0, dp(context, 2), 0, 0) })
        })
        if (!profile.isReadOnly) {
            header.addView(UiKit.softButton(context, "+ Share", UiKit.emerald, UiKit.emeraldTint).apply {
                minHeight = dp(context, 34)
                setPadding(dp(context, 12), 0, dp(context, 12), 0)
                setOnClickListener { onShare(profile) }
            })
        }
        box.addView(header)

        if (profile.sharedWith.isNotEmpty()) {
            val listBox = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = UiKit.rounded(context, UiKit.cardAlt, UiKit.border, 14, 1)
                setPadding(dp(context, 12), dp(context, 8), dp(context, 12), dp(context, 8))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(context, 10)
                }
            }
            for (entry in profile.sharedWith) {
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(context, 4), 0, dp(context, 4))
                }
                row.addView(UiKit.text(context, "${entry.username} (${entry.permission})", 12.5f, UiKit.ink, medium = true).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                if (!profile.isReadOnly) {
                    row.addView(UiKit.badge(context, "Revoke", UiKit.rose, UiKit.roseTint, 10).apply {
                        setOnClickListener { onRevokeShare(profile, entry.username) }
                    })
                }
                listBox.addView(row)
            }
            box.addView(listBox)
        }

        box.addView(
            UiKit.text(
                context,
                "Storage: Passwords=${profile.savePasswords} • Tabs=${profile.saveTabs} • History=${profile.saveHistory} • DevTools=${profile.allowDevTools}",
                11.5f,
                UiKit.muted,
            ).apply { setPadding(dp(context, 4), dp(context, 8), 0, 0) },
        )
        return box
    }

    fun showActionsSheet(
        context: Context,
        profile: Profile,
        onDetails: () -> Unit,
        onLaunch: () -> Unit,
        onShare: () -> Unit,
        onDelete: () -> Unit,
    ) {
        val (dialog, container) = createBottomSheet(context, profile.name, profile.routeLabel)
        fun addRow(label: String, icon: UiKit.IconKind, fg: Int, bg: Int, action: () -> Unit) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(context, 6), dp(context, 10), dp(context, 6), dp(context, 10))
                setOnClickListener {
                    dialog.dismiss()
                    action()
                }
            }
            row.addView(UiKit.pastelBadgeIcon(context, icon, fg, bg, 38, 18, true))
            row.addView(UiKit.text(context, label, 14.5f, if (fg == UiKit.rose) UiKit.rose else UiKit.ink, medium = true).apply {
                setPadding(dp(context, 12), 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(ImageView(context).apply {
                setImageDrawable(UiKit.vectorIcon(context, UiKit.IconKind.CHEVRON_RIGHT, UiKit.subtleText, 16))
            })
            UiKit.attachPressScale(row)
            container.addView(row)
        }

        addRow("Launch on this phone", UiKit.IconKind.LAUNCH, UiKit.emerald, UiKit.emeraldTint, onLaunch)
        container.addView(UiKit.dividerView(context))
        addRow("Inspect full profile details", UiKit.IconKind.DETAILS, UiKit.sky, UiKit.skyTint, onDetails)
        if (!profile.isReadOnly) {
            container.addView(UiKit.dividerView(context))
            addRow("Share / Manage access", UiKit.IconKind.SHARE, UiKit.violet, UiKit.violetTint, onShare)
            container.addView(UiKit.dividerView(context))
            addRow("Delete profile from cloud", UiKit.IconKind.DELETE, UiKit.rose, UiKit.roseTint, onDelete)
        }
        dialog.show()
    }

    fun showShareSheet(
        context: Context,
        profile: Profile,
        onShareSubmit: (username: String, permission: String, onDone: (String?) -> Unit) -> Unit,
        onRevoke: (username: String, onDone: (String?) -> Unit) -> Unit,
    ) {
        val (dialog, container) = createBottomSheet(context, "Share ${profile.name}", "Grant read or write access to another HS Browser user")
        val input = UiKit.input(context, "Username or email")
        container.addView(input)

        var selectedPerm = "read"
        val permSwitch = UiKit.AnimatedPillSwitch(context, listOf("Read Only", "Read & Write"), 0) { idx ->
            selectedPerm = if (idx == 1) "write" else "read"
        }.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 44)).apply {
                topMargin = dp(context, 12)
            }
        }
        container.addView(permSwitch)

        val errText = UiKit.text(context, "", 12f, UiKit.rose).apply {
            visibility = View.GONE
            setPadding(0, dp(context, 8), 0, 0)
        }
        container.addView(errText)

        if (profile.sharedWith.isNotEmpty()) {
            container.addView(UiKit.text(context, "Shared with", 12f, UiKit.muted, bold = true).apply {
                setPadding(0, dp(context, 14), 0, dp(context, 6))
            })
            val listWrap = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            for (entry in profile.sharedWith) {
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = UiKit.rounded(context, UiKit.cardAlt, UiKit.border, 12, 1)
                    setPadding(dp(context, 12), dp(context, 8), dp(context, 10), dp(context, 8))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = dp(context, 6)
                    }
                }
                row.addView(UiKit.text(context, "${entry.username} • ${entry.permission}", 13f, UiKit.ink, medium = true).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                val revoke = UiKit.badge(context, "Revoke", UiKit.rose, UiKit.roseTint, 10)
                revoke.setOnClickListener {
                    revoke.isEnabled = false
                    revoke.text = "..."
                    onRevoke(entry.username) { err ->
                        if (err == null) {
                            dialog.dismiss()
                        } else {
                            revoke.isEnabled = true
                            revoke.text = "Revoke"
                            errText.text = err
                            errText.visibility = View.VISIBLE
                        }
                    }
                }
                row.addView(revoke)
                listWrap.addView(row)
            }
            container.addView(listWrap)
        }

        val submitBtn = UiKit.primaryButton(context, "Share Profile").apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 48)).apply {
                topMargin = dp(context, 14)
            }
        }
        submitBtn.setOnClickListener {
            val target = input.text.toString().trim()
            if (target.isBlank()) {
                errText.text = "Enter a username or email."
                errText.visibility = View.VISIBLE
                return@setOnClickListener
            }
            errText.visibility = View.GONE
            submitBtn.isEnabled = false
            submitBtn.text = "Sharing..."
            onShareSubmit(target, selectedPerm) { err ->
                if (err == null) {
                    dialog.dismiss()
                } else {
                    submitBtn.isEnabled = true
                    submitBtn.text = "Share Profile"
                    errText.text = err
                    errText.visibility = View.VISIBLE
                }
            }
        }
        container.addView(submitBtn)
        dialog.show()
    }

    fun showDeleteSheet(
        context: Context,
        profile: Profile,
        onConfirm: (onDone: (String?) -> Unit) -> Unit,
    ) {
        val (dialog, container) = createBottomSheet(
            context,
            "Delete ${profile.name}?",
            "This permanently removes the profile from your HS Browser cloud account.",
        )
        val errText = UiKit.text(context, "", 12f, UiKit.rose).apply {
            visibility = View.GONE
            setPadding(0, dp(context, 8), 0, 0)
        }
        container.addView(errText)

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(context, 14), 0, 0)
        }
        val cancel = UiKit.softButton(context, "Cancel").apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(context, 46), 1f)
            setOnClickListener { dialog.dismiss() }
        }
        val confirm = UiKit.softButton(context, "Delete", Color.WHITE, UiKit.rose).apply {
            background = UiKit.rounded(context, UiKit.rose, Color.TRANSPARENT, 14, 0)
            layoutParams = LinearLayout.LayoutParams(0, dp(context, 46), 1f).apply { leftMargin = dp(context, 10) }
        }
        confirm.setOnClickListener {
            confirm.isEnabled = false
            confirm.text = "Deleting..."
            onConfirm { err ->
                if (err == null) {
                    dialog.dismiss()
                } else {
                    confirm.isEnabled = true
                    confirm.text = "Delete"
                    errText.text = err
                    errText.visibility = View.VISIBLE
                }
            }
        }
        row.addView(cancel)
        row.addView(confirm)
        container.addView(row)
        dialog.show()
    }

    fun showTagFilterSheet(
        context: Context,
        tags: List<Pair<String, Int>>,
        activeTag: String?,
        onPick: (String?) -> Unit,
    ) {
        val (dialog, container) = createBottomSheet(context, "Filter by Tag", "Match PC folder tabs")
        fun addTagRow(label: String, countText: String, selected: Boolean, tagValue: String?) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = UiKit.rounded(
                    context,
                    if (selected) UiKit.emeraldTint else UiKit.cardAlt,
                    if (selected) UiKit.emeraldBorder else UiKit.border,
                    14,
                    1,
                )
                setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(context, 8)
                }
                setOnClickListener {
                    dialog.dismiss()
                    onPick(tagValue)
                }
            }
            row.addView(UiKit.text(context, label, 14f, if (selected) UiKit.emeraldDeep else UiKit.ink, bold = selected).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(UiKit.badge(context, countText, UiKit.emerald, UiKit.emeraldTint))
            container.addView(row)
        }
        addTagRow("All Profiles", "${tags.sumOf { it.second }}", activeTag == null, null)
        for ((tag, count) in tags) {
            addTagRow("#$tag", "$count", activeTag == tag, tag)
        }
        dialog.show()
    }

    private fun createBottomSheet(context: Context, title: String, subtitle: String): Pair<Dialog, LinearLayout> {
        val dialog = Dialog(context).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
        }
        val sheet = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.rounded(context, UiKit.cardBg, UiKit.border, 24, 1)
            setPadding(dp(context, 20), dp(context, 14), dp(context, 20), dp(context, 22))
        }
        sheet.addView(View(context).apply {
            background = UiKit.rounded(context, UiKit.border, Color.TRANSPARENT, 3, 0)
            layoutParams = LinearLayout.LayoutParams(dp(context, 42), dp(context, 4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(context, 14)
            }
        })
        sheet.addView(UiKit.text(context, title, 18f, UiKit.ink, bold = true))
        sheet.addView(UiKit.text(context, subtitle, 12.5f, UiKit.muted).apply {
            setPadding(0, dp(context, 4), 0, dp(context, 14))
        })
        dialog.setContentView(sheet)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
            attributes = attributes.apply {
                dimAmount = 0.45f
            }
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        UiKit.animateIn(sheet, 0, 26)
        return dialog to sheet
    }

    private fun dp(context: Context, value: Int): Int = UiKit.dp(context, value)
}
