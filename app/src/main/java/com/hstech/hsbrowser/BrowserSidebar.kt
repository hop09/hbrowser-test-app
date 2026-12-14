package com.hstech.hsbrowser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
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

data class CookieInspectorItem(
    val name: String,
    val domain: String,
    val path: String,
    val value: String,
    val httpOnly: Boolean,
    val secure: Boolean,
    val sameSite: String,
    val hostOnly: Boolean,
    val session: Boolean,
    val expirationDate: Double,
) {
    companion object {
        fun fromJsonArray(arr: JSONArray): List<CookieInspectorItem> {
            val out = mutableListOf<CookieInspectorItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name").trim()
                if (name.isBlank()) continue
                val rawDomain = obj.optString("domain").ifBlank {
                    runCatching { java.net.URI(obj.optString("url")).host ?: "" }.getOrElse { "" }
                }
                val rawExp = obj.optDouble("expires", obj.optDouble("expirationDate", 0.0))
                val exp = if (!rawExp.isNaN() && rawExp > 1e11) rawExp / 1000.0 else if (rawExp.isNaN()) 0.0 else rawExp
                out += CookieInspectorItem(
                    name = name,
                    domain = rawDomain,
                    path = obj.optString("path").ifBlank { "/" },
                    value = obj.optString("value"),
                    httpOnly = obj.optBoolean("httpOnly", false),
                    secure = obj.optBoolean("secure", false),
                    sameSite = obj.optString("sameSite"),
                    hostOnly = obj.optBoolean("hostOnly", rawDomain.isNotBlank() && !rawDomain.startsWith(".")),
                    session = obj.optBoolean("session", exp <= 0.0),
                    expirationDate = exp,
                )
            }
            return out.sortedWith(compareBy<CookieInspectorItem> { it.domain.removePrefix(".") }.thenBy { it.name })
        }
    }
}

