package com.hstech.hsbrowser

import android.Manifest
import android.app.AlertDialog
import android.app.Dialog
import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.MediaStore
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.webkit.MimeTypeMap
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.StorageController
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.WebResponse
import java.io.File
import java.io.FileOutputStream
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

class BrowserActivity : AppCompatActivity() {
    private data class BrowserTab(
        val id: Long,
        val session: GeckoSession,
        var title: String = "New Tab",
        var url: String = "",
        var canGoBack: Boolean = false,
        var canGoForward: Boolean = false,
        var progress: Int = 0,
    )

    private lateinit var profile: Profile
    private lateinit var geckoView: GeckoView
    private var session: GeckoSession? = null
    private val tabs = mutableListOf<BrowserTab>()
    private var activeTabIndex: Int = -1
    private var nextTabSeq: Long = 1L
    private var bridgeExtension: WebExtension? = null
    private var activeRuntime: GeckoRuntime? = null

    private lateinit var urlBox: EditText
    private lateinit var progress: ProgressBar
    private lateinit var titleText: TextView
    private lateinit var subtitleText: TextView
    private lateinit var statusPill: TextView
    private lateinit var viewModePill: TextView
    private lateinit var tabCountText: TextView
    private lateinit var tabCountBtn: FrameLayout
    private lateinit var tabStripScroll: HorizontalScrollView
    private lateinit var tabStripRow: LinearLayout
    private lateinit var backNavBtn: FrameLayout
    private lateinit var forwardNavBtn: FrameLayout
    private lateinit var bookmarksBarScroll: HorizontalScrollView
    private lateinit var bookmarksBarRow: LinearLayout
    private lateinit var loadingOverlay: FrameLayout
    private lateinit var loadingStatus: TextView
    private lateinit var sidebar: BrowserSidebar

    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val downloadExecutor = Executors.newCachedThreadPool()
    private val myLaunchId: Long = System.nanoTime()

    private var cookiePayload: JSONArray = JSONArray()
    private var cloudCookiesList: List<CookieInspectorItem> = emptyList()
    private var liveCookiesList: List<CookieInspectorItem> = emptyList()
    private var bookmarks: List<BookmarkItem> = emptyList()
    private var activeStoreLabel: String = "firefox-default"
    private lateinit var tweaksState: BrowserTweaksState
    private var startLoaded = false
    private var bookmarksBarForcedByUser = false
    private var sessionPushSent = false
    private var fpRegistered = false
    private var canGoBack = false
    private var canGoForward = false

