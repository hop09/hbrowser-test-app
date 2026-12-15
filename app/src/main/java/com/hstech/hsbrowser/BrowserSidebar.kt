package com.hstech.hsbrowser

import android.content.Context
import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.util.Locale

data class BrowserTweaksState(
    var desktopView: Boolean = false,
    var forceMobileUa: Boolean = false,
    var showBookmarksBar: Boolean = true,
    var allowJavascript: Boolean = true,
    var trackingProtection: Boolean = false,
    var webrtcMode: String = "based_on_ip",
    var geoEnabled: Boolean = false,
    var canvasNoise: Boolean = true,
    var audioNoise: Boolean = true,
)

class BrowserSidebar(
    private val context: Context,
    private val getProfile: () -> Profile,
    private val getState: () -> BrowserTweaksState,
    private val getBookmarks: () -> List<BookmarkItem>,
    private val onToggleDesktopView: (Boolean) -> Unit,
    private val onToggleMobileUa: (Boolean) -> Unit,
    private val onToggleBookmarksBar: (Boolean) -> Unit,
    private val onTweaksUpdated: (reloadPage: Boolean) -> Unit,
    private val onNavigateBookmark: (BookmarkItem) -> Unit,
    private val onRefreshCloudSync: () -> Unit,
    private val onOpenStartUrl: () -> Unit,
) {
    private enum class DrawerTab { CONTROLS, BOOKMARKS, OVERVIEW }

    val rootOverlay: FrameLayout
    private val scrim: View
    private val drawerPanel: LinearLayout
    private val tabHost: FrameLayout
    private var headerBadgesRow: LinearLayout? = null
    private var tabSwitcher: UiKit.AnimatedPillSwitch? = null

    private var currentTab = DrawerTab.CONTROLS
    private var drawerWidthPx = 0
    var isOpen: Boolean = false
        private set

    init {
        val dm = context.resources.displayMetrics
        drawerWidthPx = (dm.widthPixels * 0.86f).toInt().coerceAtMost(dp(344))

        rootOverlay = FrameLayout(context).apply {
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        scrim = View(context).apply {
            setBackgroundColor(Color.argb(105, 0, 0, 0))
            alpha = 0f
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setOnClickListener { close() }
        }
        rootOverlay.addView(scrim)

        drawerPanel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(UiKit.bgCanvas)
            elevation = dp(16).toFloat()
            isClickable = true
            translationX = -drawerWidthPx.toFloat()
            layoutParams = FrameLayout.LayoutParams(drawerWidthPx, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START)
        }

        val headerInner = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(248, 255, 255, 255))
            setPadding(dp(16), dp(14), dp(16), dp(12))
        }
        headerInner.addView(buildHeaderBlock())

        tabSwitcher = UiKit.AnimatedPillSwitch(
            context,
            listOf("Controls", "Bookmarks", "Overview"),
            currentTab.ordinal,
            textSizeSp = 12f,
        ) { idx ->
            currentTab = DrawerTab.entries[idx]
            renderTab(animate = true)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36)).apply {
                topMargin = dp(12)
            }
        }
        headerInner.addView(tabSwitcher)
        drawerPanel.addView(headerInner)
        drawerPanel.addView(UiKit.dividerView(context))

        tabHost = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        drawerPanel.addView(tabHost)
        rootOverlay.addView(drawerPanel)

        ViewCompat.setOnApplyWindowInsetsListener(drawerPanel) { _, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            headerInner.setPadding(dp(16), dp(14) + sys.top, dp(16), dp(12))
            tabHost.setPadding(0, 0, 0, sys.bottom)
            insets
        }
    }

    private fun buildHeaderBlock(): LinearLayout {
        val profile = getProfile()
        val wrap = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val avatar = FrameLayout(context).apply {
            background = UiKit.emeraldHero(context, 12)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            addView(UiKit.text(context, profile.initial, 16f, Color.WHITE, bold = true).apply {
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
            })
        }
        topRow.addView(avatar)
        topRow.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(UiKit.text(context, profile.name, 16.5f, UiKit.ink, bold = true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            addView(UiKit.text(context, "${profile.osName} • ${profile.routeLabel}", 12f, UiKit.muted).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(2), 0, 0)
            })
        })
        topRow.addView(
            UiKit.iconCircleButton(
                context,
                UiKit.IconKind.CLOSE,
                iconColor = UiKit.muted,
                bgColor = UiKit.fieldFill,
                strokeColor = Color.TRANSPARENT,
                sizeDp = 30,
                iconDp = 14,
            ) { close() },
        )
        wrap.addView(topRow)

        val badges = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        headerBadgesRow = badges
        wrap.addView(badges)
        refreshHeaderBadges()
        return wrap
    }

    fun refreshHeaderBadges() {
        val row = headerBadgesRow ?: return
        val state = getState()
        val bkCount = getBookmarks().size
        val profile = getProfile()
        row.removeAllViews()
        fun addPill(label: String, fg: Int, bg: Int) {
            row.addView(UiKit.badge(context, label, fg, bg, 100).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    rightMargin = dp(6)
                }
            })
        }
        addPill(if (state.desktopView) "Desktop" else "Mobile", UiKit.emerald, UiKit.emeraldTint)
        addPill(profile.routeLabel, UiKit.inkSoft, UiKit.fieldFill)
        addPill("$bkCount Bookmarks", UiKit.inkSoft, UiKit.fieldFill)
    }

    fun open() = openTab(null)
    fun openBookmarksTab() = openTab(DrawerTab.BOOKMARKS)

    private fun openTab(initialTab: DrawerTab?) {
        if (initialTab != null) {
            currentTab = initialTab
            tabSwitcher?.setSelected(initialTab.ordinal, animate = false)
        }
        refreshHeaderBadges()
        renderTab(animate = false)
        isOpen = true
        rootOverlay.visibility = View.VISIBLE
        scrim.animate().cancel()
        drawerPanel.animate().cancel()
        scrim.animate().alpha(1f).setDuration(220).start()
        drawerPanel.animate()
            .translationX(0f)
            .setDuration(240)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    fun close() {
        if (!isOpen) return
        isOpen = false
        scrim.animate().cancel()
        drawerPanel.animate().cancel()
        scrim.animate().alpha(0f).setDuration(190).start()
        drawerPanel.animate()
            .translationX(-drawerWidthPx.toFloat())
            .setDuration(200)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                if (!isOpen) rootOverlay.visibility = View.GONE
            }
            .start()
    }

    fun notifyDataUpdated() {
        refreshHeaderBadges()
        if (isOpen && (currentTab == DrawerTab.BOOKMARKS || currentTab == DrawerTab.OVERVIEW)) {
            renderTab(animate = false)
        }
    }

    private fun renderTab(animate: Boolean) {
        val next = when (currentTab) {
            DrawerTab.CONTROLS -> buildControlsTab()
            DrawerTab.BOOKMARKS -> buildBookmarksTab()
            DrawerTab.OVERVIEW -> buildOverviewTab()
        }
        if (animate) {
            UiKit.crossfadeContent(tabHost, next, true)
        } else {
            tabHost.removeAllViews()
            tabHost.addView(next)
        }
    }

    private fun buildControlsTab(): View {
        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(24))
        }
        val state = getState()

        col.addView(sectionTitle("VIEW & NAVIGATION"))
        val viewCard = sectionCard()
        viewCard.addView(
            switchRow(
                icon = if (state.desktopView) UiKit.IconKind.DESKTOP else UiKit.IconKind.PHONE,
                iconBg = UiKit.emerald,
                title = "Desktop View",
                subtitleFor = { on -> if (on) "Desktop layout" else "Mobile responsive view" },
                checked = state.desktopView,
            ) { on ->
                onToggleDesktopView(on)
                refreshHeaderBadges()
            },
        )
        viewCard.addView(UiKit.insetDividerView(context, 56))
        viewCard.addView(
            switchRow(
                icon = UiKit.IconKind.BROWSER,
                iconBg = UiKit.sky,
                title = "Mobile Identity Mode",
                subtitleFor = { on -> if (on) "Mobile browser presentation" else "Desktop profile presentation" },
                checked = state.forceMobileUa,
            ) { on ->
                onToggleMobileUa(on)
                refreshHeaderBadges()
            },
        )
        viewCard.addView(UiKit.insetDividerView(context, 56))
        viewCard.addView(
            switchRow(
                icon = UiKit.IconKind.BOOKMARK,
                iconBg = UiKit.amber,
                title = "Show Bookmarks Bar",
                subtitleFor = { _ -> "${getBookmarks().size} synced bookmarks" },
                checked = state.showBookmarksBar,
            ) { on ->
                onToggleBookmarksBar(on)
            },
        )
        col.addView(viewCard)

        col.addView(sectionTitle("SESSION PROTECTION"))
        val tweaksCard = sectionCard()

        val rtcModes = listOf("based_on_ip", "disable", "real")
        val rtcIdx = rtcModes.indexOf(state.webrtcMode).coerceAtLeast(0)
        tweaksCard.addView(
            UiKit.text(context, "WebRTC Protection", 13.5f, UiKit.ink, medium = true).apply {
                setPadding(dp(14), dp(12), dp(14), dp(8))
            },
        )
        tweaksCard.addView(
            UiKit.AnimatedPillSwitch(context, listOf("Protected", "Off", "Direct"), rtcIdx, textSizeSp = 12f) { idx ->
                state.webrtcMode = rtcModes[idx]
                onTweaksUpdated(true)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34)).apply {
                    setMargins(dp(14), 0, dp(14), dp(12))
                }
            },
        )
        tweaksCard.addView(UiKit.insetDividerView(context, 56))
        tweaksCard.addView(
            switchRow(
                icon = UiKit.IconKind.GLOBE,
                iconBg = UiKit.violet,
                title = "Geolocation Protection",
                subtitleFor = { on -> if (on) "Profile region active" else "Site location blocked" },
                checked = state.geoEnabled,
            ) { on ->
                state.geoEnabled = on
                onTweaksUpdated(true)
            },
        )
        tweaksCard.addView(UiKit.insetDividerView(context, 56))
        tweaksCard.addView(
            switchRow(
                icon = UiKit.IconKind.SHIELD,
                iconBg = UiKit.emerald,
                title = "Canvas Protection",
                subtitleFor = { on -> if (on) "Active" else "Off" },
                checked = state.canvasNoise,
            ) { on ->
                state.canvasNoise = on
                onTweaksUpdated(true)
            },
        )
        tweaksCard.addView(UiKit.insetDividerView(context, 56))
        tweaksCard.addView(
            switchRow(
                icon = UiKit.IconKind.SLIDERS,
                iconBg = UiKit.sky,
                title = "Audio Protection",
                subtitleFor = { on -> if (on) "Active" else "Off" },
                checked = state.audioNoise,
            ) { on ->
                state.audioNoise = on
                onTweaksUpdated(true)
            },
        )
        tweaksCard.addView(UiKit.insetDividerView(context, 56))
        tweaksCard.addView(
            switchRow(
                icon = UiKit.IconKind.CPU,
                iconBg = UiKit.amber,
                title = "JavaScript",
                subtitleFor = { on -> if (on) "Enabled" else "Disabled" },
                checked = state.allowJavascript,
            ) { on ->
                state.allowJavascript = on
                onTweaksUpdated(true)
            },
        )
        tweaksCard.addView(UiKit.insetDividerView(context, 56))
        tweaksCard.addView(
            switchRow(
                icon = UiKit.IconKind.LOCK,
                iconBg = UiKit.rose,
                title = "Tracker Blocking",
                subtitleFor = { on -> if (on) "Strict shield ON" else "Standard" },
                checked = state.trackingProtection,
            ) { on ->
                state.trackingProtection = on
                onTweaksUpdated(true)
            },
        )
        col.addView(tweaksCard)

        col.addView(sectionTitle("QUICK ACTIONS"))
        val actionsCard = sectionCard()
        actionsCard.addView(actionRow(UiKit.IconKind.HOME, UiKit.emerald, "Open Start URL") {
            close()
            onOpenStartUrl()
        })
        actionsCard.addView(UiKit.insetDividerView(context, 56))
        actionsCard.addView(actionRow(UiKit.IconKind.SYNC, UiKit.sky, "Refresh Cloud Profile") {
            close()
            onRefreshCloudSync()
        })
        col.addView(actionsCard)

        scroll.addView(col)
        return scroll
    }

    private fun buildBookmarksTab(): View {
        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(24))
        }
        val bookmarks = getBookmarks()

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(2), dp(10))
        }
        headerRow.addView(UiKit.text(context, "BOOKMARKS (${bookmarks.size})", 12f, UiKit.muted, medium = true).apply {
            letterSpacing = 0.04f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        headerRow.addView(
            UiKit.softButton(context, "Sync", UiKit.emerald, UiKit.emeraldTint).apply {
                minHeight = dp(32)
                setPadding(dp(14), 0, dp(14), 0)
                setOnClickListener {
                    close()
                    onRefreshCloudSync()
                }
            },
        )
        col.addView(headerRow)

        if (bookmarks.isEmpty()) {
            val emptyCard = sectionCard()
            emptyCard.addView(
                UiKit.text(
                    context,
                    "No cloud bookmarks synced for this profile yet.",
                    13f,
                    UiKit.muted,
                ).apply { setPadding(dp(16), dp(18), dp(16), dp(18)) },
            )
            col.addView(emptyCard)
        } else {
            val listCard = sectionCard()
            bookmarks.forEachIndexed { idx, bk ->
                if (idx > 0) listCard.addView(UiKit.insetDividerView(context, 56))
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(14), dp(11), dp(14), dp(11))
                    UiKit.attachPressScale(this)
                    setOnClickListener {
                        close()
                        onNavigateBookmark(bk)
                    }
                }
                row.addView(UiKit.iosSettingsIcon(context, UiKit.IconKind.STAR, UiKit.amber, 30, 15))
                row.addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12), 0, dp(8), 0)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    addView(UiKit.text(context, bk.name, 14f, UiKit.ink, medium = true).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    })
                    addView(UiKit.text(context, bk.url, 11.5f, UiKit.muted).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(0, dp(2), 0, 0)
                    })
                })
                if (bk.folder.isNotBlank()) {
                    row.addView(UiKit.badge(context, bk.folder, UiKit.inkSoft, UiKit.fieldFill, 100))
                }
                row.addView(ImageView(context).apply {
                    setImageDrawable(UiKit.vectorIcon(context, UiKit.IconKind.CHEVRON_RIGHT, UiKit.subtleText, 15))
                    layoutParams = LinearLayout.LayoutParams(dp(15), dp(15)).apply { leftMargin = dp(6) }
                })
                listCard.addView(row)
            }
            col.addView(listCard)
        }

        scroll.addView(col)
        return scroll
    }

    private fun buildOverviewTab(): View {
        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(24))
        }
        val profile = getProfile()
        val state = getState()
        val rtcText = when (state.webrtcMode.lowercase(Locale.US)) {
            "disable" -> "Disabled"
            "real" -> "Direct"
            else -> "Protected"
        }

        col.addView(sectionTitle("PROFILE OVERVIEW"))
        val card = sectionCard()
        val rows = buildList {
            add("Profile" to profile.name)
            add("Route" to profile.routeLabel)
            add("Layout" to if (state.desktopView) "Desktop" else "Mobile")
            add("Timezone" to profile.tzLabel)
            add("Geolocation" to if (state.geoEnabled) profile.geoLabel else "Blocked")
            add("WebRTC" to rtcText)
            if (profile.notes.isNotBlank()) {
                add("Notes" to profile.notes)
            }
        }
        rows.forEachIndexed { idx, (label, value) ->
            if (idx > 0) card.addView(UiKit.insetDividerView(context, 14))
            val r = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(10), dp(14), dp(10))
            }
            r.addView(UiKit.text(context, label, 11f, UiKit.muted, medium = true))
            r.addView(UiKit.text(context, value, 13.5f, UiKit.ink).apply {
                setPadding(0, dp(2), 0, 0)
            })
            card.addView(r)
        }
        col.addView(card)

        scroll.addView(col)
        return scroll
    }

    private fun sectionTitle(label: String): TextView =
        UiKit.text(context, label, 12f, UiKit.muted, medium = true).apply {
            letterSpacing = 0.04f
            setPadding(dp(12), dp(10), 0, dp(6))
        }

    private fun sectionCard(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = UiKit.groupedCard(context, 14)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(10)
        }
    }

    private fun switchRow(
        icon: UiKit.IconKind,
        iconBg: Int,
        title: String,
        subtitleFor: (Boolean) -> String,
        checked: Boolean,
        onChanged: (Boolean) -> Unit,
    ): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        row.addView(UiKit.iosSettingsIcon(context, icon, iconBg, 30, 15))
        val subTv = UiKit.text(context, subtitleFor(checked), 11.5f, UiKit.muted).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(2), 0, 0)
        }
        row.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(UiKit.text(context, title, 14f, UiKit.ink, medium = true))
            addView(subTv)
        })
        val toggle = UiKit.AnimatedSwitch(context, checked) { next ->
            subTv.text = subtitleFor(next)
            onChanged(next)
        }
        row.addView(toggle)
        return row
    }

    private fun actionRow(
        icon: UiKit.IconKind,
        iconBg: Int,
        title: String,
        onClick: () -> Unit,
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(11), dp(14), dp(11))
            UiKit.attachPressScale(this)
            setOnClickListener { onClick() }
            addView(UiKit.iosSettingsIcon(context, icon, iconBg, 30, 15))
            addView(UiKit.text(context, title, 14.5f, UiKit.ink, medium = true).apply {
                setPadding(dp(12), 0, dp(8), 0)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(ImageView(context).apply {
                setImageDrawable(UiKit.vectorIcon(context, UiKit.IconKind.CHEVRON_RIGHT, UiKit.subtleText, 15))
            })
        }
    }

    private fun dp(value: Int): Int = UiKit.dp(context, value)
}
