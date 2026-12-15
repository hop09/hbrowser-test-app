package com.hstech.hsbrowser

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.text.InputType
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
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/**
 * Apple HIG-inspired profile list adapter, iOS Settings-style Details inspector,
 * sorting options, and cloud profile sheets for HS Browser.
 */
private fun dp(context: Context, value: Int): Int = UiKit.dp(context, value)

enum class ProfileSort(val key: String, val label: String, val shortLabel: String) {
    LAST_USED_DESC("last_used_desc", "Last Used (Newest)", "Last Used"),
    UPDATED_DESC("updated_desc", "Recently Updated", "Updated"),
    CREATED_DESC("created_desc", "Date Created (Newest)", "Newest"),
    CREATED_ASC("created_asc", "Date Created (Oldest)", "Oldest"),
    NAME_ASC("name_asc", "Name (A to Z)", "Name A–Z"),
    NAME_DESC("name_desc", "Name (Z to A)", "Name Z–A"),
    ROUTE_PROXIED_FIRST("proxied_first", "Proxied First", "Proxied"),
    ROUTE_DIRECT_FIRST("direct_first", "Direct First", "Direct"),
    OS_ASC("os_asc", "Operating System", "OS");

    companion object {
        fun fromKey(key: String?): ProfileSort = entries.firstOrNull { it.key == key } ?: LAST_USED_DESC

        fun sort(list: List<Profile>, mode: ProfileSort): List<Profile> {
            return when (mode) {
                LAST_USED_DESC -> list.sortedWith(
                    compareByDescending<Profile> {
                        ProfileParser.parseIsoUtc(it.lastUsed) ?: 0L
                    }.thenByDescending { ProfileParser.parseIsoUtc(it.updatedAt) ?: 0L },
                )
                UPDATED_DESC -> list.sortedByDescending {
                    ProfileParser.parseIsoUtc(it.updatedAt.ifBlank { it.createdAt }) ?: 0L
                }
                CREATED_DESC -> list.sortedByDescending {
                    ProfileParser.parseIsoUtc(it.createdAt.ifBlank { it.updatedAt }) ?: 0L
                }
                CREATED_ASC -> list.sortedBy {
                    ProfileParser.parseIsoUtc(it.createdAt.ifBlank { it.updatedAt }) ?: Long.MAX_VALUE
                }
                NAME_ASC -> list.sortedBy { it.name.lowercase(java.util.Locale.US) }
                NAME_DESC -> list.sortedByDescending { it.name.lowercase(java.util.Locale.US) }
                ROUTE_PROXIED_FIRST -> list.sortedWith(
                    compareByDescending<Profile> { it.isProxied }.thenBy { it.name.lowercase(java.util.Locale.US) },
                )
                ROUTE_DIRECT_FIRST -> list.sortedWith(
                    compareBy<Profile> { it.isProxied }.thenBy { it.name.lowercase(java.util.Locale.US) },
                )
                OS_ASC -> list.sortedWith(
                    compareBy<Profile> { it.osName.lowercase(java.util.Locale.US) }.thenBy { it.name.lowercase(java.util.Locale.US) },
                )
            }
        }
    }
}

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
            background = UiKit.groupedCard(ctx, 16)
            elevation = UiKit.dpf(ctx, 1f)
            setPadding(dp(ctx, 14), dp(ctx, 14), dp(ctx, 14), dp(ctx, 13))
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
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 42), dp(ctx, 42))
        }
        private val iconView = ImageView(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(dp(ctx, 19), dp(ctx, 19), Gravity.CENTER)
        }
        private val titleText = UiKit.text(ctx, "", 16f, UiKit.ink, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        private val sharedBadge = UiKit.badge(ctx, "", UiKit.violet, UiKit.violetTint, 100).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { leftMargin = dp(ctx, 6) }
        }
        private val subMetaText = UiKit.text(ctx, "", 12.5f, UiKit.muted).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(ctx, 3), 0, 0)
        }
        private val launchBtn = Button(ctx).apply {
            textSize = 13f
            setTextColor(UiKit.emerald)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            background = UiKit.rounded(ctx, UiKit.emeraldTint, Color.TRANSPARENT, 100, 0)
            isAllCaps = false
            stateListAnimator = null
            setPadding(dp(ctx, 16), 0, dp(ctx, 16), 0)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 32)).apply {
                leftMargin = dp(ctx, 8)
            }
            UiKit.attachPressScale(this)
        }
        private val moreBtn = UiKit.iconCircleButton(
            ctx,
            UiKit.IconKind.MORE,
            iconColor = UiKit.muted,
            bgColor = UiKit.fieldFill,
            strokeColor = Color.TRANSPARENT,
            sizeDp = 32,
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
        private val noteBanner = UiKit.text(ctx, "", 12f, UiKit.inkSoft).apply {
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
            val middle = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(ctx, 12), 0, dp(ctx, 6), 0)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(titleLine)
                addView(subMetaText)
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
            iconWrap.background = UiKit.rounded(ctx, bg, Color.TRANSPARENT, 12, 0)
            iconView.setImageDrawable(UiKit.vectorIcon(ctx, osKind, fg, 20))

            titleText.text = profile.name
            subMetaText.text = "${profile.osName} • ${profile.browserName} • ${profile.timeLabel}"

            when {
                profile.isSharedByOther -> {
                    sharedBadge.visibility = View.VISIBLE
                    sharedBadge.text = if (profile.isReadOnly) "Shared • Read" else "From ${profile.sharedBy}"
                    sharedBadge.setTextColor(UiKit.violet)
                    sharedBadge.background = UiKit.rounded(ctx, UiKit.violetTint, Color.TRANSPARENT, 100, 0)
                }
                profile.isSharedWithOthers -> {
                    sharedBadge.visibility = View.VISIBLE
                    sharedBadge.text = "Shared (${profile.sharedWith.size})"
                    sharedBadge.setTextColor(UiKit.sky)
                    sharedBadge.background = UiKit.rounded(ctx, UiKit.skyTint, Color.TRANSPARENT, 100, 0)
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
            val routeFg = if (profile.isProxied) UiKit.emerald else UiKit.inkSoft
            val routeBg = if (profile.isProxied) UiKit.emeraldTint else UiKit.fieldFill
            addChip(profile.routeLabel, routeFg, routeBg)
            addChip(profile.tzLabel, UiKit.inkSoft, UiKit.fieldFill)
            addChip("RTC ${profile.rtcLabel}", UiKit.inkSoft, UiKit.fieldFill)
            for (tag in profile.tags.take(3)) {
                addChip("#$tag", UiKit.sky, UiKit.skyTint)
            }

            if (profile.notes.isNotBlank()) {
                val (noteBg, noteText, _) = UiKit.noteColors(profile.noteColor)
                noteBanner.visibility = View.VISIBLE
                noteBanner.text = profile.notes
                noteBanner.setTextColor(noteText)
                noteBanner.background = UiKit.rounded(ctx, noteBg, Color.TRANSPARENT, 10, 0)
            } else {
                noteBanner.visibility = View.GONE
            }
        }

        private fun addChip(label: String, fg: Int, bg: Int) {
            chipsRow.addView(UiKit.badge(ctx, label, fg, bg, 100).apply {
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
            setPadding(dp(context, 16), dp(context, 6), dp(context, 16), dp(context, 28))
        }

        val (activeCount, totalCount) = profile.readinessScore()
        val (osKind, osFg, osBg) = UiKit.osPalette(profile.osName)

        // Header Card (clean Apple Profile card)
        val summaryCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.groupedCard(context, 16)
            elevation = UiKit.dpf(context, 1f)
            setPadding(dp(context, 16), dp(context, 16), dp(context, 16), dp(context, 16))
        }

        val headRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        headRow.addView(UiKit.pastelBadgeIcon(context, osKind, osFg, osBg, 46, 22, circle = false))
        headRow.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 12), 0, dp(context, 8), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(UiKit.text(context, profile.name, 20f, UiKit.ink, bold = true).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            })
            addView(
                UiKit.text(
                    context,
                    "${profile.routeLabel} • ${profile.osName} • ${profile.timeLabel}",
                    12.5f,
                    UiKit.muted,
                ).apply {
                    setPadding(0, dp(context, 3), 0, 0)
                },
            )
        })
        val permLabel = when {
            profile.isReadOnly -> "Read Only"
            profile.isSharedByOther -> "Read & Write"
            else -> "Owner"
        }
        headRow.addView(
            UiKit.badge(
                context,
                permLabel,
                if (profile.isReadOnly) UiKit.violet else UiKit.emerald,
                if (profile.isReadOnly) UiKit.violetTint else UiKit.emeraldTint,
            ),
        )
        summaryCard.addView(headRow)

        val readinessRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(context, 14), 0, dp(context, 6))
        }
        readinessRow.addView(UiKit.text(context, "Protection Modules", 12.5f, UiKit.muted, medium = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        readinessRow.addView(UiKit.text(context, "$activeCount of $totalCount active", 12.5f, UiKit.emerald, bold = true))
        summaryCard.addView(readinessRow)

        val progressBar = UiKit.AnimatedProgressBar(context, heightDp = 5)
        summaryCard.addView(progressBar)
        progressBar.setProgress(activeCount.toFloat() / totalCount.toFloat(), animate = true)

        if (profile.usesUnsupportedSocksAuth) {
            summaryCard.addView(
                UiKit.text(
                    context,
                    "Note: Authenticated ${profile.proxyType.uppercase()} proxy is not supported on mobile yet; HTTP/HTTPS auth or open proxies are recommended.",
                    12f,
                    UiKit.amber,
                    medium = true,
                ).apply {
                    background = UiKit.rounded(context, UiKit.amberTint, Color.TRANSPARENT, 10, 0)
                    setPadding(dp(context, 12), dp(context, 9), dp(context, 12), dp(context, 9))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = dp(context, 12) }
                },
            )
        }

        val actionRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(context, 14), 0, 0)
        }
        val launchBtn = UiKit.primaryButton(context, "Launch Profile").apply {
            minHeight = dp(context, 44)
            layoutParams = LinearLayout.LayoutParams(0, dp(context, 44), 1.4f)
            setOnClickListener { onLaunch(profile) }
        }
        actionRow.addView(launchBtn)
        if (!profile.isReadOnly) {
            val shareBtn = UiKit.softButton(context, "Share", UiKit.emerald, UiKit.emeraldTint).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(context, 44), 0.85f).apply { leftMargin = dp(context, 8) }
                setOnClickListener { onShare(profile) }
            }
            val delBtn = UiKit.softButton(context, "Delete", UiKit.rose, UiKit.roseTint).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(context, 44), 0.85f).apply { leftMargin = dp(context, 8) }
                setOnClickListener { onDelete(profile) }
            }
            actionRow.addView(shareBtn)
            actionRow.addView(delBtn)
        }
        summaryCard.addView(actionRow)
        root.addView(summaryCard)

        // iOS Settings-style Uppercase Grouped Section Header
        root.addView(
            UiKit.text(context, "CONFIGURATION", 12f, UiKit.muted, medium = true).apply {
                letterSpacing = 0.04f
                setPadding(dp(context, 14), dp(context, 20), 0, dp(context, 8))
            },
        )

        val categoriesCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.groupedCard(context, 16)
            elevation = UiKit.dpf(context, 1f)
        }

        val sections = listOf(
            CategorySection(
                title = "Identity & Notes",
                summary = if (profile.tags.isEmpty()) profile.startUrl else "${profile.tags.joinToString(", ")} • ${profile.startUrl}",
                badge = if (profile.tags.isEmpty()) "None" else "${profile.tags.size}",
                icon = UiKit.IconKind.PROFILES,
                iconBg = UiKit.emerald,
                rows = listOf(
                    "Start URL" to profile.startUrl,
                    "Tags" to profile.tags.joinToString(", ").ifBlank { "None" },
                    "Notes" to profile.notes.ifBlank { "—" },
                    "Last Used" to profile.timeLabel,
                ),
            ),
            CategorySection(
                title = "Proxy & Network",
                summary = profile.routeLabel,
                badge = if (profile.isProxied) "Proxied" else "Direct",
                icon = UiKit.IconKind.GLOBE,
                iconBg = UiKit.amber,
                rows = listOf(
                    "Connection" to if (profile.isProxied) "Proxied" else "Direct",
                    "Protocol" to if (profile.isProxied) profile.proxyType.uppercase() else "Direct",
                ),
            ),
            CategorySection(
                title = "System & Display",
                summary = "${profile.osName} • ${profile.browserName} • ${profile.screenLabel}",
                badge = profile.screenLabel,
                icon = osKind,
                iconBg = UiKit.sky,
                rows = listOf(
                    "Operating System" to profile.osName,
                    "Browser Profile" to profile.browserName,
                    "Viewport" to profile.screenLabel,
                ),
            ),
            CategorySection(
                title = "Region & Location",
                summary = "${profile.language} • ${profile.tzLabel}",
                badge = "Protected",
                icon = UiKit.IconKind.CLOCK,
                iconBg = UiKit.violet,
                rows = listOf(
                    "Language" to profile.language.ifBlank { "Auto" },
                    "Timezone" to profile.tzLabel,
                    "Geolocation" to profile.geoLabel,
                ),
            ),
            CategorySection(
                title = "Privacy Protection",
                summary = "RTC: ${profile.rtcLabel} • Protection Active",
                badge = "$activeCount/$totalCount",
                icon = UiKit.IconKind.SHIELD,
                iconBg = UiKit.rose,
                rows = listOf(
                    "WebRTC" to profile.rtcLabel,
                    "Canvas" to if (profile.canvasNoise) "Protected" else "Standard",
                    "Audio" to if (profile.audioNoise) "Protected" else "Standard",
                    "WebGL" to if (profile.webglMetaMode == "noise" || profile.webglVendor.isNotBlank()) "Protected" else "Standard",
                ),
            ),
        )

        sections.forEachIndexed { idx, section ->
            if (idx > 0) categoriesCard.addView(UiKit.insetDividerView(context, 58))
            categoriesCard.addView(buildExpandableCategoryRow(context, section, initiallyOpen = idx == 1))
        }

        categoriesCard.addView(UiKit.insetDividerView(context, 58))
        categoriesCard.addView(buildSharingAndStorageSection(context, profile, onShare, onRevokeShare))

        root.addView(categoriesCard)
        return root
    }

    private data class CategorySection(
        val title: String,
        val summary: String,
        val badge: String,
        val icon: UiKit.IconKind,
        val iconBg: Int,
        val rows: List<Pair<String, String>>,
    )

    private fun buildExpandableCategoryRow(context: Context, section: CategorySection, initiallyOpen: Boolean = false): LinearLayout {
        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))
        }
        header.addView(UiKit.iosSettingsIcon(context, section.icon, section.iconBg, 30, 16))

        val mid = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 14), 0, dp(context, 8), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(UiKit.text(context, section.title, 15f, UiKit.ink, medium = true))
            addView(UiKit.text(context, section.summary, 12f, UiKit.muted).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(context, 2), 0, 0)
            })
        }
        header.addView(mid)
        header.addView(UiKit.text(context, section.badge, 13.5f, UiKit.muted).apply {
            setPadding(0, 0, dp(context, 6), 0)
        })
        header.addView(ImageView(context).apply {
            setImageDrawable(UiKit.vectorIcon(context, UiKit.IconKind.CHEVRON_RIGHT, UiKit.subtleText, 15))
        })

        val detailsBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = if (initiallyOpen) View.VISIBLE else View.GONE
            background = UiKit.rounded(context, UiKit.bgCanvas, Color.TRANSPARENT, 12, 0)
            setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(context, 14), 0, dp(context, 14), dp(context, 12))
            }
        }
        section.rows.forEachIndexed { rIdx, (k, v) ->
            if (rIdx > 0) {
                detailsBox.addView(
                    UiKit.dividerView(context).apply {
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
                            topMargin = dp(context, 7)
                            bottomMargin = dp(context, 7)
                        }
                    },
                )
            }
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
            }
            row.addView(UiKit.text(context, k, 11f, UiKit.muted, medium = true))
            row.addView(UiKit.text(context, v, 13.5f, UiKit.ink).apply {
                setTextIsSelectable(true)
                setPadding(0, dp(context, 2), 0, 0)
            })
            detailsBox.addView(row)
        }

        header.setOnClickListener {
            detailsBox.visibility = if (detailsBox.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            if (detailsBox.visibility == View.VISIBLE) UiKit.animateIn(detailsBox, 0, 4)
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
            setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(UiKit.iosSettingsIcon(context, UiKit.IconKind.SHARE, Color.rgb(99, 102, 241), 30, 16))
        header.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(context, 14), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(UiKit.text(context, "Sharing", 15f, UiKit.ink, medium = true))
            val shareDesc = when {
                profile.isSharedByOther -> "Shared by ${profile.sharedBy}"
                profile.isSharedWithOthers -> "Shared with ${profile.sharedWith.size} user(s)"
                else -> "Private profile"
            }
            addView(UiKit.text(context, shareDesc, 12f, UiKit.muted).apply { setPadding(0, dp(context, 2), 0, 0) })
        })
        if (!profile.isReadOnly) {
            header.addView(UiKit.softButton(context, "+ Share", UiKit.emerald, UiKit.emeraldTint).apply {
                minHeight = dp(context, 32)
                setPadding(dp(context, 12), 0, dp(context, 12), 0)
                setOnClickListener { onShare(profile) }
            })
        }
        box.addView(header)

        if (profile.sharedWith.isNotEmpty()) {
            val listBox = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = UiKit.rounded(context, UiKit.bgCanvas, Color.TRANSPARENT, 12, 0)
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
                row.addView(UiKit.text(context, "${entry.username} (${entry.permission})", 13f, UiKit.ink, medium = true).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                if (!profile.isReadOnly) {
                    row.addView(UiKit.badge(context, "Revoke", UiKit.rose, UiKit.roseTint, 100).apply {
                        setOnClickListener { onRevokeShare(profile, entry.username) }
                    })
                }
                listBox.addView(row)
            }
            box.addView(listBox)
        }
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
        val group = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.groupedCard(context, 14)
        }

        fun addRow(label: String, icon: UiKit.IconKind, iconBg: Int, isDestructive: Boolean = false, action: () -> Unit) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))
                setOnClickListener {
                    dialog.dismiss()
                    action()
                }
            }
            row.addView(UiKit.iosSettingsIcon(context, icon, iconBg, 30, 16))
            row.addView(
                UiKit.text(
                    context,
                    label,
                    15.5f,
                    if (isDestructive) UiKit.rose else UiKit.ink,
                    medium = true,
                ).apply {
                    setPadding(dp(context, 12), 0, 0, 0)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                },
            )
            row.addView(ImageView(context).apply {
                setImageDrawable(UiKit.vectorIcon(context, UiKit.IconKind.CHEVRON_RIGHT, UiKit.subtleText, 15))
            })
            UiKit.attachPressScale(row)
            group.addView(row)
        }

        addRow("Launch on This Phone", UiKit.IconKind.LAUNCH, UiKit.emerald, action = onLaunch)
        group.addView(UiKit.insetDividerView(context, 56))
        addRow("Inspect Profile Details", UiKit.IconKind.DETAILS, UiKit.sky, action = onDetails)
        if (!profile.isReadOnly) {
            group.addView(UiKit.insetDividerView(context, 56))
            addRow("Share / Manage Access", UiKit.IconKind.SHARE, UiKit.violet, action = onShare)
            group.addView(UiKit.insetDividerView(context, 56))
            addRow("Delete Profile", UiKit.IconKind.DELETE, UiKit.rose, isDestructive = true, action = onDelete)
        }
        container.addView(group)
        dialog.show()
    }

    fun showShareSheet(
        context: Context,
        profile: Profile,
        onShareSubmit: (username: String, permission: String, onDone: (String?) -> Unit) -> Unit,
        onRevoke: (username: String, onDone: (String?) -> Unit) -> Unit,
    ) {
        val (dialog, container) = createBottomSheet(context, "Share ${profile.name}", "Grant read or write access to another user")
        val inputCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.groupedCard(context, 14)
            setPadding(dp(context, 14), dp(context, 2), dp(context, 14), dp(context, 2))
        }
        val input = EditText(context).apply {
            hint = "Username or email"
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15.5f)
            setTextColor(UiKit.ink)
            setHintTextColor(UiKit.subtleText)
            setSingleLine(true)
            background = null
            setPadding(0, dp(context, 12), 0, dp(context, 12))
        }
        inputCard.addView(input)
        container.addView(inputCard)

        var selectedPerm = "read"
        val permSwitch = UiKit.AnimatedPillSwitch(context, listOf("Read Only", "Read & Write"), 0) { idx ->
            selectedPerm = if (idx == 1) "write" else "read"
        }.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 38)).apply {
                topMargin = dp(context, 12)
            }
        }
        container.addView(permSwitch)

        val errText = UiKit.text(context, "", 12.5f, UiKit.rose).apply {
            visibility = View.GONE
            setPadding(dp(context, 4), dp(context, 8), dp(context, 4), 0)
        }
        container.addView(errText)

        if (profile.sharedWith.isNotEmpty()) {
            container.addView(
                UiKit.text(context, "SHARED WITH", 12f, UiKit.muted, medium = true).apply {
                    setPadding(dp(context, 4), dp(context, 14), 0, dp(context, 6))
                },
            )
            val listWrap = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = UiKit.groupedCard(context, 14)
            }
            profile.sharedWith.forEachIndexed { idx, entry ->
                if (idx > 0) listWrap.addView(UiKit.insetDividerView(context, 14))
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(context, 14), dp(context, 10), dp(context, 12), dp(context, 10))
                }
                row.addView(UiKit.text(context, "${entry.username} • ${entry.permission}", 14f, UiKit.ink, medium = true).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                val revoke = UiKit.badge(context, "Revoke", UiKit.rose, UiKit.roseTint, 100)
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
                topMargin = dp(context, 16)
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
        val errText = UiKit.text(context, "", 12.5f, UiKit.rose).apply {
            visibility = View.GONE
            setPadding(0, dp(context, 8), 0, 0)
        }
        container.addView(errText)

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(context, 14), 0, 0)
        }
        val cancel = UiKit.softButton(context, "Cancel", UiKit.ink, UiKit.cardBg).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(context, 46), 1f)
            setOnClickListener { dialog.dismiss() }
        }
        val confirm = UiKit.softButton(context, "Delete", Color.WHITE, UiKit.rose).apply {
            background = UiKit.rounded(context, UiKit.rose, Color.TRANSPARENT, 12, 0)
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
        val (dialog, container) = createBottomSheet(context, "Filter by Tag", "Match your desktop workspace folders")
        val group = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.groupedCard(context, 14)
        }

        fun addTagRow(label: String, countText: String, selected: Boolean, tagValue: String?) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12))
                setOnClickListener {
                    dialog.dismiss()
                    onPick(tagValue)
                }
            }
            row.addView(UiKit.text(context, label, 15f, if (selected) UiKit.emerald else UiKit.ink, bold = selected).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(UiKit.badge(context, countText, if (selected) Color.WHITE else UiKit.muted, if (selected) UiKit.emerald else UiKit.fieldFill))
            group.addView(row)
        }

        addTagRow("All Profiles", "${tags.sumOf { it.second }}", activeTag == null, null)
        for ((tag, count) in tags) {
            group.addView(UiKit.insetDividerView(context, 14))
            addTagRow("#$tag", "$count", activeTag == tag, tag)
        }
        container.addView(group)
        dialog.show()
    }

    fun showAccountsSheet(
        context: Context,
        accounts: List<ApiClient.SavedAccount>,
        activeKey: String?,
        onSwitch: (ApiClient.SavedAccount) -> Unit,
        onRemove: (ApiClient.SavedAccount) -> Unit,
        onAddAccount: () -> Unit,
    ) {
        val (dialog, container) = createBottomSheet(
            context,
            "Switch Account",
            "Signed-in HS Browser accounts on this device",
        )
        val group = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.groupedCard(context, 14)
        }

        accounts.forEachIndexed { idx, acc ->
            if (idx > 0) group.addView(UiKit.insetDividerView(context, 62))
            val isActive = acc.key == activeKey
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(context, 14), dp(context, 11), dp(context, 12), dp(context, 11))
                UiKit.attachPressScale(this)
                setOnClickListener {
                    dialog.dismiss()
                    if (!isActive) onSwitch(acc)
                }
            }
            row.addView(
                FrameLayout(context).apply {
                    background = if (isActive) UiKit.emeraldHero(context, 18) else UiKit.rounded(context, UiKit.fieldFill, Color.TRANSPARENT, 18, 0)
                    layoutParams = LinearLayout.LayoutParams(dp(context, 36), dp(context, 36))
                    addView(
                        UiKit.text(context, acc.initial, 14f, if (isActive) Color.WHITE else UiKit.ink, bold = true).apply {
                            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
                        },
                    )
                },
            )
            row.addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(context, 12), 0, dp(context, 8), 0)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(UiKit.text(context, acc.label, 15f, UiKit.ink, bold = isActive, medium = !isActive))
                if (acc.handle.isNotBlank()) {
                    addView(UiKit.text(context, acc.handle, 12f, UiKit.muted).apply {
                        setPadding(0, dp(context, 2), 0, 0)
                    })
                }
            })
            if (isActive) {
                row.addView(UiKit.badge(context, "Active", UiKit.emerald, UiKit.emeraldTint))
            } else {
                row.addView(
                    UiKit.iconCircleButton(context, UiKit.IconKind.CLOSE, UiKit.rose, UiKit.roseTint, Color.TRANSPARENT, 28, 12) {
                        dialog.dismiss()
                        onRemove(acc)
                    },
                )
            }
            group.addView(row)
        }
        container.addView(group)

        val addBtn = UiKit.primaryButton(context, "+ Add Account").apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 48)).apply {
                topMargin = dp(context, 14)
            }
            setOnClickListener {
                dialog.dismiss()
                onAddAccount()
            }
        }
        container.addView(addBtn)
        dialog.show()
    }

    fun showSortSheet(
        context: Context,
        activeSort: ProfileSort,
        onPick: (ProfileSort) -> Unit,
    ) {
        val (dialog, container) = createBottomSheet(context, "Sort Profiles", "Choose how profiles are ordered")
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        val group = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.groupedCard(context, 14)
        }
        ProfileSort.entries.forEachIndexed { idx, mode ->
            if (idx > 0) group.addView(UiKit.insetDividerView(context, 16))
            val selected = mode == activeSort
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(context, 16), dp(context, 13), dp(context, 16), dp(context, 13))
                UiKit.attachPressScale(this)
                setOnClickListener {
                    dialog.dismiss()
                    onPick(mode)
                }
            }
            row.addView(
                UiKit.text(
                    context,
                    mode.label,
                    15f,
                    if (selected) UiKit.emerald else UiKit.ink,
                    bold = selected,
                ).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                },
            )
            if (selected) {
                row.addView(
                    ImageView(context).apply {
                        setImageDrawable(UiKit.vectorIcon(context, UiKit.IconKind.CHECK, UiKit.emerald, 17))
                        layoutParams = LinearLayout.LayoutParams(dp(context, 18), dp(context, 18))
                    },
                )
            }
            group.addView(row)
        }
        scroll.addView(group)
        container.addView(scroll)
        dialog.show()
    }

    fun showCreateProfileSheet(
        context: Context,
        onCreate: (
            input: ApiClient.CreateProfileInput,
            onDone: (String?) -> Unit,
        ) -> Unit,
    ) {
        val (dialog, container) = createBottomSheet(
            context,
            "New Profile",
            "Synced to cloud and ready for desktop & mobile",
        )
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        fun groupedField(hintText: String, initial: String = "", inputType: Int = InputType.TYPE_CLASS_TEXT): Pair<LinearLayout, EditText> {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(context, 48)
                setPadding(dp(context, 14), dp(context, 2), dp(context, 14), dp(context, 2))
            }
            val edit = EditText(context).apply {
                hint = hintText
                setText(initial)
                textSize = 15f
                setTextColor(UiKit.ink)
                setHintTextColor(UiKit.subtleText)
                setSingleLine(true)
                this.inputType = inputType
                background = null
                setPadding(0, dp(context, 11), 0, dp(context, 11))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            row.addView(edit)
            return row to edit
        }

        val detailsCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.groupedCard(context, 14)
        }
        val (nameRow, nameInput) = groupedField("Profile Name (required)")
        val (urlRow, urlInput) = groupedField(
            "Start URL",
            "https://www.google.com",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
        )
        val (tagsRow, tagsInput) = groupedField("Tags (comma separated, optional)")
        val (notesRow, notesInput) = groupedField("Notes (optional)")
        detailsCard.addView(nameRow)
        detailsCard.addView(UiKit.insetDividerView(context, 14))
        detailsCard.addView(urlRow)
        detailsCard.addView(UiKit.insetDividerView(context, 14))
        detailsCard.addView(tagsRow)
        detailsCard.addView(UiKit.insetDividerView(context, 14))
        detailsCard.addView(notesRow)
        body.addView(detailsCard)

        body.addView(
            UiKit.text(context, "SYSTEM PRESET", 11.5f, UiKit.muted, medium = true).apply {
                letterSpacing = 0.04f
                setPadding(dp(context, 6), dp(context, 16), 0, dp(context, 6))
            },
        )
        val osPresets = listOf("windows", "macos", "linux")
        var selectedOs = "windows"
        val osSwitch = UiKit.AnimatedPillSwitch(context, listOf("Windows", "macOS", "Linux"), 0, textSizeSp = 12.5f) { idx ->
            selectedOs = osPresets[idx]
        }.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 38))
        }
        body.addView(osSwitch)

        body.addView(
            UiKit.text(context, "PROXY CONFIGURATION", 11.5f, UiKit.muted, medium = true).apply {
                letterSpacing = 0.04f
                setPadding(dp(context, 6), dp(context, 16), 0, dp(context, 6))
            },
        )
        val proxyCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.groupedCard(context, 14)
        }
        var proxyEnabled = false
        var proxyType = "http"
        val proxyFieldsWrap = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }

        val toggleRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(context, 14), dp(context, 11), dp(context, 14), dp(context, 11))
        }
        toggleRow.addView(
            UiKit.text(context, "Use Custom Proxy", 15f, UiKit.ink, medium = true).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            },
        )
        toggleRow.addView(
            UiKit.AnimatedSwitch(context, false) { on ->
                proxyEnabled = on
                proxyFieldsWrap.visibility = if (on) View.VISIBLE else View.GONE
                if (on) UiKit.animateIn(proxyFieldsWrap, 0, 4)
            },
        )
        proxyCard.addView(toggleRow)

        val protoTypes = listOf("http", "https", "socks5")
        proxyFieldsWrap.addView(UiKit.insetDividerView(context, 14))
        proxyFieldsWrap.addView(
            UiKit.AnimatedPillSwitch(context, listOf("HTTP", "HTTPS", "SOCKS5"), 0, textSizeSp = 12f) { idx ->
                proxyType = protoTypes[idx]
            }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 34)).apply {
                    setMargins(dp(context, 14), dp(context, 10), dp(context, 14), dp(context, 8))
                }
            },
        )
        proxyFieldsWrap.addView(UiKit.insetDividerView(context, 14))
        val (hostRow, hostInput) = groupedField("Proxy Host / IP")
        proxyFieldsWrap.addView(hostRow)
        proxyFieldsWrap.addView(UiKit.insetDividerView(context, 14))
        val (portRow, portInput) = groupedField("Proxy Port", "", InputType.TYPE_CLASS_NUMBER)
        proxyFieldsWrap.addView(portRow)
        proxyFieldsWrap.addView(UiKit.insetDividerView(context, 14))
        val (pUserRow, pUserInput) = groupedField("Username (optional)")
        proxyFieldsWrap.addView(pUserRow)
        proxyFieldsWrap.addView(UiKit.insetDividerView(context, 14))
        val (pPassRow, pPassInput) = groupedField(
            "Password (optional)",
            "",
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
        )
        proxyFieldsWrap.addView(pPassRow)
        proxyCard.addView(proxyFieldsWrap)
        body.addView(proxyCard)

        val errTv = UiKit.text(context, "", 12.5f, UiKit.rose, medium = true).apply {
            visibility = View.GONE
            setPadding(dp(context, 4), dp(context, 12), dp(context, 4), 0)
        }
        body.addView(errTv)

        val btn = UiKit.primaryButton(context, "Create Profile").apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 48)).apply {
                topMargin = dp(context, 16)
            }
        }
        btn.setOnClickListener {
            val name = nameInput.text.toString().trim()
            val startUrl = urlInput.text.toString().trim().ifBlank { "https://www.google.com" }
            val host = hostInput.text.toString().trim()
            val port = portInput.text.toString().trim()
            if (name.isEmpty()) {
                errTv.text = "Please enter a profile name."
                errTv.visibility = View.VISIBLE
                return@setOnClickListener
            }
            if (proxyEnabled && (host.isEmpty() || port.isEmpty())) {
                errTv.text = "Please enter proxy host and port."
                errTv.visibility = View.VISIBLE
                return@setOnClickListener
            }
            errTv.visibility = View.GONE
            btn.isEnabled = false
            btn.text = "Creating..."
            val tags = tagsInput.text.toString()
                .split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            val input = ApiClient.CreateProfileInput(
                name = name,
                osPreset = selectedOs,
                startUrl = startUrl,
                tags = tags,
                notes = notesInput.text.toString().trim(),
                proxyEnabled = proxyEnabled,
                proxyType = proxyType,
                proxyHost = host,
                proxyPort = port,
                proxyUsername = pUserInput.text.toString().trim(),
                proxyPassword = pPassInput.text.toString(),
            )
            onCreate(input) { err ->
                if (err == null) {
                    dialog.dismiss()
                } else {
                    btn.isEnabled = true
                    btn.text = "Create Profile"
                    errTv.text = err
                    errTv.visibility = View.VISIBLE
                }
            }
        }
        body.addView(btn)
        scroll.addView(body)
        container.addView(scroll)
        dialog.show()
    }

    private fun createBottomSheet(context: Context, title: String, subtitle: String): Pair<Dialog, LinearLayout> {
        val dialog = Dialog(context).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
        }
        val sheet = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.rounded(context, UiKit.bgCanvas, Color.argb(18, 0, 0, 0), 24, 1)
            setPadding(dp(context, 18), dp(context, 10), dp(context, 18), dp(context, 24))
        }
        sheet.addView(View(context).apply {
            background = UiKit.rounded(context, UiKit.subtleText, Color.TRANSPARENT, 3, 0)
            layoutParams = LinearLayout.LayoutParams(dp(context, 36), dp(context, 4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(context, 14)
            }
        })
        sheet.addView(UiKit.text(context, title, 19f, UiKit.ink, bold = true).apply {
            setPadding(dp(context, 2), 0, 0, 0)
        })
        sheet.addView(UiKit.text(context, subtitle, 13f, UiKit.muted).apply {
            setPadding(dp(context, 2), dp(context, 3), 0, dp(context, 14))
        })
        dialog.setContentView(sheet)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
            attributes = attributes.apply {
                dimAmount = 0.36f
            }
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        UiKit.animateIn(sheet, 0, 22)
        return dialog to sheet
    }

    private fun dp(context: Context, value: Int): Int = UiKit.dp(context, value)
}