    private var pendingAndroidPermCallback: GeckoSession.PermissionDelegate.Callback? = null
    private val androidPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
            val cb = pendingAndroidPermCallback
            pendingAndroidPermCallback = null
            if (cb != null) {
                val allGranted = results.isNotEmpty() && results.values.all { it }
                if (allGranted) cb.grant() else cb.reject()
            }
        }

    private var pendingFilePrompt: GeckoSession.PromptDelegate.FilePrompt? = null
    private var pendingFileResult: GeckoResult<GeckoSession.PromptDelegate.PromptResponse>? = null
    private val filePickerLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { activityResult ->
            val prompt = pendingFilePrompt
            val result = pendingFileResult
            pendingFilePrompt = null
            pendingFileResult = null
            if (prompt == null || result == null) return@registerForActivityResult
            if (activityResult.resultCode != RESULT_OK || activityResult.data == null) {
                log("UPLOAD", "File picker cancelled resultCode=${activityResult.resultCode}")
                result.complete(prompt.dismiss())
                return@registerForActivityResult
            }
            val uris = extractUrisFromIntent(activityResult.data!!)
            if (uris.isEmpty()) {
                log("UPLOAD", "File picker returned empty URI list")
                result.complete(prompt.dismiss())
                return@registerForActivityResult
            }
            uris.forEach { uri ->
                runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            }
            log("UPLOAD", "Selected ${uris.size} file(s) for upload promptType=${prompt.type}")
            val response = if (prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE) {
                prompt.confirm(this, uris)
            } else {
                prompt.confirm(this, uris.first())
            }
            result.complete(response)
        }

    private val fallbackRunnable = Runnable {
        log("COOKIES", "Fallback timer fired startLoaded=$startLoaded")
        if (!startLoaded && !isFinishing && !isDestroyed) {
            showLoading("Opening profile...")
            loadStartOnce()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }

        synchronized(BrowserActivity::class.java) {
            pendingKillRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingKillRunnable = null
            activeActivityCount++
            currentLaunchId = myLaunchId
        }

        val raw = intent.getStringExtra("profile")?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
        profile = ProfileParser.fromRaw(raw)
        tweaksState = BrowserTweaksState(
            desktopView = false,
            forceMobileUa = false,
            showBookmarksBar = true,
            allowJavascript = true,
            trackingProtection = false,
            webrtcMode = profile.effectiveWebRtc,
            geoEnabled = profile.geoEnabled && profile.geoMode != "block",
            canvasNoise = profile.canvasNoise,
            audioNoise = profile.audioNoise,
        )
        log("BROWSER", "BrowserActivity onCreate profileId=${profile.id} name=${profile.name} launchId=$myLaunchId")

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    ::sidebar.isInitialized && sidebar.isOpen -> sidebar.close()
                    canGoBack && session != null -> session?.goBack()
                    tabs.size > 1 && activeTabIndex in tabs.indices -> closeTab(activeTabIndex)
                    else -> confirmCloseSession()
                }
            }
        })

        buildUi()
        beginLaunchPipeline()
    }

    private fun confirmCloseSession() {
        UiKit.showConfirmDialog(
            context = this,
            title = "Close Browser Session?",
            message = "Do you want to close ${profile.name} and return to profiles?",
            confirmLabel = "Yes",
            cancelLabel = "No",
            destructive = true,
        ) {
            finish()
        }
    }

    private fun buildUi() {
        val outerRoot = FrameLayout(this).apply {
            setBackgroundColor(UiKit.bgCanvas)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        // Apple Safari-inspired Frosted Translucent Header Chrome
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(248, 255, 255, 255))
            elevation = dp(2).toFloat()
            setPadding(dp(12), dp(8), dp(12), dp(6))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        val navRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val menuBtn = UiKit.iconCircleButton(
            this,
            UiKit.IconKind.MENU,
            UiKit.ink,
            UiKit.fieldFill,
            Color.TRANSPARENT,
            34,
            16,
        ) {
            sidebar.open()
        }

        backNavBtn = UiKit.iconCircleButton(this, UiKit.IconKind.BACK, UiKit.ink, UiKit.fieldFill, Color.TRANSPARENT, 32, 15) {
            if (canGoBack) session?.goBack()
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).leftMargin = dp(6)
        }
        forwardNavBtn = UiKit.iconCircleButton(this, UiKit.IconKind.FORWARD, UiKit.ink, UiKit.fieldFill, Color.TRANSPARENT, 32, 15) {
            if (canGoForward) session?.goForward()
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).leftMargin = dp(5)
        }
        updateHistoryButtons()

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, dp(6), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleText = UiKit.text(this, profile.name, 14.5f, UiKit.ink, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        subtitleText = UiKit.text(this, "Preparing session...", 11f, UiKit.muted).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        titleCol.addView(titleText)
        titleCol.addView(subtitleText)

        viewModePill = UiKit.badge(this, "Mobile", UiKit.emerald, UiKit.emeraldTint, 100).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28)).apply {
                rightMargin = dp(5)
            }
            UiKit.attachPressScale(this)
            setOnClickListener {
                applyViewportMode(!tweaksState.desktopView)
            }
        }
        tabCountText = TextView(this).apply {
            text = "1"
            textSize = 11.5f
            setTextColor(UiKit.ink)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            includeFontPadding = false
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER)
        }
        tabCountBtn = FrameLayout(this).apply {
            background = UiKit.rounded(this@BrowserActivity, UiKit.fieldFill, UiKit.inkSoft, 7, 1)
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(26)).apply {
                rightMargin = dp(5)
            }
            addView(tabCountText)
            UiKit.attachPressScale(this)
            setOnClickListener { showTabsSheet() }
        }
        val reloadBtn = UiKit.iconCircleButton(this, UiKit.IconKind.RELOAD, UiKit.emerald, UiKit.emeraldTint, Color.TRANSPARENT, 30, 14) {
            session?.reload()
        }
        val closeBtn = UiKit.iconCircleButton(this, UiKit.IconKind.CLOSE, UiKit.rose, UiKit.roseTint, Color.TRANSPARENT, 30, 13) {
            confirmCloseSession()
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).leftMargin = dp(5)
        }

        navRow.addView(menuBtn)
        navRow.addView(backNavBtn)
        navRow.addView(forwardNavBtn)
        navRow.addView(titleCol)
        navRow.addView(viewModePill)
        navRow.addView(tabCountBtn)
        navRow.addView(reloadBtn)
        navRow.addView(closeBtn)
        topBar.addView(navRow)

        val urlRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        urlBox = EditText(this).apply {
            setText(profile.startUrl)
            textSize = 13.5f
            setTextColor(UiKit.ink)
            setHintTextColor(UiKit.muted)
            hint = "Search or enter website name"
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_GO
            background = UiKit.rounded(this@BrowserActivity, UiKit.trackFill, Color.TRANSPARENT, 11, 0)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f)
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_GO) {
                    loadUrl(text.toString())
                    true
                } else false
            }
        }
        statusPill = UiKit.badge(this, profile.routeLabel, UiKit.emerald, UiKit.emeraldTint, 100).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(30)).apply {
                leftMargin = dp(8)
            }
            UiKit.attachPressScale(this)
            setOnClickListener { sidebar.open() }
        }
        urlRow.addView(urlBox)
        urlRow.addView(statusPill)
        topBar.addView(urlRow)

        // Chrome-style Horizontal Multi-Tab Strip
        tabStripRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        tabStripScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, dp(7), 0, 0)
            addView(tabStripRow)
        }
        topBar.addView(tabStripScroll)
        renderTabStrip()

        bookmarksBarRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        bookmarksBarScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            setPadding(0, dp(7), 0, 0)
            addView(bookmarksBarRow)
        }
        topBar.addView(bookmarksBarScroll)

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            progressTintList = android.content.res.ColorStateList.valueOf(UiKit.emerald)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2)).apply {
                topMargin = dp(6)
            }
        }
        topBar.addView(progress)
        root.addView(topBar)
        root.addView(UiKit.dividerView(this))

        val browserWrap = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            setBackgroundColor(Color.WHITE)
        }
        geckoView = GeckoView(this).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        browserWrap.addView(geckoView)

        loadingOverlay = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        loadingOverlay.addView(
            UiKit.AmbientBackdropView(this, topBias = true),
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        val loadingCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = UiKit.groupedCard(this@BrowserActivity, 20)
            setPadding(dp(24), dp(24), dp(24), dp(22))
            elevation = dp(4).toFloat()
            layoutParams = FrameLayout.LayoutParams(dp(290), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        }
        loadingCard.addView(UiKit.spinner(this, 40))
        loadingStatus = UiKit.text(this, "Preparing profile...", 15.5f, UiKit.ink, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, 0)
        }
        loadingCard.addView(loadingStatus)
        loadingCard.addView(UiKit.badge(this, profile.name, UiKit.emerald, UiKit.emeraldTint, 100).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10)
            }
        })
        loadingOverlay.addView(loadingCard)
        browserWrap.addView(loadingOverlay)
        root.addView(browserWrap)

        sidebar = BrowserSidebar(
            context = this,
            getProfile = { profile },
            getState = { tweaksState },
            getBookmarks = { bookmarks },
            getCloudCookies = { cloudCookiesList },
            getLiveCookies = { liveCookiesList },
            getStoreLabel = { activeStoreLabel },
            onToggleDesktopView = { on -> applyViewportMode(on) },
            onToggleMobileUa = { on -> applyMobileUa(on) },
            onToggleBookmarksBar = { on ->
                tweaksState.showBookmarksBar = on
                bookmarksBarForcedByUser = on
                renderBookmarksBar()
            },
            onTweaksUpdated = { reload -> applyLiveTweaks(reload) },
            onRequestLiveCookies = { requestLiveCookies() },
            onNavigateBookmark = { bk -> loadUrl(bk.url) },
            onRefreshCloudSync = { refreshCloudSync() },
            onOpenStartUrl = { loadUrl(profile.startUrl) },
        )

        outerRoot.addView(root)
        outerRoot.addView(sidebar.rootOverlay)
        setContentView(outerRoot)
        UiKit.applySystemInsets(topBar, browserWrap)
        UiKit.animateIn(loadingCard, 30)
    }

    private fun renderBookmarksBar() {
        if (!::bookmarksBarScroll.isInitialized) return
        val shouldShow = tweaksState.showBookmarksBar && (bookmarks.isNotEmpty() || bookmarksBarForcedByUser)
        if (!shouldShow) {
            bookmarksBarScroll.visibility = View.GONE
            return
        }
        bookmarksBarRow.removeAllViews()
        bookmarks.forEach { bk ->
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = UiKit.rounded(this@BrowserActivity, UiKit.fieldFill, Color.TRANSPARENT, 100, 0)
                setPadding(dp(10), dp(4), dp(11), dp(4))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28)).apply {
                    rightMargin = dp(6)
                }
                addView(ImageView(this@BrowserActivity).apply {
                    setImageDrawable(UiKit.vectorIcon(this@BrowserActivity, UiKit.IconKind.STAR, UiKit.amber, 12))
                    layoutParams = LinearLayout.LayoutParams(dp(12), dp(12)).apply { rightMargin = dp(5) }
                })
                addView(UiKit.text(this@BrowserActivity, bk.name, 12f, UiKit.ink, medium = true).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                UiKit.attachPressScale(this)
                setOnClickListener { loadUrl(bk.url) }
            }
            bookmarksBarRow.addView(chip)
        }
        if (bookmarks.isEmpty()) {
            bookmarksBarRow.addView(
                UiKit.text(this, "No cloud bookmarks", 12f, UiKit.muted).apply {
                    setPadding(dp(4), 0, dp(8), 0)
                },
            )
        }
        val allChip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiKit.rounded(this@BrowserActivity, UiKit.emeraldTint, Color.TRANSPARENT, 100, 0)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28))
            addView(ImageView(this@BrowserActivity).apply {
                setImageDrawable(UiKit.vectorIcon(this@BrowserActivity, UiKit.IconKind.BOOKMARK, UiKit.emerald, 12))
                layoutParams = LinearLayout.LayoutParams(dp(12), dp(12)).apply { rightMargin = dp(4) }
            })
            addView(
                UiKit.text(
                    this@BrowserActivity,
                    if (bookmarks.isEmpty()) "Sync" else "All (${bookmarks.size})",
                    11.5f,
                    UiKit.emerald,
                    bold = true,
                ),
            )
            UiKit.attachPressScale(this)
            setOnClickListener { sidebar.openBookmarksTab() }
        }
        bookmarksBarRow.addView(allChip)
        if (bookmarksBarScroll.visibility != View.VISIBLE) {
            bookmarksBarScroll.visibility = View.VISIBLE
            UiKit.animateIn(bookmarksBarScroll, 0, 5)
        }
    }

    private fun beginLaunchPipeline() {
        val hasAuto = profile.timezoneMode == "auto" || profile.languagesMode == "auto" || profile.geolocationMode == "auto"
        showLoading(if (hasAuto) "Resolving current IP region..." else "Loading cloud cookies & bookmarks...")

        executor.execute {
            val resolved = AutoGeoResolver.resolveForLaunch(this, profile)
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    profile = resolved
                    statusPill.text = resolved.routeLabel
                    subtitleText.text = "${resolved.tzLabel} • ${resolved.language}"
                    if (hasAuto) showLoading("Loading cloud cookies & bookmarks...")
                }
            }
            val bundle = runCatching { ApiClient(this).syncDataForProfile(resolved) }
                .onFailure {
                    log("SYNC", "syncDataForProfile failed: ${it.javaClass.simpleName}: ${it.message}; using metadata fallback")
                }
                .getOrNull()
            val cookies = bundle?.cookies ?: (resolved.rawObject().optJSONArray("cookies") ?: JSONArray())
            val syncedBookmarks = bundle?.bookmarks ?: BookmarkParser.fromMetadata(resolved.rawObject())
            cookiePayload = cookies
            cloudCookiesList = CookieInspectorItem.fromJsonArray(cookies)
            bookmarks = syncedBookmarks
            log("COOKIES", "Cookie payload ready count=${cookies.length()}")
            log("SYNC", "Bookmarks ready count=${syncedBookmarks.size}")
            logCookieSummary(cookies)

            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    renderBookmarksBar()
                    sidebar.notifyDataUpdated()
                    startGeckoSession(resolved, cookies)
                }
            }
        }
    }

    private fun startGeckoSession(resolved: Profile, cookies: JSONArray) {
        if (resolved.usesUnsupportedSocksAuth) {
            log("PROXY", "WARNING: Authenticated ${resolved.proxyType.uppercase()} proxy is not supported by GeckoView prefs without a local forwarder")
        }

        val runtime = createOrGetRuntime(resolved)
        val statePrefs = getSharedPreferences("hs_browser_state", Context.MODE_PRIVATE)
        val lastProfileId = statePrefs.getString("last_profile_id", null)
        val migrated = statePrefs.getBoolean("default_ctx_v1", false)
        val clearFlags: Long = when {
            !migrated || lastProfileId != resolved.id -> StorageController.ClearFlags.ALL
            cookies.length() > 0 -> StorageController.ClearFlags.COOKIES
            else -> 0L
        }

        if (clearFlags == 0L) {
            statePrefs.edit()
                .putString("last_profile_id", resolved.id)
                .putBoolean("default_ctx_v1", true)
                .apply()
            openSessionAndInstallBridge(runtime, resolved, cookies)
            return
        }

        showLoading(if (clearFlags == StorageController.ClearFlags.ALL) "Preparing clean session..." else "Refreshing cookie store...")
        var proceeded = false
        var guardRunnable: Runnable? = null
        fun proceedOnce(status: String) {
            if (proceeded || isFinishing || isDestroyed) return
            proceeded = true
            guardRunnable?.let { mainHandler.removeCallbacks(it) }
            guardRunnable = null
            statePrefs.edit()
                .putString("last_profile_id", resolved.id)
                .putBoolean("default_ctx_v1", true)
                .apply()
            log("STORAGE", status)
            openSessionAndInstallBridge(runtime, resolved, cookies)
        }

        val guard = Runnable { proceedOnce("Storage clear timed out; continuing launch") }
        guardRunnable = guard
        mainHandler.postDelayed(guard, 4000)

        runtime.storageController.clearData(clearFlags).accept(
            { runOnUiThread { proceedOnce("Cleared storage flags=$clearFlags prevProfile=${lastProfileId ?: "none"}") } },
            { err -> runOnUiThread { proceedOnce("Storage clear error=${err?.javaClass?.simpleName}: ${err?.message}; continuing") } },
        )
    }

    private fun buildSessionSettings(): GeckoSessionSettings {
        val builder = GeckoSessionSettings.Builder()
            .userAgentMode(GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
            .allowJavascript(tweaksState.allowJavascript)
            .useTrackingProtection(tweaksState.trackingProtection)
            .viewportMode(
                if (tweaksState.desktopView) {
                    GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
                } else {
                    GeckoSessionSettings.VIEWPORT_MODE_MOBILE
                },
            )
        if (!tweaksState.forceMobileUa) {
            builder.userAgentOverride(profile.userAgent)
        }
        return builder.build()
    }

    private fun openSessionAndInstallBridge(runtime: GeckoRuntime, resolved: Profile, cookies: JSONArray) {
        // Use standard firefox-default cookie context for reliable WebExtension cookies.set delivery;
        // cross-profile isolation is enforced above via StorageController.clearData on profile switches.
        // Start in Mobile view by default; user can switch to Desktop view anytime from the top pill or sidebar.
        activeRuntime = runtime
        updateViewModePill()

        val initialSession = GeckoSession(buildSessionSettings())
        val initialTab = BrowserTab(
            id = nextTabSeq++,
            session = initialSession,
            title = profile.name,
            url = profile.startUrl,
        )
        tabs.clear()
        tabs += initialTab
        attachDelegates(initialTab, resolved)
        switchToTab(0)

        initialSession.open(runtime)
        initialSession.loadUri("about:blank")

        val statusMsg = if (cookies.length() > 0) "Applying ${cookies.length()} cookies..." else "Applying fingerprint..."
        showLoading(statusMsg)

        log("COOKIES", "Scheduling 30000ms fallback timer")
        mainHandler.postDelayed(fallbackRunnable, 30000)

        installBridgeExtension(runtime)
    }

    private fun defaultNewTabUrl(): String =
        if (profile.startUrl.isNotBlank() && !profile.startUrl.startsWith("about:")) "https://www.google.com" else "https://www.google.com"

    private fun openNewTab(initialUrl: String = defaultNewTabUrl()) {
        val runtime = activeRuntime ?: createOrGetRuntime(profile).also { activeRuntime = it }
        val newSession = GeckoSession(buildSessionSettings())
        val newTab = BrowserTab(
            id = nextTabSeq++,
            session = newSession,
            title = deriveTabTitle(initialUrl),
            url = initialUrl,
        )
        attachDelegates(newTab, profile)
        bridgeExtension?.let { ext ->
            newSession.webExtensionController.setMessageDelegate(ext, cookieMessageDelegate, "hscookies")
        }
        tabs += newTab
        switchToTab(tabs.lastIndex)
        newSession.open(runtime)
        loadUrlInTab(newTab, initialUrl)
        log("TABS", "Opened new tab id=${newTab.id} totalTabs=${tabs.size}")
    }

    private fun switchToTab(index: Int) {
        val target = tabs.getOrNull(index) ?: return
        activeTabIndex = index
        session = target.session
        runCatching {
            val currentAttached = geckoView.session
            if (currentAttached != null && currentAttached !== target.session) {
                geckoView.releaseSession()
            }
            if (geckoView.session !== target.session) {
                geckoView.setSession(target.session)
            }
        }.onFailure { err ->
            log("TABS", "Switch tab failed: ${err.message}")
        }
        canGoBack = target.canGoBack
        canGoForward = target.canGoForward
        updateHistoryButtons()
        subtitleText.text = target.title.ifBlank { "${profile.tzLabel} • ${profile.language}" }
        if (target.url.isNotBlank() && !target.url.startsWith("javascript:") && target.url != "about:blank") {
            urlBox.setText(target.url)
        }
        progress.progress = target.progress
        renderTabStrip()
        updateTabCounter()
    }

    private fun closeTab(index: Int) {
        if (index !in tabs.indices) return
        if (tabs.size <= 1) {
            confirmCloseSession()
            return
        }
        val wasActive = index == activeTabIndex
        val closing = tabs.removeAt(index)
        val nextIdx = when {
            wasActive -> index.coerceAtMost(tabs.lastIndex)
            index < activeTabIndex -> (activeTabIndex - 1).coerceAtLeast(0)
            else -> activeTabIndex.coerceAtMost(tabs.lastIndex)
        }
        // Switch away (calls releaseSession) BEFORE closing the old GeckoSession
        switchToTab(nextIdx)
        runCatching { closing.session.close() }
        log("TABS", "Closed tab id=${closing.id} remainingTabs=${tabs.size}")
    }

    private fun updateTabCounter() {
        if (::tabCountText.isInitialized) {
            tabCountText.text = tabs.size.coerceAtLeast(1).toString()
        }
    }

    private fun deriveTabTitle(url: String?, fallback: String = "New Tab"): String {
        val clean = url?.trim().orEmpty()
        if (clean.isBlank() || clean == "about:blank") return fallback
        val host = runCatching { Uri.parse(clean).host.orEmpty().removePrefix("www.") }.getOrElse { "" }
        return host.ifBlank { fallback }
    }

    private fun renderTabStrip() {
        if (!::tabStripRow.isInitialized) return
        tabStripRow.removeAllViews()
        tabs.forEachIndexed { idx, tab ->
            val selected = idx == activeTabIndex
            val pill = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = UiKit.rounded(
                    this@BrowserActivity,
                    if (selected) UiKit.cardBg else UiKit.fieldFill,
                    if (selected) UiKit.emerald else Color.TRANSPARENT,
                    100,
                    if (selected) 1 else 0,
                )
                setPadding(dp(10), dp(4), dp(6), dp(4))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28)).apply {
                    rightMargin = dp(6)
                }
                UiKit.attachPressScale(this)
                setOnClickListener { switchToTab(idx) }
            }
            if (selected) {
                pill.addView(
                    View(this).apply {
                        background = UiKit.rounded(this@BrowserActivity, UiKit.emerald, Color.TRANSPARENT, 4, 0)
                        layoutParams = LinearLayout.LayoutParams(dp(6), dp(6)).apply { rightMargin = dp(6) }
                    },
                )
            }
            val label = tab.title.ifBlank { deriveTabTitle(tab.url) }
            pill.addView(
                UiKit.text(
                    this,
                    label,
                    11.5f,
                    if (selected) UiKit.ink else UiKit.inkSoft,
                    bold = selected,
                    medium = !selected,
                ).apply {
                    maxLines = 1
                    maxWidth = dp(128)
                    ellipsize = TextUtils.TruncateAt.END
                },
            )
            if (tabs.size > 1) {
                val closeChip = FrameLayout(this).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply { leftMargin = dp(3) }
                    addView(
                        ImageView(this@BrowserActivity).apply {
                            setImageDrawable(UiKit.vectorIcon(this@BrowserActivity, UiKit.IconKind.CLOSE, if (selected) UiKit.ink else UiKit.muted, 10))
                            layoutParams = FrameLayout.LayoutParams(dp(10), dp(10), Gravity.CENTER)
                        },
                    )
                    setOnClickListener { closeTab(idx) }
                }
                pill.addView(closeChip)
            } else {
                pill.setPadding(dp(10), dp(4), dp(11), dp(4))
            }
            tabStripRow.addView(pill)
        }

        // Trailing "+ New Tab" pill
        val addPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiKit.rounded(this@BrowserActivity, UiKit.emeraldTint, Color.TRANSPARENT, 100, 0)
            setPadding(dp(9), dp(4), dp(10), dp(4))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(28))
            UiKit.attachPressScale(this)
            setOnClickListener { openNewTab() }
            addView(
                ImageView(this@BrowserActivity).apply {
                    setImageDrawable(UiKit.vectorIcon(this@BrowserActivity, UiKit.IconKind.PLUS, UiKit.emerald, 12))
                    layoutParams = LinearLayout.LayoutParams(dp(12), dp(12)).apply { rightMargin = dp(3) }
                },
            )
            addView(UiKit.text(this@BrowserActivity, "New", 11.5f, UiKit.emerald, bold = true))
        }
        tabStripRow.addView(addPill)
    }

    private fun showTabsSheet() {
        val dialog = Dialog(this).apply { requestWindowFeature(Window.FEATURE_NO_TITLE) }
        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.rounded(this@BrowserActivity, UiKit.bgCanvas, Color.argb(18, 0, 0, 0), 24, 1)
            setPadding(dp(18), dp(10), dp(18), dp(24))
        }
        sheet.addView(
            View(this).apply {
                background = UiKit.rounded(this@BrowserActivity, UiKit.subtleText, Color.TRANSPARENT, 3, 0)
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(4)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    bottomMargin = dp(14)
                }
            },
        )
        sheet.addView(UiKit.text(this, "Open Tabs (${tabs.size})", 19f, UiKit.ink, bold = true))
        sheet.addView(
            UiKit.text(this, "All tabs share ${profile.name}'s cookies, proxy & fingerprint.", 12.5f, UiKit.muted).apply {
                setPadding(0, dp(3), 0, dp(14))
            },
        )

        val listCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.groupedCard(this@BrowserActivity, 14)
        }
        tabs.forEachIndexed { idx, tab ->
            if (idx > 0) listCard.addView(UiKit.insetDividerView(this, 56))
            val isActive = idx == activeTabIndex
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(11), dp(12), dp(11))
                UiKit.attachPressScale(this)
                setOnClickListener {
                    dialog.dismiss()
                    switchToTab(idx)
                }
            }
            row.addView(
                FrameLayout(this).apply {
                    background = UiKit.rounded(
                        this@BrowserActivity,
                        if (isActive) UiKit.emerald else UiKit.fieldFill,
                        Color.TRANSPARENT,
                        9,
                        0,
                    )
                    layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
                    addView(
                        UiKit.text(this@BrowserActivity, "${idx + 1}", 12.5f, if (isActive) Color.WHITE else UiKit.ink, bold = true).apply {
                            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
                        },
                    )
                },
            )
            row.addView(
                LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12), 0, dp(8), 0)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    addView(
                        UiKit.text(this@BrowserActivity, tab.title.ifBlank { deriveTabTitle(tab.url) }, 14.5f, UiKit.ink, bold = isActive, medium = !isActive).apply {
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                        },
                    )
                    addView(
                        UiKit.text(this@BrowserActivity, tab.url.ifBlank { "about:blank" }, 11.5f, UiKit.muted).apply {
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                            setPadding(0, dp(2), 0, 0)
                        },
                    )
                },
            )
            if (isActive) {
                row.addView(
                    UiKit.badge(this, "Active", UiKit.emerald, UiKit.emeraldTint).apply {
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            rightMargin = if (tabs.size > 1) dp(6) else 0
                        }
                    },
                )
            }
            if (tabs.size > 1) {
                row.addView(
                    UiKit.iconCircleButton(this, UiKit.IconKind.CLOSE, UiKit.rose, UiKit.roseTint, Color.TRANSPARENT, 28, 12) {
                        dialog.dismiss()
                        closeTab(idx)
                    },
                )
            }
            listCard.addView(row)
        }
        val listScroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            addView(listCard)
        }
        sheet.addView(listScroll)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(14), 0, 0)
        }
        btnRow.addView(
            UiKit.primaryButton(this, "+ New Tab").apply {
                minHeight = dp(46)
                layoutParams = LinearLayout.LayoutParams(0, dp(46), 1.15f)
                setOnClickListener {
                    dialog.dismiss()
                    openNewTab()
                }
            },
        )
        btnRow.addView(
            UiKit.softButton(this, "Start URL", UiKit.ink, UiKit.cardBg).apply {
                minHeight = dp(46)
                layoutParams = LinearLayout.LayoutParams(0, dp(46), 0.85f).apply { leftMargin = dp(8) }
                setOnClickListener {
                    dialog.dismiss()
                    openNewTab(profile.startUrl.ifBlank { "https://www.google.com" })
                }
            },
        )
        sheet.addView(btnRow)

        dialog.setContentView(sheet)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
            attributes = attributes.apply { dimAmount = 0.36f }
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
        UiKit.animateIn(sheet, 0, 20)
        dialog.show()
    }

    private fun attachDelegates(tab: BrowserTab, resolved: Profile) {
        val geckoSession = tab.session
        geckoSession.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean,
            ) {
                log("NAV", "Location changed tab=${tab.id} url=${AppLog.redactUrl(url)} userGesture=$hasUserGesture")
                if (!url.isNullOrBlank() && !url.startsWith("javascript:") && url != "about:blank") {
                    tab.url = url
                    if (tab.title.isBlank() || tab.title == "New Tab" || tab.title == profile.name) {
                        tab.title = deriveTabTitle(url, tab.title)
                    }
                    if (tabs.getOrNull(activeTabIndex)?.id == tab.id) {
                        urlBox.setText(url)
                    }
                    renderTabStrip()
                }
            }

            override fun onCanGoBack(session: GeckoSession, canGoBackValue: Boolean) {
                tab.canGoBack = canGoBackValue
                if (tabs.getOrNull(activeTabIndex)?.id == tab.id) {
                    canGoBack = canGoBackValue
                    updateHistoryButtons()
                }
            }

            override fun onCanGoForward(session: GeckoSession, canGoForwardValue: Boolean) {
                tab.canGoForward = canGoForwardValue
                if (tabs.getOrNull(activeTabIndex)?.id == tab.id) {
                    canGoForward = canGoForwardValue
                    updateHistoryButtons()
                }
            }

            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                log("NAV", "Opening new tab from link/window.open uri=${AppLog.redactUrl(uri)}")
                val newSession = GeckoSession(buildSessionSettings())
                val newTab = BrowserTab(
                    id = nextTabSeq++,
                    session = newSession,
                    title = deriveTabTitle(uri),
                    url = if (uri == "about:blank") "" else uri,
                )
                attachDelegates(newTab, resolved)
                bridgeExtension?.let { ext ->
                    newSession.webExtensionController.setMessageDelegate(ext, cookieMessageDelegate, "hscookies")
                }
                tabs += newTab
                switchToTab(tabs.lastIndex)
                return GeckoResult.fromValue(newSession)
            }

            override fun onLoadError(session: GeckoSession, uri: String?, error: WebRequestError): GeckoResult<String>? {
                log("NAV", "Load error uri=${AppLog.redactUrl(uri)} category=${error.category} code=${error.code}")
                return null
            }
        }

        geckoSession.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                if (!title.isNullOrBlank() && title != "about:blank") {
                    tab.title = title
                    if (tabs.getOrNull(activeTabIndex)?.id == tab.id) {
                        subtitleText.text = title
                    }
                    renderTabStrip()
                }
            }

            override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
                handleExternalDownload(response)
            }

            override fun onCrash(session: GeckoSession) {
                log("BROWSER", "Gecko content process crashed tab=${tab.id}")
                hideLoading()
            }

            override fun onKill(session: GeckoSession) {
                log("BROWSER", "Gecko content process killed tab=${tab.id}")
                hideLoading()
            }
        }

        geckoSession.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                log("NAV", "Page start tab=${tab.id} url=${AppLog.redactUrl(url)}")
                tab.progress = 12
                if (tabs.getOrNull(activeTabIndex)?.id == tab.id) {
                    progress.progress = 12
                }
                if (!fpRegistered && startLoaded) injectFallbackFingerprint(session)
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                log("NAV", "Page stop tab=${tab.id} success=$success startLoaded=$startLoaded")
                tab.progress = 100
                if (tabs.getOrNull(activeTabIndex)?.id == tab.id) {
                    progress.progress = 100
                }
                if (startLoaded) {
                    hideLoading()
                    requestLiveCookies()
                }
                if (!fpRegistered && startLoaded) injectFallbackFingerprint(session)
            }

            override fun onProgressChange(session: GeckoSession, progressValue: Int) {
                tab.progress = progressValue
                if (tabs.getOrNull(activeTabIndex)?.id == tab.id) {
                    progress.progress = progressValue
                }
            }
        }

        geckoSession.permissionDelegate = object : GeckoSession.PermissionDelegate {
            override fun onContentPermissionRequest(
                session: GeckoSession,
                perm: GeckoSession.PermissionDelegate.ContentPermission,
            ): GeckoResult<Int> {
                val value = when (perm.permission) {
                    GeckoSession.PermissionDelegate.PERMISSION_GEOLOCATION -> {
                        if (tweaksState.geoEnabled) {
                            GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                        } else {
                            GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
                        }
                    }
                    GeckoSession.PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION ->
                        GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
                    else -> GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                }
                log("PERM", "Content permission=${perm.permission} uri=${AppLog.redactUrl(perm.uri)} decision=$value")
                return GeckoResult.fromValue(value)
            }

            override fun onMediaPermissionRequest(
                session: GeckoSession,
                uri: String,
                video: Array<GeckoSession.PermissionDelegate.MediaSource>?,
                audio: Array<GeckoSession.PermissionDelegate.MediaSource>?,
                callback: GeckoSession.PermissionDelegate.MediaCallback,
            ) {
                log("PERM", "Media permission uri=${AppLog.redactUrl(uri)} webrtc=${tweaksState.webrtcMode}")
                if (tweaksState.webrtcMode == "disable") {
                    callback.reject()
                } else {
                    callback.grant(video?.firstOrNull(), audio?.firstOrNull())
                }
            }

            override fun onAndroidPermissionsRequest(
                session: GeckoSession,
                permissions: Array<out String>?,
                callback: GeckoSession.PermissionDelegate.Callback,
            ) {
                val list = permissions?.filter { it.isNotBlank() }.orEmpty()
                if (list.isEmpty()) {
                    callback.reject()
                    return
                }
                val blockedLocation = !tweaksState.geoEnabled && list.any {
                    it == Manifest.permission.ACCESS_FINE_LOCATION || it == Manifest.permission.ACCESS_COARSE_LOCATION
                }
                val blockedMedia = tweaksState.webrtcMode == "disable" && list.any {
                    it == Manifest.permission.CAMERA || it == Manifest.permission.RECORD_AUDIO
                }
                if (blockedLocation || blockedMedia) {
                    callback.reject()
                    return
                }
                pendingAndroidPermCallback?.reject()
                pendingAndroidPermCallback = callback
                androidPermLauncher.launch(list.toTypedArray())
            }
        }

        geckoSession.promptDelegate = object : GeckoSession.PromptDelegate {
            override fun onAuthPrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.AuthPrompt,
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val flags = prompt.authOptions.flags
                val isProxyAuth = flags and GeckoSession.PromptDelegate.AuthPrompt.AuthOptions.Flags.PROXY != 0
                val previousFailed = flags and GeckoSession.PromptDelegate.AuthPrompt.AuthOptions.Flags.PREVIOUS_FAILED != 0
                log("AUTH", "Auth prompt proxy=$isProxyAuth previousFailed=$previousFailed proxyEnabled=${resolved.proxyEnabled} auth=${resolved.hasProxyAuth}")
                return if (isProxyAuth && !previousFailed && resolved.isProxied && resolved.proxyUser.isNotBlank()) {
                    GeckoResult.fromValue(prompt.confirm(resolved.proxyUser, resolved.proxyPass))
                } else {
                    GeckoResult.fromValue(prompt.dismiss())
                }
            }

            override fun onAlertPrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.AlertPrompt,
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                var done = false
                AlertDialog.Builder(this@BrowserActivity)
                    .setTitle(prompt.title ?: profile.name)
                    .setMessage(prompt.message ?: "")
                    .setPositiveButton("OK") { _, _ ->
                        if (!done) {
                            done = true
                            result.complete(prompt.dismiss())
                        }
                    }
                    .setOnCancelListener {
                        if (!done) {
                            done = true
                            result.complete(prompt.dismiss())
                        }
                    }
                    .show()
                return result
            }

            override fun onButtonPrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.ButtonPrompt,
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                var done = false
                AlertDialog.Builder(this@BrowserActivity)
                    .setTitle(prompt.title ?: profile.name)
                    .setMessage(prompt.message ?: "")
                    .setPositiveButton("OK") { _, _ ->
                        if (!done) {
                            done = true
                            result.complete(prompt.confirm(GeckoSession.PromptDelegate.ButtonPrompt.Type.POSITIVE))
                        }
                    }
                    .setNegativeButton("Cancel") { _, _ ->
                        if (!done) {
                            done = true
                            result.complete(prompt.confirm(GeckoSession.PromptDelegate.ButtonPrompt.Type.NEGATIVE))
                        }
                    }
                    .setOnCancelListener {
                        if (!done) {
                            done = true
                            result.complete(prompt.dismiss())
                        }
                    }
                    .show()
                return result
            }

            override fun onTextPrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.TextPrompt,
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                var done = false
                val input = EditText(this@BrowserActivity).apply { setText(prompt.defaultValue ?: "") }
                AlertDialog.Builder(this@BrowserActivity)
                    .setTitle(prompt.title ?: profile.name)
                    .setMessage(prompt.message ?: "")
                    .setView(input)
                    .setPositiveButton("OK") { _, _ ->
                        if (!done) {
                            done = true
                            result.complete(prompt.confirm(input.text.toString()))
                        }
                    }
                    .setNegativeButton("Cancel") { _, _ ->
                        if (!done) {
                            done = true
                            result.complete(prompt.dismiss())
                        }
                    }
                    .setOnCancelListener {
                        if (!done) {
                            done = true
                            result.complete(prompt.dismiss())
                        }
                    }
                    .show()
                return result
            }

            override fun onFilePrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.FilePrompt,
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                pendingFileResult?.let { prevRes ->
                    pendingFilePrompt?.let { prevPrompt -> prevRes.complete(prevPrompt.dismiss()) }
                }
                val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                pendingFilePrompt = prompt
                pendingFileResult = result

                val normalizedMimes = normalizeMimeTypes(prompt.mimeTypes)
                val primaryType = when {
                    normalizedMimes.size == 1 -> normalizedMimes[0]
                    normalizedMimes.isNotEmpty() && normalizedMimes.all { it.startsWith("image/") } -> "image/*"
                    normalizedMimes.isNotEmpty() && normalizedMimes.all { it.startsWith("video/") } -> "video/*"
                    else -> "*/*"
                }
                val isMultiple = prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE
                val pickerIntent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = primaryType
                    if (normalizedMimes.size > 1) {
                        putExtra(Intent.EXTRA_MIME_TYPES, normalizedMimes.toTypedArray())
                    }
                    if (isMultiple) {
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    }
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooser = Intent.createChooser(
                    pickerIntent,
                    if (isMultiple) "Select Media or Files" else "Select Media or File",
                )
                log("UPLOAD", "Opening file picker type=${prompt.type} primary=$primaryType mimes=${normalizedMimes.joinToString(",")}")
                runCatching {
                    filePickerLauncher.launch(chooser)
                }.onFailure { err ->
                    log("UPLOAD", "File picker failed: ${err.message}")
                    pendingFilePrompt = null
                    pendingFileResult = null
                    result.complete(prompt.dismiss())
                    Toast.makeText(this@BrowserActivity, "Could not open media picker", Toast.LENGTH_SHORT).show()
                }
                return result
            }
        }
    }

    private fun extractUrisFromIntent(data: Intent): Array<Uri> {
        val out = mutableListOf<Uri>()
        val clip = data.clipData
        if (clip != null && clip.itemCount > 0) {
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { out += it }
            }
        }
        data.data?.let { single ->
            if (out.none { it == single }) out += single
        }
        return out.toTypedArray()
    }

    private fun normalizeMimeTypes(raw: Array<out String>?): List<String> {
        if (raw == null || raw.isEmpty()) return emptyList()
        val mimeMap = MimeTypeMap.getSingleton()
        val result = linkedSetOf<String>()
        for (entry in raw) {
            val clean = entry.trim().lowercase()
            if (clean.isBlank()) continue
            if (clean.startsWith(".")) {
                val ext = clean.removePrefix(".")
                val mapped = mimeMap.getMimeTypeFromExtension(ext)
                if (!mapped.isNullOrBlank()) result += mapped
            } else if (clean.contains("/")) {
                result += clean
            }
        }
        return result.toList()
    }

    private fun handleExternalDownload(response: WebResponse) {
        val mimeType = headerIgnoreCase(response.headers, "content-type")
            ?.substringBefore(';')
            ?.trim()
            ?.takeIf { it.contains("/") }
            ?: "application/octet-stream"
        val fileName = parseDownloadFilename(response.headers, response.uri, mimeType)
        val body = response.body
        log("DOWNLOAD", "External response uri=${AppLog.redactUrl(response.uri)} name=$fileName mime=$mimeType hasBody=${body != null}")

        if (body == null) {
            if (response.uri.startsWith("http://") || response.uri.startsWith("https://")) {
                runCatching {
                    val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                    val req = DownloadManager.Request(Uri.parse(response.uri))
                        .setTitle(fileName)
                        .setDescription("Downloading with HS Browser")
                        .setMimeType(mimeType)
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "HSBrowser/$fileName")
                    dm.enqueue(req)
                    Toast.makeText(this, "Downloading $fileName...", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    log("DOWNLOAD", "DownloadManager fallback failed: ${err.message}")
                    Toast.makeText(this, "Download failed: ${err.message}", Toast.LENGTH_LONG).show()
                }
            }
            return
        }

        Toast.makeText(this, "Downloading $fileName...", Toast.LENGTH_SHORT).show()
        downloadExecutor.execute {
            var totalBytes = 0L
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                        put(MediaStore.Downloads.MIME_TYPE, mimeType)
                        put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/HSBrowser")
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                    val resolver = contentResolver
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: error("Failed to create download entry")
                    try {
                        resolver.openOutputStream(uri)?.use { out ->
                            body.use { input ->
                                val buf = ByteArray(16 * 1024)
                                while (true) {
                                    val n = input.read(buf)
                                    if (n <= 0) break
                                    out.write(buf, 0, n)
                                    totalBytes += n
                                }
                                out.flush()
                            }
                        } ?: error("Cannot open output stream")
                        val publish = ContentValues().apply {
                            put(MediaStore.Downloads.IS_PENDING, 0)
                        }
                        resolver.update(uri, publish, null, null)
                    } catch (t: Throwable) {
                        runCatching { resolver.delete(uri, null, null) }
                        throw t
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                        "HSBrowser",
                    )
                    if (!dir.exists()) dir.mkdirs()
                    var outFile = File(dir, fileName)
                    if (outFile.exists()) {
                        val dot = fileName.lastIndexOf('.')
                        val stem = if (dot > 0) fileName.substring(0, dot) else fileName
                        val ext = if (dot > 0) fileName.substring(dot) else ""
                        outFile = File(dir, "${stem}_${System.currentTimeMillis()}$ext")
                    }
                    FileOutputStream(outFile).use { out ->
                        body.use { input ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                out.write(buf, 0, n)
                                totalBytes += n
                            }
                            out.flush()
                        }
                    }
                    MediaScannerConnection.scanFile(
                        applicationContext,
                        arrayOf(outFile.absolutePath),
                        arrayOf(mimeType),
                        null,
                    )
                }
            }.onSuccess {
                log("DOWNLOAD", "Saved file=$fileName bytes=$totalBytes")
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        Toast.makeText(this, "Downloaded to Downloads/HSBrowser/$fileName", Toast.LENGTH_LONG).show()
                    }
                }
            }.onFailure { err ->
                runCatching { body.close() }
                log("DOWNLOAD", "Download failed name=$fileName err=${err.javaClass.simpleName}: ${err.message}")
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        Toast.makeText(this, "Download failed: ${err.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    private fun headerIgnoreCase(headers: Map<String, String>, key: String): String? {
        headers[key]?.let { return it }
        return headers.entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value
    }

    private fun parseDownloadFilename(headers: Map<String, String>, uriStr: String, mimeType: String): String {
        val disposition = headerIgnoreCase(headers, "content-disposition").orEmpty()
        var candidate = ""
        if (disposition.isNotBlank()) {
            Regex("filename\\*\\s*=\\s*(?:UTF-8|utf-8)''([^;]+)").find(disposition)?.let { m ->
                candidate = runCatching { URLDecoder.decode(m.groupValues[1].trim(), "UTF-8") }.getOrElse { m.groupValues[1] }
            }
            if (candidate.isBlank()) {
                Regex("filename\\s*=\\s*\"([^\"]+)\"", RegexOption.IGNORE_CASE).find(disposition)?.let { m ->
                    candidate = m.groupValues[1]
                }
            }
            if (candidate.isBlank()) {
                Regex("filename\\s*=\\s*([^;\\s]+)", RegexOption.IGNORE_CASE).find(disposition)?.let { m ->
                    candidate = m.groupValues[1].trim('"', '\'')
                }
            }
        }
        if (candidate.isBlank()) {
            val segment = runCatching { Uri.parse(uriStr).lastPathSegment.orEmpty() }.getOrElse { "" }
            candidate = segment.substringBefore('?').substringBefore('#')
        }
        var sanitized = candidate
            .replace(Regex("[/\\\\:*?\"<>|\\r\\n]"), "_")
            .trim()
        if (sanitized.isBlank() || sanitized == "." || sanitized == "..") {
            sanitized = "download_${System.currentTimeMillis()}"
        }
        if (!sanitized.contains('.')) {
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType)
            if (!ext.isNullOrBlank()) sanitized = "$sanitized.$ext"
        }
        return sanitized
    }

    private fun installBridgeExtension(runtime: GeckoRuntime) {
        val prefs = getSharedPreferences("hs_ext_state", Context.MODE_PRIVATE)
        val targetVersion = "1.8"
        val installedVer = prefs.getString("ext_ver", null)
        val uri = "resource://android/assets/extensions/hscookies/"
        val useInstall = installedVer != targetVersion
        log("EXT", if (useInstall) "installBuiltIn called for hscookies v$targetVersion" else "ensureBuiltIn called for hscookies v$targetVersion")

        val op = if (useInstall) {
            runtime.webExtensionController.installBuiltIn(uri)
        } else {
            runtime.webExtensionController.ensureBuiltIn(uri, "hscookies@hsbrowser")
        }
        op.accept(
            { extension: WebExtension? ->
                log("EXT", "Bridge ready extensionPresent=${extension != null} storedPortPresent=${cookiePort != null}")
                if (extension != null) {
                    bridgeExtension = extension
                    prefs.edit().putString("ext_ver", targetVersion).apply()
                    extension.setMessageDelegate(cookieMessageDelegate, "hscookies")
                    for (t in tabs) {
                        t.session.webExtensionController.setMessageDelegate(extension, cookieMessageDelegate, "hscookies")
                    }
                    pushSessionViaPort()
                } else {
                    log("EXT", "Extension null; opening startUrl")
                    loadStartOnce()
                }
            },
            { error: Throwable? ->
                log("EXT", "Bridge install/ensure failed: ${error?.javaClass?.simpleName}: ${error?.message}; opening startUrl")
                loadStartOnce()
            },
        )
    }

    private fun buildFingerprintPayload(): JSONObject {
        val lat = profile.geoLat.toDoubleOrNull()
        val lng = profile.geoLng.toDoubleOrNull()
        val langs = JSONArray().apply {
            profile.languages.forEach { put(it) }
        }
        val activeUa = if (tweaksState.forceMobileUa) {
            "Mozilla/5.0 (Android 14; Mobile; rv:140.0) Gecko/140.0 Firefox/140.0"
        } else {
            profile.userAgent
        }
        return JSONObject()
            .put("userAgent", activeUa)
            .put("platform", if (tweaksState.forceMobileUa) "Linux armv8l" else profile.platform)
            .put("vendor", profile.vendor)
            .put("language", profile.language)
            .put("languages", langs)
            .put("timezone", profile.timezone)
            .put("geoEnabled", tweaksState.geoEnabled)
            .put("geoLat", lat ?: JSONObject.NULL)
            .put("geoLng", lng ?: JSONObject.NULL)
            .put("geoAccuracy", profile.geoAccuracy)
            .put("webrtcMode", tweaksState.webrtcMode)
            .put("canvasNoise", tweaksState.canvasNoise)
            .put("audioNoise", tweaksState.audioNoise)
            .put("cpuCores", profile.cpuCores)
            .put("deviceMemory", profile.deviceMemory)
            .put("screenWidth", profile.screenWidth)
            .put("screenHeight", profile.screenHeight)
            .put("pixelRatio", profile.pixelRatio)
            .put("doNotTrack", profile.doNotTrack)
            .put("seed", profile.seed)
    }

    private fun updateViewModePill() {
        if (!::viewModePill.isInitialized) return
        if (tweaksState.desktopView) {
            viewModePill.text = "Desktop"
            viewModePill.setTextColor(UiKit.violet)
            viewModePill.background = UiKit.rounded(this, UiKit.violetTint, Color.TRANSPARENT, 100, 0)
        } else {
            viewModePill.text = "Mobile"
            viewModePill.setTextColor(UiKit.emerald)
            viewModePill.background = UiKit.rounded(this, UiKit.emeraldTint, Color.TRANSPARENT, 100, 0)
        }
    }

    private fun applyViewportMode(desktop: Boolean) {
        tweaksState.desktopView = desktop
        val mode = if (desktop) {
            GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
        } else {
            GeckoSessionSettings.VIEWPORT_MODE_MOBILE
        }
        for (t in tabs) {
            t.session.settings.viewportMode = mode
        }
        updateViewModePill()
        sidebar.refreshHeaderBadges()
        log("VIEW", "Viewport switched desktop=$desktop")
        if (startLoaded) session?.reload()
        Toast.makeText(this, if (desktop) "Desktop View enabled" else "Mobile View enabled", Toast.LENGTH_SHORT).show()
    }

    private fun applyMobileUa(forceMobile: Boolean) {
        tweaksState.forceMobileUa = forceMobile
        for (t in tabs) {
            t.session.settings.apply {
                userAgentMode = GeckoSessionSettings.USER_AGENT_MODE_MOBILE
                userAgentOverride = if (forceMobile) null else profile.userAgent
            }
        }
        log("VIEW", "Mobile UA override=$forceMobile")
        pushFingerprintUpdate()
        if (startLoaded) session?.reload()
        Toast.makeText(this, if (forceMobile) "Android Mobile UA active" else "Profile UA restored", Toast.LENGTH_SHORT).show()
    }

    private fun applyLiveTweaks(reloadPage: Boolean) {
        for (t in tabs) {
            t.session.settings.apply {
                allowJavascript = tweaksState.allowJavascript
                useTrackingProtection = tweaksState.trackingProtection
            }
        }
        log(
            "TWEAK",
            "Applied local tweaks js=${tweaksState.allowJavascript} etp=${tweaksState.trackingProtection} webrtc=${tweaksState.webrtcMode} geo=${tweaksState.geoEnabled} canvas=${tweaksState.canvasNoise} audio=${tweaksState.audioNoise}",
        )
        pushFingerprintUpdate()
        if (reloadPage && startLoaded) session?.reload()
    }

    private fun pushFingerprintUpdate() {
        val port = cookiePort ?: return
        runCatching {
            port.postMessage(
                JSONObject()
                    .put("type", "updateFingerprint")
                    .put("fingerprint", buildFingerprintPayload()),
            )
        }
    }

    private fun requestLiveCookies() {
        val port = cookiePort ?: return
        runCatching {
            port.postMessage(
                JSONObject()
                    .put("type", "getCookies")
                    .put("storeId", activeStoreLabel),
            )
        }
    }

    private fun refreshCloudSync() {
        Toast.makeText(this, "Syncing cloud cookies & bookmarks...", Toast.LENGTH_SHORT).show()
        executor.execute {
            val bundle = runCatching { ApiClient(this).syncDataForProfile(profile) }
                .onFailure { log("SYNC", "Re-sync failed: ${it.javaClass.simpleName}: ${it.message}") }
                .getOrNull()
            if (bundle == null) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        Toast.makeText(this, "Cloud sync unavailable right now", Toast.LENGTH_SHORT).show()
                    }
                }
                return@execute
            }
            val cookies = bundle.cookies ?: cookiePayload
            cookiePayload = cookies
            cloudCookiesList = CookieInspectorItem.fromJsonArray(cookies)
            if (bundle.bookmarks.isNotEmpty() || bundle.hasBookmarksFile) {
                bookmarks = bundle.bookmarks
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                renderBookmarksBar()
                sidebar.notifyDataUpdated()
                val port = cookiePort
                if (cookies.length() > 0 && port != null) {
                    runCatching {
                        port.postMessage(
                            JSONObject()
                                .put("type", "applyCookies")
                                .put("contextId", "")
                                .put("startUrl", profile.startUrl)
                                .put("cookiesJson", cookies.toString()),
                        )
                    }
                }
                Toast.makeText(this, "Synced ${bookmarks.size} bookmarks & ${cookies.length()} cookies", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun buildSessionPayload(): JSONObject =
        JSONObject()
            .put("type", "prepareSession")
            .put("contextId", "")
            .put("startUrl", profile.startUrl)
            .put("cookiesJson", cookiePayload.toString())
            .put("fingerprint", buildFingerprintPayload())

    private fun pushSessionViaPort(): Boolean {
        if (currentLaunchId != myLaunchId) return false
        if (sessionPushSent) {
            log("EXT", "Session push skipped: already sent for this launch")
            return false
        }
        val port = cookiePort ?: run {
            log("EXT", "Session push waiting: no native port yet")
            return false
        }
        return runCatching {
            port.setDelegate(cookiePortDelegate)
            port.postMessage(buildSessionPayload())
            sessionPushSent = true
            log("EXT", "prepareSession sent via port cookies=${cookiePayload.length()} contextId=${profile.id}")
            true
        }.onFailure {
            log("EXT", "prepareSession send failed: ${it.javaClass.simpleName}: ${it.message}")
        }.getOrElse { false }
    }

    private fun handleBridgeSessionReady(type: String, msg: JSONObject?) {
        val count = msg?.optInt("count", 0) ?: 0
        val verified = msg?.optInt("verifiedCount", count) ?: count
        val total = msg?.optInt("total", cookiePayload.length()) ?: cookiePayload.length()
        val storeId = msg?.optString("storeId", "firefox-default").orEmpty().ifBlank { "firefox-default" }
        activeStoreLabel = storeId
        fpRegistered = msg?.optBoolean("fpRegistered", false) ?: false
        log(
            "EXT",
            "$type received count=$count/$total verified=$verified fpRegistered=$fpRegistered storeId=$storeId error=${msg?.optString("error")}",
        )
        handleSessionReady(count, total, reloadSilently = type == "cookiesDone" && startLoaded)
        requestLiveCookies()
    }

    private fun handleBridgeCookiesList(msg: JSONObject?) {
        val storeId = msg?.optString("storeId", activeStoreLabel).orEmpty().ifBlank { activeStoreLabel }
        activeStoreLabel = storeId
        val arr = runCatching { JSONArray(msg?.optString("cookiesJson", "[]") ?: "[]") }.getOrElse { JSONArray() }
        liveCookiesList = CookieInspectorItem.fromJsonArray(arr)
        runOnUiThread {
            if (!isFinishing && !isDestroyed) sidebar.notifyDataUpdated()
        }
    }

    private val cookiePortDelegate = object : WebExtension.PortDelegate {
        override fun onPortMessage(message: Any, port: WebExtension.Port) {
            if (currentLaunchId != myLaunchId) return
            val msg = message as? JSONObject ?: return
            when (val type = msg.optString("type")) {
                "log" -> log("EXT", msg.optString("message"))
                "sessionReady", "cookiesDone" -> handleBridgeSessionReady(type, msg)
                "cookiesList" -> handleBridgeCookiesList(msg)
                "fingerprintUpdated" -> {
                    fpRegistered = msg.optBoolean("fpRegistered", fpRegistered)
                    log("EXT", "Fingerprint script updated fpRegistered=$fpRegistered")
                }
                "ready" -> {
                    log("EXT", "Port ready received; pushing session config")
                    pushSessionViaPort()
                }
                else -> log("EXT", "Port message type=$type")
            }
        }

        override fun onDisconnect(port: WebExtension.Port) {
            log("EXT", "Native port disconnected; clearing stored port")
            if (cookiePort === port) cookiePort = null
            if (currentLaunchId == myLaunchId) sessionPushSent = false
        }
    }

    private val cookieMessageDelegate = object : WebExtension.MessageDelegate {
        override fun onConnect(port: WebExtension.Port) {
            if (currentLaunchId != myLaunchId) return
            log("EXT", "Native port connected name=${port.name}")
            cookiePort = port
            port.setDelegate(cookiePortDelegate)
            pushSessionViaPort()
        }

        override fun onMessage(
            nativeApp: String,
            message: Any,
            sender: WebExtension.MessageSender,
        ): GeckoResult<Any> {
            val msg = message as? JSONObject
            val type = msg?.optString("type") ?: ""
            return when (type) {
                "log" -> {
                    log("EXT", msg?.optString("message") ?: "")
                    GeckoResult.fromValue<Any>(JSONObject().put("ok", true))
                }
                "getSession" -> {
                    if (currentLaunchId != myLaunchId) {
                        return GeckoResult.fromValue<Any>(JSONObject().put("ok", false))
                    }
                    sessionPushSent = true
                    log("EXT", "getSession fallback requested; returning cookies=${cookiePayload.length()} contextId=${profile.id}")
                    GeckoResult.fromValue<Any>(buildSessionPayload())
                }
                "sessionReady", "cookiesDone" -> {
                    handleBridgeSessionReady(type, msg)
                    GeckoResult.fromValue<Any>(JSONObject().put("ok", true))
                }
                "cookiesList" -> {
                    handleBridgeCookiesList(msg)
                    GeckoResult.fromValue<Any>(JSONObject().put("ok", true))
                }
                "fingerprintUpdated" -> {
                    fpRegistered = msg?.optBoolean("fpRegistered", fpRegistered) ?: fpRegistered
                    GeckoResult.fromValue<Any>(JSONObject().put("ok", true))
                }
                else -> {
                    log("EXT", "Unknown native message type=$type")
                    GeckoResult.fromValue<Any>(JSONObject().put("ok", false))
                }
            }
        }
    }

    private var readyOpenRunnable: Runnable? = null

    private fun handleSessionReady(count: Int, total: Int, reloadSilently: Boolean = false) {
        mainHandler.removeCallbacks(fallbackRunnable)
        readyOpenRunnable?.let { mainHandler.removeCallbacks(it) }
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            if (reloadSilently) {
                if (total > 0) Toast.makeText(this, "Cookies applied: $count/$total", Toast.LENGTH_SHORT).show()
                session?.reload()
                return@runOnUiThread
            }
            if (total > 0) {
                showLoading("Cookies applied: $count/$total")
                val runnable = Runnable {
                    if (!isFinishing && !isDestroyed) {
                        if (startLoaded) session?.reload() else loadStartOnce()
                    }
                }
                readyOpenRunnable = runnable
                mainHandler.postDelayed(runnable, 1800)
            } else {
                showLoading("Profile ready")
                if (!startLoaded) loadStartOnce()
            }
        }
    }

    private fun loadStartOnce() {
        mainHandler.removeCallbacks(fallbackRunnable)
        if (startLoaded) return
        startLoaded = true
        log("NAV", "Opening startUrl=${AppLog.redactUrl(profile.startUrl)}")
        loadUrl(profile.startUrl)
    }

    private fun loadUrl(input: String) {
        val target = tabs.getOrNull(activeTabIndex)
        loadUrlInTab(target, input)
    }

    private fun loadUrlInTab(tab: BrowserTab?, input: String) {
        val clean = input.trim()
        if (clean.isBlank()) return
        val url = when {
            clean.startsWith("http://") || clean.startsWith("https://") || clean.startsWith("about:") -> clean
            clean.contains(".") && !clean.contains(" ") -> "https://$clean"
            else -> "https://www.google.com/search?q=" + URLEncoder.encode(clean, StandardCharsets.UTF_8.name())
        }
        if (tab != null) {
            tab.url = url
            if (tabs.getOrNull(activeTabIndex)?.id == tab.id) {
                urlBox.setText(url)
            }
            tab.session.loadUri(url)
            renderTabStrip()
        } else {
            urlBox.setText(url)
            session?.loadUri(url)
        }
    }

    private fun injectFallbackFingerprint(geckoSession: GeckoSession) {
        val cfg = buildFingerprintPayload()
        val js = """
            (function(cfg){
              try {
                if (window.__hsFpDone) return;
                window.__hsFpDone = true;
                Object.defineProperty(navigator, 'language', { get: function(){ return cfg.language; }, configurable: true });
                Object.defineProperty(navigator, 'languages', { get: function(){ return cfg.languages; }, configurable: true });
                if (cfg.cpuCores > 0) Object.defineProperty(navigator, 'hardwareConcurrency', { get: function(){ return cfg.cpuCores; }, configurable: true });
              } catch(e) {}
            })($cfg);
        """.trimIndent()
        runCatching {
            geckoSession.loadUri("javascript:" + URLEncoder.encode(js, StandardCharsets.UTF_8.name()).replace("+", "%20"))
        }
    }

    private fun createOrGetRuntime(resolved: Profile): GeckoRuntime {
        synchronized(BrowserActivity::class.java) {
            val sig = "${resolved.proxyEnabled}|${resolved.proxyType}|${resolved.proxyHost}|${resolved.proxyPort}|${resolved.language}|${resolved.effectiveWebRtc}|${resolved.geoEnabled}|${resolved.allowDevTools}"
            runtimeInstance?.let { existing ->
                log("RUNTIME", "Reusing existing GeckoRuntime sameConfig=${sig == activeConfigSignature}")
                return existing
            }
            val config = writeGeckoConfig(resolved)
            val contentBlocking = ContentBlocking.Settings.Builder()
                .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_ALL)
                .build()
            val settings = GeckoRuntimeSettings.Builder()
                .configFilePath(config.absolutePath)
                .contentBlocking(contentBlocking)
                .locales(arrayOf(resolved.language))
                .remoteDebuggingEnabled(resolved.allowDevTools)
                .build()
            log("RUNTIME", "Creating GeckoRuntime locale=${resolved.language} remoteDebugging=${resolved.allowDevTools}")
            val created = GeckoRuntime.create(this, settings)
            runtimeInstance = created
            activeConfigSignature = sig
            return created
        }
    }

    private fun writeGeckoConfig(resolved: Profile): File {
        val file = File(filesDir, "geckoview-config.yaml")
        val prefs = mutableListOf<String>()
        prefs += "  intl.accept_languages: \"${yamlEscape(resolved.language)}\""
        prefs += "  geo.enabled: ${resolved.geoEnabled && resolved.geoMode != "block"}"
        prefs += "  privacy.purge_trackers.enabled: false"

        when (resolved.effectiveWebRtc) {
            "disable" -> prefs += "  media.peerconnection.enabled: false"
            "real" -> {
                prefs += "  media.peerconnection.enabled: true"
                prefs += "  media.peerconnection.ice.no_host: false"
                prefs += "  media.peerconnection.ice.default_address_only: false"
            }
            else -> {
                prefs += "  media.peerconnection.enabled: true"
                prefs += "  media.peerconnection.ice.no_host: true"
                prefs += "  media.peerconnection.ice.default_address_only: true"
            }
        }

        if (resolved.isProxied) {
            val port = resolved.proxyPort.toIntOrNull() ?: 0
            val host = yamlEscape(resolved.proxyHost)
            prefs += "  network.proxy.type: 1"
            when (resolved.proxyType.lowercase()) {
                "socks4", "socks5" -> {
                    prefs += "  network.proxy.socks: \"$host\""
                    prefs += "  network.proxy.socks_port: $port"
                    prefs += "  network.proxy.socks_version: ${if (resolved.proxyType.lowercase() == "socks4") 4 else 5}"
                    prefs += "  network.proxy.socks_remote_dns: true"
                }
                else -> {
                    prefs += "  network.proxy.http: \"$host\""
                    prefs += "  network.proxy.http_port: $port"
                    prefs += "  network.proxy.ssl: \"$host\""
                    prefs += "  network.proxy.ssl_port: $port"
                }
            }
            prefs += "  network.proxy.no_proxies_on: \"localhost,127.0.0.1\""
        } else {
            prefs += "  network.proxy.type: 0"
        }

        val yaml = buildString {
            appendLine("prefs:")
            prefs.forEach { appendLine(it) }
        }
        file.writeText(yaml)
        log("RUNTIME", "Gecko prefs written count=${prefs.size}")
        return file
    }

    private fun yamlEscape(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\r", "").replace("\n", "")

    private fun logCookieSummary(cookies: JSONArray) {
        var expired = 0
        var httpOnly = 0
        var secure = 0
        val domains = linkedMapOf<String, Int>()
        val names = mutableListOf<String>()
        val nowSeconds = System.currentTimeMillis() / 1000
        for (i in 0 until cookies.length()) {
            val cookie = cookies.optJSONObject(i) ?: continue
            val domain = cookie.optString("domain").ifBlank {
                runCatching { java.net.URI(cookie.optString("url")).host ?: "" }.getOrElse { "" }
            }
            if (domain.isNotBlank()) domains[domain] = (domains[domain] ?: 0) + 1
            if (cookie.optBoolean("httpOnly", false)) httpOnly++
            if (cookie.optBoolean("secure", false)) secure++
            val rawExp = cookie.optDouble("expires", cookie.optDouble("expirationDate", 0.0))
            val expires = if (rawExp > 1e11) rawExp / 1000.0 else rawExp
            val isExpired = expires > 0 && expires < nowSeconds
            if (isExpired) expired++
            val cname = cookie.optString("name")
            if (cname.isNotBlank() && names.size < 25) {
                names += if (isExpired) "$cname(exp)" else cname
            }
        }
        val topDomains = domains.entries.sortedByDescending { it.value }.take(8).joinToString(", ") { "${it.key}:${it.value}" }
        log("COOKIES", "Summary total=${cookies.length()} expired=$expired httpOnly=$httpOnly secure=$secure topDomains=[$topDomains] names=[${names.joinToString(", ")}]")
    }

    private fun updateHistoryButtons() {
        backNavBtn.alpha = if (canGoBack) 1f else 0.38f
        backNavBtn.isEnabled = canGoBack
        forwardNavBtn.alpha = if (canGoForward) 1f else 0.38f
        forwardNavBtn.isEnabled = canGoForward
    }

    private fun showLoading(text: String) {
        log("UI", "showLoading: $text")
        if (::loadingStatus.isInitialized) loadingStatus.text = text
        if (::loadingOverlay.isInitialized && loadingOverlay.visibility != View.VISIBLE) {
            loadingOverlay.alpha = 1f
            loadingOverlay.visibility = View.VISIBLE
        }
    }

    private fun hideLoading() {
        if (::loadingOverlay.isInitialized && loadingOverlay.visibility == View.VISIBLE) {
            UiKit.fadeOut(loadingOverlay)
        }
    }

    private fun log(area: String, message: String) {
        AppLog.log(this, area, message)
    }

    override fun onDestroy() {
        log("BROWSER", "onDestroy isFinishing=$isFinishing launchId=$myLaunchId")
        mainHandler.removeCallbacks(fallbackRunnable)
        readyOpenRunnable?.let { mainHandler.removeCallbacks(it) }
        readyOpenRunnable = null
        pendingAndroidPermCallback?.reject()
        pendingAndroidPermCallback = null
        pendingFileResult?.let { res ->
            pendingFilePrompt?.let { prompt -> runCatching { res.complete(prompt.dismiss()) } }
        }
        pendingFilePrompt = null
        pendingFileResult = null
        downloadExecutor.shutdown()
        runCatching {
            if (::geckoView.isInitialized && geckoView.session != null) {
                geckoView.releaseSession()
            }
        }
        val toClose = tabs.toList()
        tabs.clear()
        toClose.forEach { t ->
            runCatching { t.session.close() }
                .onFailure { log("BROWSER", "GeckoSession close failed: ${it.javaClass.simpleName}") }
        }
        if (toClose.isEmpty()) {
            session?.let { s -> runCatching { s.close() } }
        }
        session = null
        bridgeExtension = null
        super.onDestroy()

        synchronized(BrowserActivity::class.java) {
            activeActivityCount = (activeActivityCount - 1).coerceAtLeast(0)
            if (isFinishing && activeActivityCount == 0) {
                val killer = Runnable {
                    synchronized(BrowserActivity::class.java) {
                        if (activeActivityCount == 0) {
                            log("BROWSER", "Terminating :browser process cleanly")
                            Process.killProcess(Process.myPid())
                        }
                    }
                }
                pendingKillRunnable = killer
                mainHandler.postDelayed(killer, 300)
            }
        }
    }

    private fun dp(value: Int): Int = UiKit.dp(this, value)

    companion object {
        @Volatile private var runtimeInstance: GeckoRuntime? = null
        @Volatile private var cookiePort: WebExtension.Port? = null
        @Volatile private var activeConfigSignature: String = ""
        @Volatile private var activeActivityCount: Int = 0
        @Volatile private var currentLaunchId: Long = 0L
        @Volatile private var pendingKillRunnable: Runnable? = null
    }
}
