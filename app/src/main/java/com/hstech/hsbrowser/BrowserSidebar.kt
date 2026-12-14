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

        // Clean Apple White Frosted Drawer Header
        val headerInner = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(248, 255, 255, 255))
            setPadding(dp(16), dp(14), dp(16), dp(12))
        }
        headerInner.addView(buildHeaderBlock())

        tabSwitcher = UiKit.AnimatedPillSwitch(
            context,
            listOf("Controls", "Cookies", "Bookmarks", "Info"),
            currentTab.ordinal,
            textSizeSp = 11.5f,
        ) { idx ->
            currentTab = DrawerTab.entries[idx]
            if (currentTab == DrawerTab.COOKIES) onRequestLiveCookies()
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
        val liveCount = getLiveCookies().size
        val cloudCount = getCloudCookies().size
        val bkCount = getBookmarks().size
        row.removeAllViews()
        fun addPill(label: String, fg: Int, bg: Int) {
            row.addView(UiKit.badge(context, label, fg, bg, 100).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    rightMargin = dp(6)
                }
            })
        }
        addPill(if (state.desktopView) "Desktop" else "Mobile", UiKit.emerald, UiKit.emeraldTint)
        addPill("${if (liveCount > 0) liveCount else cloudCount} Cookies", UiKit.inkSoft, UiKit.fieldFill)
        addPill("$bkCount Bookmarks", UiKit.inkSoft, UiKit.fieldFill)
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
                subtitleFor = { on -> if (on) "980px desktop layout" else "Mobile responsive view" },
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
                title = "Force Mobile User-Agent",
                subtitleFor = { on -> if (on) "Android Mobile UA" else "Synced desktop profile UA" },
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
                subtitleFor = { _ -> "${getBookmarks().size} cloud bookmarks synced" },
                checked = state.showBookmarksBar,
            ) { on ->
                onToggleBookmarksBar(on)
            },
        )
        col.addView(viewCard)

        col.addView(sectionTitle("LOCAL SESSION TWEAKS"))
        col.addView(
            UiKit.text(context, "Applies locally only — desktop cloud sync stays untouched.", 11.5f, UiKit.muted).apply {
                setPadding(dp(12), 0, dp(4), dp(8))
            },
        )
        val tweaksCard = sectionCard()

        val rtcModes = listOf("based_on_ip", "disable", "real")
        val rtcIdx = rtcModes.indexOf(state.webrtcMode).coerceAtLeast(0)
        tweaksCard.addView(
            UiKit.text(context, "WebRTC Protection", 13.5f, UiKit.ink, medium = true).apply {
                setPadding(dp(14), dp(12), dp(14), dp(8))
            },
        )
        tweaksCard.addView(
            UiKit.AnimatedPillSwitch(context, listOf("Masked", "Off", "Real IP"), rtcIdx, textSizeSp = 12f) { idx ->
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
                title = "Geolocation Spoofing",
                subtitleFor = { on -> if (on) "Profile coordinates active" else "Site location blocked" },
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
                title = "Canvas Fingerprint Noise",
                subtitleFor = { on -> if (on) "Readback noise ON" else "Noise OFF" },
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
                title = "Audio Fingerprint Noise",
                subtitleFor = { on -> if (on) "AudioBuffer noise ON" else "Noise OFF" },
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
                title = "JavaScript Execution",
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
                title = "Tracking Protection",
                subtitleFor = { on -> if (on) "Mozilla ETP shield ON" else "Off (recommended for SSO)" },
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
        actionsCard.addView(actionRow(UiKit.IconKind.SYNC, UiKit.sky, "Re-Sync Cookies & Bookmarks") {
            close()
            onRefreshCloudSync()
        })
        actionsCard.addView(UiKit.insetDividerView(context, 56))
        actionsCard.addView(actionRow(UiKit.IconKind.BELL, UiKit.violet, "Launch Logs") {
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
        topStats.addView(UiKit.iosSettingsIcon(context, UiKit.IconKind.COOKIE, UiKit.emerald, 32, 17))
        topStats.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, dp(6), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(UiKit.text(context, "Live: ${liveList.size} • Cloud: ${cloudList.size}", 14f, UiKit.ink, bold = true))
            addView(UiKit.text(context, "Store: ${getStoreLabel().ifBlank { "firefox-default" }}", 11.5f, UiKit.muted))
        })
        val eyeBtn = UiKit.iconCircleButton(
            context,
            UiKit.IconKind.EYE,
            iconColor = if (revealCookieValues) Color.WHITE else UiKit.muted,
            bgColor = if (revealCookieValues) UiKit.emerald else UiKit.fieldFill,
            strokeColor = Color.TRANSPARENT,
            sizeDp = 32,
            iconDp = 15,
        ) {
            revealCookieValues = !revealCookieValues
            renderTab(animate = false)
        }
        topStats.addView(eyeBtn)
        topStats.addView(
            UiKit.iconCircleButton(context, UiKit.IconKind.RELOAD, UiKit.sky, UiKit.skyTint, Color.TRANSPARENT, 32, 14) {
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
            textSizeSp = 12f,
        ) { idx ->
            showLiveCookies = idx == 0
            renderTab(animate = false)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34)).apply {
                topMargin = dp(10)
            }
        }
        summaryCard.addView(sourceSwitch)
        wrap.addView(summaryCard)

        val (searchRow, searchInput) = UiKit.searchBar(context, "Search domain or cookie name...", cookieSearch)
        wrap.addView(searchRow)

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
                        if (rawList.isEmpty()) "No cookies found yet." else "No cookies match \"$cookieSearch\".",
                        13f,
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
                listCol.addView(UiKit.text(context, "Showing first 150 of ${filtered.size}. Narrow with search.", 11.5f, UiKit.muted).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(6), 0, dp(14))
                })
            }
        }

        searchInput.addTextChangedListener(object : TextWatcher {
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
            background = UiKit.groupedCard(context, 13)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            }
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(UiKit.text(context, cookie.name, 13.5f, UiKit.ink, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(UiKit.badge(context, cookie.domain.ifBlank { "host" }, UiKit.emerald, UiKit.emeraldTint, 100))
        card.addView(header)

        val previewVal = if (revealCookieValues) {
            cookie.value.ifBlank { "(empty)" }
        } else {
            "•••••••••••• (${cookie.value.length} chars)"
        }
        val valView = UiKit.text(context, previewVal, 11f, if (revealCookieValues) UiKit.inkSoft else UiKit.muted, mono = true).apply {
            maxLines = if (revealCookieValues) 3 else 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(5), 0, dp(6))
        }
        card.addView(valView)

        val flags = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        fun addFlag(label: String, fg: Int, bg: Int) {
            flags.addView(UiKit.badge(context, label, fg, bg, 100).apply {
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
        addFlag(expText, UiKit.inkSoft, UiKit.fieldFill)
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

    private fun buildInfoTab(): View {
        val scroll = ScrollView(context).apply { isVerticalScrollBarEnabled = false }
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(24))
        }
        val profile = getProfile()
        val state = getState()

        col.addView(sectionTitle("SESSION ENVIRONMENT"))
        val card = sectionCard()
        val rows = listOf(
            "Route" to profile.routeLabel,
            "Proxy Auth" to if (profile.hasProxyAuth) "Configured" else "None",
            "Active View" to if (state.desktopView) "Desktop (980px)" else "Mobile (Responsive)",
            "User-Agent" to if (state.forceMobileUa) "Android Mobile UA" else profile.userAgent,
            "Language" to "${profile.language} (${profile.languagesMode})",
            "Timezone" to profile.tzLabel,
            "Geolocation" to if (state.geoEnabled) profile.geoLabel else "Blocked",
            "WebRTC" to state.webrtcMode,
            "Screen / DPR" to "${profile.screenLabel} @ ${profile.pixelRatio}x",
            "Hardware" to "${profile.cpuCores} cores • ${profile.deviceMemory} GB",
            "Notes" to profile.notes.ifBlank { "—" },
            "Profile ID" to profile.id,
        )
        rows.forEachIndexed { idx, (label, value) ->
            if (idx > 0) card.addView(UiKit.insetDividerView(context, 14))
            val r = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(10), dp(14), dp(10))
            }
            r.addView(UiKit.text(context, label, 11f, UiKit.muted, medium = true))
            r.addView(UiKit.text(context, value, 13.5f, UiKit.ink).apply {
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