class BrowserSidebar(
    private val context: Context,
    private val getProfile: () -> Profile,
    private val getState: () -> BrowserTweaksState,
    private val getBookmarks: () -> List<BookmarkItem>,
    private val getCloudCookies: () -> List<CookieInspectorItem>,
    private val getLiveCookies: () -> List<CookieInspectorItem>,
    private val getStoreLabel: () -> String,
    private val onToggleDesktopView: (Boolean) -> Unit,
    private val onToggleMobileUa: (Boolean) -> Unit,
    private val onToggleBookmarksBar: (Boolean) -> Unit,
    private val onTweaksUpdated: (reloadPage: Boolean) -> Unit,
    private val onRequestLiveCookies: () -> Unit,
    private val onNavigateBookmark: (BookmarkItem) -> Unit,
    private val onRefreshCloudSync: () -> Unit,
    private val onOpenStartUrl: () -> Unit,
    private val onOpenLogs: () -> Unit,
) {
    private enum class DrawerTab { CONTROLS, COOKIES, BOOKMARKS, INFO }

    val rootOverlay: FrameLayout
    private val scrim: View
    private val drawerPanel: LinearLayout
    private val tabHost: FrameLayout
    private var headerBadgesRow: LinearLayout? = null
    private var tabSwitcher: UiKit.AnimatedPillSwitch? = null

    private var currentTab = DrawerTab.CONTROLS
    private var showLiveCookies = true
    private var revealCookieValues = false
    private var cookieSearch = ""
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
            setBackgroundColor(Color.argb(130, 15, 23, 42))
            alpha = 0f
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setOnClickListener { close() }
        }
        rootOverlay.addView(scrim)

        drawerPanel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.rounded(context, UiKit.bgCanvas, UiKit.border, 0, 0)
            elevation = dp(16).toFloat()
            isClickable = true
            translationX = -drawerWidthPx.toFloat()
            layoutParams = FrameLayout.LayoutParams(drawerWidthPx, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START)
        }

        // Top ambient-backed header container
        val headerWrap = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        headerWrap.addView(
            UiKit.AmbientBackdropView(context, topBias = true),
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(164)),
        )

        val headerInner = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(14), dp(12))
        }
        headerInner.addView(buildHeroCard())

        tabSwitcher = UiKit.AnimatedPillSwitch(
            context,
            listOf("Controls", "Cookies", "Bookmarks", "Info"),
            currentTab.ordinal,
            textSizeSp = 11f,
        ) { idx ->
            currentTab = DrawerTab.entries[idx]
            if (currentTab == DrawerTab.COOKIES) onRequestLiveCookies()
            renderTab(animate = true)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)).apply {
                topMargin = dp(12)
            }
        }
        headerInner.addView(tabSwitcher)
        headerWrap.addView(headerInner)
        drawerPanel.addView(headerWrap)
        drawerPanel.addView(UiKit.dividerView(context))

        tabHost = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        drawerPanel.addView(tabHost)
        rootOverlay.addView(drawerPanel)

        ViewCompat.setOnApplyWindowInsetsListener(drawerPanel) { _, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            headerInner.setPadding(dp(16), dp(14) + sys.top, dp(14), dp(12))
            tabHost.setPadding(0, 0, 0, sys.bottom)
            insets
        }
    }

    private fun buildHeroCard(): LinearLayout {
        val profile = getProfile()
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.emeraldHero(context, 20)
            elevation = dp(5).toFloat()
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val avatar = FrameLayout(context).apply {
            background = UiKit.rounded(context, Color.argb(46, 255, 255, 255), Color.argb(80, 255, 255, 255), 14, 1)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            addView(UiKit.text(context, profile.initial, 16f, Color.WHITE, bold = true).apply {
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
            })
        }
        topRow.addView(avatar)
        topRow.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, dp(6), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(UiKit.text(context, profile.name, 15.5f, Color.WHITE, bold = true).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            addView(UiKit.text(context, "${profile.osName} • ${profile.routeLabel}", 11f, Color.argb(225, 232, 245, 239)).apply {
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(2), 0, 0)
            })
        })
        topRow.addView(
            UiKit.iconCircleButton(
                context,
                UiKit.IconKind.CLOSE,
                iconColor = Color.WHITE,
                bgColor = Color.argb(44, 255, 255, 255),
                strokeColor = Color.argb(75, 255, 255, 255),
                sizeDp = 32,
                iconDp = 14,
            ) { close() },
        )
        card.addView(topRow)

        val badges = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        headerBadgesRow = badges
        card.addView(badges)
        refreshHeaderBadges()
        return card
    }

    fun refreshHeaderBadges() {
        val row = headerBadgesRow ?: return
        val state = getState()
        val liveCount = getLiveCookies().size
        val cloudCount = getCloudCookies().size
        val bkCount = getBookmarks().size
        row.removeAllViews()
        fun addPill(label: String) {
            row.addView(UiKit.badge(context, label, Color.WHITE, Color.argb(46, 255, 255, 255), 9).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    rightMargin = dp(6)
                }
            })
        }
        addPill(if (state.desktopView) "Desktop View" else "Mobile View")
        addPill("${if (liveCount > 0) liveCount else cloudCount} Cookies")
        addPill("$bkCount Bookmarks")
    }

    fun open() = openTab(null)
    fun openCookiesTab() = openTab(DrawerTab.COOKIES)
    fun openBookmarksTab() = openTab(DrawerTab.BOOKMARKS)

    private fun openTab(initialTab: DrawerTab?) {
        if (initialTab != null) {
            currentTab = initialTab
            tabSwitcher?.setSelected(initialTab.ordinal, animate = false)
        }
        onRequestLiveCookies()
        refreshHeaderBadges()
        renderTab(animate = false)
        isOpen = true
        rootOverlay.visibility = View.VISIBLE
        scrim.animate().cancel()
        drawerPanel.animate().cancel()
        scrim.animate().alpha(1f).setDuration(220).start()
        drawerPanel.animate()
            .translationX(0f)
            .setDuration(250)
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
            .setDuration(210)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                if (!isOpen) rootOverlay.visibility = View.GONE
            }
            .start()
    }

    fun notifyDataUpdated() {
        refreshHeaderBadges()
        if (isOpen && (currentTab == DrawerTab.COOKIES || currentTab == DrawerTab.BOOKMARKS)) {
            renderTab(animate = false)
        }
    }

    private fun renderTab(animate: Boolean) {
        val next = when (currentTab) {
            DrawerTab.CONTROLS -> buildControlsTab()
            DrawerTab.COOKIES -> buildCookiesTab()
            DrawerTab.BOOKMARKS -> buildBookmarksTab()
            DrawerTab.INFO -> buildInfoTab()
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
            setPadding(dp(14), dp(14), dp(14), dp(22))
        }
        val state = getState()

        col.addView(sectionTitle("View & Navigation"))
        val viewCard = sectionCard()
        viewCard.addView(
            switchRow(
                icon = if (state.desktopView) UiKit.IconKind.DESKTOP else UiKit.IconKind.PHONE,
                fg = UiKit.emerald,
                bg = UiKit.emeraldTint,
                title = "Desktop View",
                subtitleFor = { on -> if (on) "980px desktop layout active" else "Mobile responsive view active" },
                checked = state.desktopView,
            ) { on ->
                onToggleDesktopView(on)
                refreshHeaderBadges()
            },
        )
        viewCard.addView(UiKit.dividerView(context, 4))
        viewCard.addView(
            switchRow(
                icon = UiKit.IconKind.BROWSER,
                fg = UiKit.sky,
                bg = UiKit.skyTint,
                title = "Force Mobile User-Agent",
                subtitleFor = { on -> if (on) "Sending Android Mobile UA header" else "Using synced profile User-Agent" },
                checked = state.forceMobileUa,
            ) { on ->
                onToggleMobileUa(on)
                refreshHeaderBadges()
            },
        )
        viewCard.addView(UiKit.dividerView(context, 4))
        viewCard.addView(
            switchRow(
                icon = UiKit.IconKind.BOOKMARK,
                fg = UiKit.amber,
                bg = UiKit.amberTint,
                title = "Show Bookmarks Bar",
                subtitleFor = { _ -> "${getBookmarks().size} cloud bookmarks synced" },
                checked = state.showBookmarksBar,
            ) { on ->
                onToggleBookmarksBar(on)
            },
        )
        col.addView(viewCard)

        col.addView(sectionTitle("Session Tweaks (Local Only)"))
        col.addView(
            UiKit.text(context, "Changes apply only to this mobile session — desktop sync is untouched.", 11f, UiKit.muted).apply {
                setPadding(dp(2), 0, 0, dp(8))
            },
        )
        val tweaksCard = sectionCard()

        val rtcModes = listOf("based_on_ip", "disable", "real")
        val rtcIdx = rtcModes.indexOf(state.webrtcMode).coerceAtLeast(0)
        tweaksCard.addView(UiKit.text(context, "WebRTC Protection", 12.5f, UiKit.ink, bold = true).apply {
            setPadding(dp(2), dp(6), 0, dp(6))
        })
        tweaksCard.addView(
            UiKit.AnimatedPillSwitch(context, listOf("Masked", "Off", "Real IP"), rtcIdx) { idx ->
                state.webrtcMode = rtcModes[idx]
                onTweaksUpdated(true)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)).apply {
                    bottomMargin = dp(8)
                }
            },
        )
        tweaksCard.addView(UiKit.dividerView(context, 4))
        tweaksCard.addView(
            switchRow(
                icon = UiKit.IconKind.GLOBE,
                fg = UiKit.violet,
                bg = UiKit.violetTint,
                title = "Geolocation Spoofing",
                subtitleFor = { on -> if (on) "Allows profile coordinates" else "Blocks site location requests" },
                checked = state.geoEnabled,
            ) { on ->
                state.geoEnabled = on
                onTweaksUpdated(true)
            },
        )
        tweaksCard.addView(UiKit.dividerView(context, 4))
        tweaksCard.addView(
            switchRow(
                icon = UiKit.IconKind.SHIELD,
                fg = UiKit.emerald,
                bg = UiKit.emeraldTint,
                title = "Canvas Fingerprint Noise",
                subtitleFor = { on -> if (on) "Per-profile canvas readback noise ON" else "Canvas fingerprint noise OFF" },
                checked = state.canvasNoise,
            ) { on ->
                state.canvasNoise = on
                onTweaksUpdated(true)
            },
        )
        tweaksCard.addView(UiKit.dividerView(context, 4))
        tweaksCard.addView(
            switchRow(
                icon = UiKit.IconKind.SLIDERS,
                fg = UiKit.sky,
                bg = UiKit.skyTint,
                title = "Audio Fingerprint Noise",
                subtitleFor = { on -> if (on) "Per-profile AudioBuffer noise ON" else "Audio noise OFF" },
                checked = state.audioNoise,
            ) { on ->
                state.audioNoise = on
                onTweaksUpdated(true)
            },
        )
        tweaksCard.addView(UiKit.dividerView(context, 4))
        tweaksCard.addView(
            switchRow(
                icon = UiKit.IconKind.CPU,
                fg = UiKit.amber,
                bg = UiKit.amberTint,
                title = "JavaScript Execution",
                subtitleFor = { on -> if (on) "Page JavaScript engine enabled" else "JavaScript execution disabled" },
                checked = state.allowJavascript,
            ) { on ->
                state.allowJavascript = on
                onTweaksUpdated(true)
            },
        )
        tweaksCard.addView(UiKit.dividerView(context, 4))
        tweaksCard.addView(
            switchRow(
                icon = UiKit.IconKind.LOCK,
                fg = UiKit.rose,
                bg = UiKit.roseTint,
                title = "Tracking Protection",
                subtitleFor = { on -> if (on) "Mozilla ETP shield ON" else "ETP off (recommended for FB/SSO)" },
                checked = state.trackingProtection,
            ) { on ->
                state.trackingProtection = on
                onTweaksUpdated(true)
            },
        )
        col.addView(tweaksCard)

        col.addView(sectionTitle("Quick Actions"))
        val actionsCard = sectionCard()
        actionsCard.addView(actionRow(UiKit.IconKind.HOME, UiKit.emerald, UiKit.emeraldTint, "Open Start URL") {
            close()
            onOpenStartUrl()
        })
        actionsCard.addView(UiKit.dividerView(context, 4))
        actionsCard.addView(actionRow(UiKit.IconKind.SYNC, UiKit.sky, UiKit.skyTint, "Re-Sync Cloud Cookies & Bookmarks") {
            close()
            onRefreshCloudSync()
        })
        actionsCard.addView(UiKit.dividerView(context, 4))
        actionsCard.addView(actionRow(UiKit.IconKind.BELL, UiKit.violet, UiKit.violetTint, "Inspect Launch Logs") {
            close()
            onOpenLogs()
        })
        col.addView(actionsCard)

        scroll.addView(col)
        return scroll
    }

    private fun buildCookiesTab(): View {
        val wrap = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }

        val liveList = getLiveCookies()
        val cloudList = getCloudCookies()

        val summaryCard = sectionCard().apply {
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val topStats = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topStats.addView(UiKit.pastelBadgeIcon(context, UiKit.IconKind.COOKIE, UiKit.emerald, UiKit.emeraldTint, 36, 18, true))
        topStats.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, dp(6), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(UiKit.text(context, "Live: ${liveList.size} • Cloud: ${cloudList.size}", 13.5f, UiKit.ink, bold = true))
            addView(UiKit.text(context, "Store: ${getStoreLabel().ifBlank { "firefox-default" }}", 11f, UiKit.muted))
        })
        val eyeBtn = UiKit.iconCircleButton(
            context,
            UiKit.IconKind.EYE,
            iconColor = if (revealCookieValues) UiKit.emerald else UiKit.muted,
            bgColor = if (revealCookieValues) UiKit.emeraldTint else UiKit.cardAlt,
            strokeColor = if (revealCookieValues) UiKit.emeraldBorder else UiKit.border,
            sizeDp = 34,
            iconDp = 16,
        ) {
            revealCookieValues = !revealCookieValues
            renderTab(animate = false)
        }
        topStats.addView(eyeBtn)
        topStats.addView(
            UiKit.iconCircleButton(context, UiKit.IconKind.RELOAD, UiKit.sky, UiKit.skyTint, Color.TRANSPARENT, 34, 15) {
                onRequestLiveCookies()
                Toast.makeText(context, "Refreshing live cookie jar...", Toast.LENGTH_SHORT).show()
            }.apply {
                (layoutParams as LinearLayout.LayoutParams).leftMargin = dp(6)
            },
        )
        summaryCard.addView(topStats)

        val sourceSwitch = UiKit.AnimatedPillSwitch(
            context,
            listOf("Live Jar (${liveList.size})", "Cloud (${cloudList.size})"),
            if (showLiveCookies) 0 else 1,
        ) { idx ->
            showLiveCookies = idx == 0
            renderTab(animate = false)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36)).apply {
                topMargin = dp(10)
            }
        }
        summaryCard.addView(sourceSwitch)
        wrap.addView(summaryCard)

        val searchBox = UiKit.input(context, "Search domain or cookie name...", cookieSearch).apply {
            background = UiKit.rounded(context, UiKit.cardBg, UiKit.border, 14, 1)
            setPadding(dp(12), dp(9), dp(12), dp(9))
        }
        wrap.addView(searchBox)

        val listScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                topMargin = dp(10)
            }
        }
        val listCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        listScroll.addView(listCol)
        wrap.addView(listScroll)

        fun populateCookies() {
            listCol.removeAllViews()
            val rawList = if (showLiveCookies) liveList else cloudList
            val q = cookieSearch.trim().lowercase(Locale.US)
            val filtered = if (q.isBlank()) rawList else rawList.filter {
                it.name.lowercase(Locale.US).contains(q) || it.domain.lowercase(Locale.US).contains(q)
            }
            if (filtered.isEmpty()) {
                listCol.addView(
                    UiKit.text(
                        context,
                        if (rawList.isEmpty()) "No cookies found in this view yet." else "No cookies match \"$cookieSearch\".",
                        12.5f,
                        UiKit.muted,
                    ).apply {
                        gravity = Gravity.CENTER
                        setPadding(dp(12), dp(28), dp(12), dp(28))
                    },
                )
                return
            }
            filtered.take(150).forEach { cookie ->
                listCol.addView(buildCookieCard(cookie))
            }
            if (filtered.size > 150) {
                listCol.addView(UiKit.text(context, "Showing first 150 of ${filtered.size} cookies. Narrow with search.", 11f, UiKit.muted).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(6), 0, dp(14))
                })
            }
        }

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                cookieSearch = s?.toString().orEmpty()
                populateCookies()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        populateCookies()
        return wrap
    }

    private fun buildCookieCard(cookie: CookieInspectorItem): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.glassCard(context, 15)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            }
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(UiKit.text(context, cookie.name, 13f, UiKit.ink, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(UiKit.badge(context, cookie.domain.ifBlank { "host" }, UiKit.emerald, UiKit.emeraldTint, 8))
        card.addView(header)

        val previewVal = if (revealCookieValues) {
            cookie.value.ifBlank { "(empty)" }
        } else {
            "•••••••••••• (${cookie.value.length} chars) • tap eye above"
        }
        val valView = UiKit.text(context, previewVal, 11f, if (revealCookieValues) UiKit.inkSoft else UiKit.subtleText, mono = true).apply {
            maxLines = if (revealCookieValues) 3 else 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(5), 0, dp(6))
        }
        card.addView(valView)

        val flags = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        fun addFlag(label: String, fg: Int, bg: Int) {
            flags.addView(UiKit.badge(context, label, fg, bg, 7).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    rightMargin = dp(5)
                }
            })
        }
        if (cookie.httpOnly) addFlag("HttpOnly", UiKit.violet, UiKit.violetTint)
        if (cookie.secure) addFlag("Secure", UiKit.emerald, UiKit.emeraldTint)
        if (cookie.sameSite.isNotBlank()) addFlag(cookie.sameSite, UiKit.sky, UiKit.skyTint)
        val expText = if (cookie.session || cookie.expirationDate <= 0.0) {
            "Session"
        } else {
            runCatching {
                SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date((cookie.expirationDate * 1000.0).toLong()))
            }.getOrElse { "Persistent" }
        }
        addFlag(expText, UiKit.slate, UiKit.slateTint)
        card.addView(flags)

        if (revealCookieValues) {
            UiKit.attachPressScale(card)
            card.setOnClickListener {
                val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cb.setPrimaryClip(ClipData.newPlainText("Cookie ${cookie.name}", "${cookie.name}=${cookie.value}"))
                Toast.makeText(context, "Copied ${cookie.name}", Toast.LENGTH_SHORT).show()
            }
        }
        return card
    }

    private fun buildBookmarksTab(): View {
        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(22))
        }
        val bookmarks = getBookmarks()

        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), 0, dp(2), dp(10))
        }
        headerRow.addView(UiKit.text(context, "Cloud Bookmarks (${bookmarks.size})", 14.5f, UiKit.ink, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        headerRow.addView(
            UiKit.softButton(context, "Sync", UiKit.emerald, UiKit.emeraldTint).apply {
                minHeight = dp(34)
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
                    "No cloud bookmarks found in this profile's sync package or metadata yet.\n\nBookmarks saved on HS Browser PC sync here automatically.",
                    12.5f,
                    UiKit.muted,
                ).apply { setPadding(dp(4), dp(8), dp(4), dp(8)) },
            )
            col.addView(emptyCard)
        } else {
            val listCard = sectionCard()
            bookmarks.forEachIndexed { idx, bk ->
                if (idx > 0) listCard.addView(UiKit.dividerView(context, 4))
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(2), dp(10), dp(2), dp(10))
                    UiKit.attachPressScale(this)
                    setOnClickListener {
                        close()
                        onNavigateBookmark(bk)
                    }
                }
                row.addView(UiKit.pastelBadgeIcon(context, UiKit.IconKind.STAR, UiKit.amber, UiKit.amberTint, 36, 17, true))
                row.addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(10), 0, dp(8), 0)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    addView(UiKit.text(context, bk.name, 13.5f, UiKit.ink, bold = true).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    })
                    addView(UiKit.text(context, bk.url, 11f, UiKit.muted).apply {
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(0, dp(2), 0, 0)
                    })
                })
                if (bk.folder.isNotBlank()) {
                    row.addView(UiKit.badge(context, bk.folder, UiKit.slate, UiKit.slateTint, 8))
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

    private fun buildInfoTab(): View {
        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(22))
        }
        val profile = getProfile()
        val state = getState()

        val card = sectionCard()
        val rows = listOf(
            "Route" to profile.routeLabel,
            "Proxy Auth" to if (profile.hasProxyAuth) "Credentials configured" else "None",
            "Active View" to if (state.desktopView) "Desktop (980px)" else "Mobile (Responsive)",
            "User-Agent" to if (state.forceMobileUa) "Android Mobile UA override" else profile.userAgent,
            "Language" to "${profile.language} (${profile.languagesMode})",
            "Timezone" to profile.tzLabel,
            "Geolocation" to if (state.geoEnabled) profile.geoLabel else "Blocked",
            "WebRTC" to state.webrtcMode,
            "Screen / DPR" to "${profile.screenLabel} @ ${profile.pixelRatio}x",
            "CPU / RAM" to "${profile.cpuCores} cores • ${profile.deviceMemory} GB",
            "Notes" to profile.notes.ifBlank { "—" },
            "Profile ID" to profile.id,
        )
        rows.forEachIndexed { idx, (label, value) ->
            if (idx > 0) card.addView(UiKit.dividerView(context, 2))
            val r = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(2), dp(8), dp(2), dp(8))
            }
            r.addView(UiKit.text(context, label, 10.5f, UiKit.muted, bold = true))
            r.addView(UiKit.text(context, value, 12.5f, UiKit.ink).apply {
                setTextIsSelectable(true)
                setPadding(0, dp(2), 0, 0)
            })
            card.addView(r)
        }
        col.addView(card)

        scroll.addView(col)
        return scroll
    }

    private fun sectionTitle(label: String): TextView =
        UiKit.text(context, label, 13.5f, UiKit.ink, bold = true).apply {
            setPadding(dp(4), dp(8), 0, dp(8))
        }

    private fun sectionCard(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = UiKit.glassCard(context, 18)
        elevation = dp(2).toFloat()
        setPadding(dp(12), dp(6), dp(12), dp(6))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(10)
        }
    }

    private fun switchRow(
        icon: UiKit.IconKind,
        fg: Int,
        bg: Int,
        title: String,
        subtitleFor: (Boolean) -> String,
        checked: Boolean,
        onChanged: (Boolean) -> Unit,
    ): LinearLayout {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(10), dp(2), dp(10))
        }
        row.addView(UiKit.pastelBadgeIcon(context, icon, fg, bg, 36, 17, true))
        val subTv = UiKit.text(context, subtitleFor(checked), 11f, UiKit.muted).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(2), 0, 0)
        }
        row.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(UiKit.text(context, title, 13.5f, UiKit.ink, bold = true))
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
        fg: Int,
        bg: Int,
        title: String,
        onClick: () -> Unit,
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(10), dp(2), dp(10))
            UiKit.attachPressScale(this)
            setOnClickListener { onClick() }
            addView(UiKit.pastelBadgeIcon(context, icon, fg, bg, 34, 16, true))
            addView(UiKit.text(context, title, 13f, UiKit.ink, medium = true).apply {
                setPadding(dp(10), 0, dp(8), 0)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(ImageView(context).apply {
                setImageDrawable(UiKit.vectorIcon(context, UiKit.IconKind.CHEVRON_RIGHT, UiKit.subtleText, 15))
            })
        }
    }

    private fun dp(value: Int): Int = UiKit.dp(context, value)
}
