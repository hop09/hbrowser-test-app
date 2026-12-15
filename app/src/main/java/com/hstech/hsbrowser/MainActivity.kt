package com.hstech.hsbrowser

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    private enum class Tab { HOME, PROFILES, DETAILS, ACCOUNT }
    private enum class SegmentFilter { ALL, PROXIED, DIRECT, SHARED }

    private lateinit var api: ApiClient
    private val executor = Executors.newSingleThreadExecutor()

    private var profiles: List<Profile> = emptyList()
    private var currentTab: Tab = Tab.HOME
    private var previousTab: Tab = Tab.HOME
    private var segmentFilter: SegmentFilter = SegmentFilter.ALL
    private var sortMode: ProfileSort = ProfileSort.LAST_USED_DESC
    private var activeTagFilter: String? = null
    private var searchQuery: String = ""
    private var selectedProfileId: String? = null
    private var syncStatusLabel: String = "Ready"
    private var isSyncing: Boolean = false

    private var contentContainer: FrameLayout? = null
    private var swipeRefresh: SwipeRefreshLayout? = null
    private var activeScrollView: View? = null
    private var syncFabIcon: ImageView? = null
    private var navSlots: Map<Tab, Pair<ImageView, TextView>> = emptyMap()
    private var profilesAdapter: ProfileAdapter? = null
    private var profilesCountLabel: TextView? = null
    private var sortPillLabel: TextView? = null
    private var inAddAccountFlow: Boolean = false

    private val storagePermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLog.clear(this)
        val uiPrefs = getSharedPreferences("hs_ui_prefs", MODE_PRIVATE)
        sortMode = ProfileSort.fromKey(uiPrefs.getString("profile_sort", null))
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        api = ApiClient(this)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (inAddAccountFlow && api.isLoggedIn) {
                    inAddAccountFlow = false
                    showShell()
                    return
                }
                if (!api.isLoggedIn) {
                    confirmExitApp()
                    return
                }
                when (currentTab) {
                    Tab.DETAILS -> switchTab(if (previousTab == Tab.PROFILES) Tab.PROFILES else Tab.HOME, slideRight = false)
                    Tab.PROFILES, Tab.ACCOUNT -> switchTab(Tab.HOME, slideRight = false)
                    Tab.HOME -> confirmExitApp()
                }
            }
        })

        if (api.isLoggedIn) {
            profiles = api.cachedProfiles()
            syncStatusLabel = if (profiles.isEmpty()) "Syncing..." else "${profiles.size} synced"
            showShell()
            loadProfiles()
        } else {
            showLogin()
        }
        if (savedInstanceState == null) {
            requestStartupStoragePermissions()
        }
        checkAppVersion(manual = false)
    }

    private fun confirmExitApp() {
        UiKit.showConfirmDialog(
            context = this,
            title = "Exit HS Browser?",
            message = "Are you sure you want to close the app?",
            confirmLabel = "Yes",
            cancelLabel = "No",
            destructive = true,
        ) {
            finish()
        }
    }

    private fun requestStartupStoragePermissions() {
        val required = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> listOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO,
            )
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> listOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
            )
            else -> listOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            )
        }
        val missing = required.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            storagePermissionLauncher.launch(missing.toTypedArray())
        }
    }

    override fun onResume() {
        super.onResume()
        profilesAdapter?.clearLaunchingState()
        if (api.isLoggedIn && currentTab == Tab.HOME && contentContainer != null) {
            renderCurrentTab(animate = false, slideRight = true)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdown()
    }

    private fun showLogin(initialRegister: Boolean = false, canCancel: Boolean = false) {
        inAddAccountFlow = canCancel
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        val (root, insetTargets) = AuthScreen.build(
            context = this,
            initialRegister = initialRegister,
            savedAccounts = api.getSavedAccounts(),
            canCancel = canCancel,
            onCancel = {
                inAddAccountFlow = false
                showShell()
            },
            onSelectSavedAccount = { acc ->
                performSwitchAccount(acc)
            },
            onSubmit = { registerMode, u, e, p, onError, onReset ->
                runAsync(
                    work = {
                        if (registerMode) {
                            api.register(u, e, p)
                        }
                        api.login(u, p)
                    },
                    done = {
                        inAddAccountFlow = false
                        profiles = api.cachedProfiles()
                        selectedProfileId = profiles.firstOrNull()?.id
                        currentTab = Tab.HOME
                        showShell()
                        loadProfiles()
                    },
                    fail = { err ->
                        onReset()
                        onError(err.message ?: "Authentication failed")
                    },
                )
            },
        )
        setContentView(root)
        UiKit.applySystemInsets(insetTargets.first, insetTargets.second)
    }

    private fun performSwitchAccount(acc: ApiClient.SavedAccount) {
        if (!api.switchAccount(acc.key)) return
        inAddAccountFlow = false
        profiles = api.cachedProfiles()
        selectedProfileId = profiles.firstOrNull()?.id
        segmentFilter = SegmentFilter.ALL
        activeTagFilter = null
        searchQuery = ""
        syncStatusLabel = "Syncing..."
        currentTab = Tab.HOME
        showShell()
        loadProfiles()
        toast("Switched to ${acc.label}")
    }

    private fun confirmRemoveSavedAccount(acc: ApiClient.SavedAccount) {
        UiKit.showConfirmDialog(
            context = this,
            title = "Remove ${acc.label}?",
            message = "This removes this saved session from the device.",
            confirmLabel = "Remove",
            cancelLabel = "Cancel",
            destructive = true,
        ) {
            api.removeAccount(acc.key)
            if (!api.isLoggedIn) {
                profiles = emptyList()
                selectedProfileId = null
                showLogin()
            } else {
                profiles = api.cachedProfiles()
                selectedProfileId = profiles.firstOrNull()?.id
                renderCurrentTab(animate = false, slideRight = true)
            }
        }
    }

    private fun openAccountSwitcherSheet() {
        val list = api.getSavedAccounts()
        if (list.isEmpty()) {
            showLogin(canCancel = api.isLoggedIn)
            return
        }
        ProfileSheets.showAccountsSheet(
            context = this,
            accounts = list,
            activeKey = api.activeAccountKey(),
            onSwitch = { acc -> performSwitchAccount(acc) },
            onRemove = { acc -> confirmRemoveSavedAccount(acc) },
            onAddAccount = { showLogin(initialRegister = false, canCancel = true) },
        )
    }

    private fun handleLogoutCurrent(expiredMessage: String? = null) {
        val next = api.logoutCurrentAccount()
        if (next != null) {
            profiles = api.cachedProfiles()
            selectedProfileId = profiles.firstOrNull()?.id
            currentTab = Tab.HOME
            showShell()
            loadProfiles()
            toast(
                if (expiredMessage.isNullOrBlank()) {
                    "Signed out. Switched to ${next.label}"
                } else {
                    "$expiredMessage Switched to ${next.label}"
                },
            )
        } else {
            profiles = emptyList()
            selectedProfileId = null
            if (!expiredMessage.isNullOrBlank()) toast(expiredMessage)
            showLogin()
        }
    }

    private fun showShell() {
        inAddAccountFlow = false
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        val shellFrame = FrameLayout(this)
        shellFrame.addView(
            UiKit.AmbientBackdropView(this, topBias = true),
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        contentContainer = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        swipeRefresh = SwipeRefreshLayout(this).apply {
            setColorSchemeColors(UiKit.emerald, UiKit.emerald2, UiKit.sky)
            setOnChildScrollUpCallback { _, _ -> activeScrollView?.canScrollVertically(-1) == true }
            setOnRefreshListener { loadProfiles() }
            addView(contentContainer)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        root.addView(swipeRefresh)

        // Pure iOS Frosted 4-Tab Bar (Home, Profiles, Details, Account)
        val bottomWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.argb(246, 255, 255, 255))
            elevation = dp(4).toFloat()
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        bottomWrap.addView(UiKit.dividerView(this))

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(7), dp(8), dp(6))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        val slotMap = linkedMapOf<Tab, Pair<ImageView, TextView>>()
        fun makeNavSlot(tab: Tab, label: String, icon: UiKit.IconKind): LinearLayout {
            val iv = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                }
            }
            val tv = UiKit.text(this, label, 10.5f, UiKit.muted, medium = true).apply {
                maxLines = 1
                gravity = Gravity.CENTER
                textAlignment = View.TEXT_ALIGNMENT_CENTER
                setPadding(0, dp(3), 0, 0)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            slotMap[tab] = iv to tv
            return LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setPadding(0, dp(4), 0, dp(2))
                addView(iv)
                addView(tv)
                UiKit.attachPressScale(this)
                setOnClickListener { switchTab(tab) }
            }
        }

        bar.addView(makeNavSlot(Tab.HOME, "Home", UiKit.IconKind.HOME))
        bar.addView(makeNavSlot(Tab.PROFILES, "Profiles", UiKit.IconKind.PROFILES))
        bar.addView(makeNavSlot(Tab.DETAILS, "Details", UiKit.IconKind.DETAILS))
        bar.addView(makeNavSlot(Tab.ACCOUNT, "Account", UiKit.IconKind.USER))

        navSlots = slotMap
        bottomWrap.addView(bar)
        root.addView(bottomWrap)
        shellFrame.addView(root)

        setContentView(shellFrame)
        UiKit.applySystemInsets(swipeRefresh!!, bar)
        updateNavHighlights()
        renderCurrentTab(animate = false, slideRight = true)
    }

    private fun switchTab(target: Tab, slideRight: Boolean = target.ordinal >= currentTab.ordinal) {
        if (target == currentTab && target != Tab.DETAILS) return
        previousTab = currentTab
        currentTab = target
        updateNavHighlights()
        renderCurrentTab(animate = true, slideRight = slideRight)
    }

    private fun updateNavHighlights() {
        val iconKinds = mapOf(
            Tab.HOME to UiKit.IconKind.HOME,
            Tab.PROFILES to UiKit.IconKind.PROFILES,
            Tab.DETAILS to UiKit.IconKind.DETAILS,
            Tab.ACCOUNT to UiKit.IconKind.USER,
        )
        for ((tab, pair) in navSlots) {
            val active = tab == currentTab
            val color = if (active) UiKit.emerald else UiKit.muted
            pair.first.setImageDrawable(UiKit.vectorIcon(this, iconKinds.getValue(tab), color, 22))
            pair.second.setTextColor(color)
            pair.second.typeface = Typeface.create(if (active) "sans-serif-medium" else "sans-serif", if (active) Typeface.BOLD else Typeface.NORMAL)
        }
        swipeRefresh?.isEnabled = currentTab == Tab.HOME || currentTab == Tab.PROFILES
    }

    private fun renderCurrentTab(animate: Boolean, slideRight: Boolean) {
        val container = contentContainer ?: return
        activeScrollView = null
        syncFabIcon = null
        val nextView = when (currentTab) {
            Tab.HOME -> buildHomeTab()
            Tab.PROFILES -> buildProfilesTab()
            Tab.DETAILS -> buildDetailsTab()
            Tab.ACCOUNT -> buildAccountTab()
        }
        if (animate) {
            UiKit.crossfadeContent(container, nextView, slideRight)
        } else {
            container.removeAllViews()
            container.addView(nextView)
        }
        if (isSyncing) startSyncSpin()
    }

    private fun buildSyncButton(): FrameLayout {
        val btn = UiKit.iconCircleButton(
            this,
            UiKit.IconKind.SYNC,
            UiKit.emerald,
            Color.argb(240, 255, 255, 255),
            Color.argb(14, 0, 0, 0),
            36,
            17,
        ) {
            loadProfiles()
        }
        syncFabIcon = btn.getChildAt(0) as? ImageView
        return btn
    }

    // -------------------------------------------------------------------------
    // Tab 1: Home (Apple Health / Settings Summary Aesthetics)
    // -------------------------------------------------------------------------
    private fun buildHomeTab(): View {
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(28))
        }

        // Clean top toolbar: Tag Filter left + Account Switcher + Sync right
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topBar.addView(
            UiKit.iconCircleButton(
                this,
                UiKit.IconKind.FILTER,
                UiKit.ink,
                Color.argb(240, 255, 255, 255),
                Color.argb(14, 0, 0, 0),
                36,
                16,
            ) {
                openTagFilterAndShowProfiles()
            },
        )
        topBar.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })

        val savedCount = api.getSavedAccounts().size
        val accountInitial = api.userLabel.firstOrNull()?.uppercase() ?: "H"
        val switcherPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiKit.rounded(this@MainActivity, Color.argb(242, 255, 255, 255), Color.argb(18, 0, 0, 0), 100, 1)
            setPadding(dp(4), dp(4), dp(10), dp(4))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36)).apply {
                rightMargin = dp(8)
            }
            UiKit.attachPressScale(this)
            setOnClickListener { openAccountSwitcherSheet() }
            addView(
                FrameLayout(this@MainActivity).apply {
                    background = UiKit.emeraldHero(this@MainActivity, 14)
                    layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
                    addView(UiKit.text(this@MainActivity, accountInitial, 12f, Color.WHITE, bold = true).apply {
                        layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
                    })
                },
            )
            addView(
                UiKit.text(
                    this@MainActivity,
                    if (savedCount > 1) "${api.userLabel} ($savedCount)" else api.userLabel,
                    12.5f,
                    UiKit.ink,
                    medium = true,
                ).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(dp(7), 0, 0, 0)
                },
            )
        }
        topBar.addView(switcherPill)
        topBar.addView(buildSyncButton())
        col.addView(topBar)

        // Large Title Header
        col.addView(
            UiKit.text(this, greetingLine(), 13.5f, UiKit.muted, medium = true).apply {
                setPadding(dp(2), dp(14), 0, 0)
            },
        )
        col.addView(
            UiKit.text(this, api.userLabel, 30f, UiKit.ink, bold = true).apply {
                setPadding(dp(2), dp(2), 0, dp(16))
            },
        )

        val proxiedCount = profiles.count { it.isProxied }
        val directCount = profiles.size - proxiedCount
        val sharedCount = profiles.count { it.isSharedByOther || it.isSharedWithOthers }

        // Clean Featured Summary Widget Card
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiKit.emeraldHero(this@MainActivity, 20)
            elevation = dp(4).toFloat()
            setPadding(dp(20), dp(18), dp(18), dp(18))
            UiKit.attachPressScale(this)
            setOnClickListener {
                segmentFilter = SegmentFilter.ALL
                activeTagFilter = null
                switchTab(Tab.PROFILES)
            }
        }
        val heroLeft = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        heroLeft.addView(
            UiKit.text(
                this,
                "Cloud Workspaces  •  $syncStatusLabel",
                12.5f,
                Color.argb(225, 255, 255, 255),
                medium = true,
            ),
        )
        heroLeft.addView(
            UiKit.text(this, "${profiles.size} Profiles", 29f, Color.WHITE, bold = true).apply {
                setPadding(0, dp(5), 0, dp(10))
            },
        )
        val heroPills = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun addHeroPill(text: String) {
            heroPills.addView(
                UiKit.badge(this, text, Color.WHITE, Color.argb(44, 255, 255, 255), 100).apply {
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        rightMargin = dp(6)
                    }
                },
            )
        }
        addHeroPill("$proxiedCount Proxied")
        addHeroPill("$directCount Direct")
        if (sharedCount > 0) addHeroPill("$sharedCount Shared")
        heroLeft.addView(heroPills)
        hero.addView(heroLeft)

        val heroTile = FrameLayout(this).apply {
            background = UiKit.rounded(this@MainActivity, Color.argb(42, 255, 255, 255), Color.argb(65, 255, 255, 255), 14, 1)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            addView(ImageView(this@MainActivity).apply {
                setImageDrawable(UiKit.vectorIcon(this@MainActivity, UiKit.IconKind.PROFILES, Color.WHITE, 22))
                layoutParams = FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
            })
        }
        hero.addView(heroTile)
        col.addView(hero)

        // Section 1: WORKSPACES (iOS Inset Grouped List)
        col.addView(sectionHeader("WORKSPACES", "See All") {
            segmentFilter = SegmentFilter.ALL
            activeTagFilter = null
            switchTab(Tab.PROFILES)
        })
        val workspacesCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.groupedCard(this@MainActivity, 16)
            elevation = UiKit.dpf(this@MainActivity, 1f)
        }
        workspacesCard.addView(workspaceRow("Proxied Profiles", "$proxiedCount", UiKit.IconKind.GLOBE, UiKit.emerald) {
            segmentFilter = SegmentFilter.PROXIED
            activeTagFilter = null
            switchTab(Tab.PROFILES)
        })
        workspacesCard.addView(UiKit.insetDividerView(this, 58))
        workspacesCard.addView(workspaceRow("Direct Route", "$directCount", UiKit.IconKind.SHIELD, UiKit.sky) {
            segmentFilter = SegmentFilter.DIRECT
            activeTagFilter = null
            switchTab(Tab.PROFILES)
        })
        workspacesCard.addView(UiKit.insetDividerView(this, 58))
        workspacesCard.addView(workspaceRow("Shared Profiles", "$sharedCount", UiKit.IconKind.SHARE, UiKit.violet) {
            segmentFilter = SegmentFilter.SHARED
            activeTagFilter = null
            switchTab(Tab.PROFILES)
        })
        col.addView(workspacesCard)

        // Section 2: RECENT (iOS Inset Grouped List with App Store style Open capsule)
        col.addView(sectionHeader("RECENT", "See All") {
            segmentFilter = SegmentFilter.ALL
            activeTagFilter = null
            switchTab(Tab.PROFILES)
        })
        val recentCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.groupedCard(this@MainActivity, 16)
            elevation = UiKit.dpf(this@MainActivity, 1f)
        }
        val recent = profiles
            .sortedByDescending {
                ProfileParser.parseIsoUtc(it.lastUsed.ifBlank { it.updatedAt }) ?: 0L
            }
            .take(3)
        if (recent.isEmpty()) {
            recentCard.addView(
                UiKit.text(
                    this,
                    if (isSyncing) "Syncing profiles from hbrowser.app..." else "No profiles yet. Tap Sync above.",
                    13.5f,
                    UiKit.muted,
                ).apply {
                    setPadding(dp(16), dp(20), dp(16), dp(20))
                    gravity = Gravity.CENTER
                },
            )
        } else {
            recent.forEachIndexed { idx, p ->
                if (idx > 0) recentCard.addView(UiKit.insetDividerView(this, 64))
                recentCard.addView(recentProfileRow(p))
            }
        }
        col.addView(recentCard)

        UiKit.animateIn(hero, 0, 10)
        UiKit.animateIn(workspacesCard, 45, 12)
        UiKit.animateIn(recentCard, 90, 14)
        scroll.addView(col)
        activeScrollView = scroll
        return scroll
    }

    private fun sectionHeader(title: String, actionLabel: String, onAction: () -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(20), dp(6), dp(8))
            addView(
                UiKit.text(this@MainActivity, title, 12f, UiKit.muted, medium = true).apply {
                    letterSpacing = 0.04f
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                },
            )
            addView(
                UiKit.text(this@MainActivity, actionLabel, 13.5f, UiKit.emerald, medium = true).apply {
                    setPadding(dp(8), dp(2), dp(4), dp(2))
                    setOnClickListener { onAction() }
                },
            )
        }
    }

    private fun workspaceRow(
        title: String,
        count: String,
        icon: UiKit.IconKind,
        iconBg: Int,
        onClick: () -> Unit,
    ): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            UiKit.attachPressScale(this)
            setOnClickListener { onClick() }
            addView(UiKit.iosSettingsIcon(this@MainActivity, icon, iconBg, 30, 16))
            addView(
                UiKit.text(this@MainActivity, title, 15.5f, UiKit.ink, medium = true).apply {
                    setPadding(dp(14), 0, dp(8), 0)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                },
            )
            addView(UiKit.text(this@MainActivity, count, 15f, UiKit.muted))
            addView(ImageView(this@MainActivity).apply {
                setImageDrawable(UiKit.vectorIcon(this@MainActivity, UiKit.IconKind.CHEVRON_RIGHT, UiKit.subtleText, 15))
                layoutParams = LinearLayout.LayoutParams(dp(15), dp(15)).apply { leftMargin = dp(6) }
            })
        }
    }

    private fun recentProfileRow(profile: Profile): LinearLayout {
        val (osKind, fg, bg) = UiKit.osPalette(profile.osName)
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(11), dp(14), dp(11))
            UiKit.attachPressScale(this)
            setOnClickListener {
                selectedProfileId = profile.id
                switchTab(Tab.DETAILS)
            }
            addView(UiKit.pastelBadgeIcon(this@MainActivity, osKind, fg, bg, 38, 18, circle = false))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, dp(8), 0)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(UiKit.text(this@MainActivity, profile.name, 15.5f, UiKit.ink, medium = true).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                addView(UiKit.text(this@MainActivity, "${profile.routeLabel} • ${profile.timeLabel}", 12f, UiKit.muted).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, dp(2), 0, 0)
                })
            })
            val openBtn = Button(this@MainActivity).apply {
                text = "Open"
                textSize = 13f
                setTextColor(UiKit.emerald)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                background = UiKit.rounded(this@MainActivity, UiKit.emeraldTint, Color.TRANSPARENT, 100, 0)
                isAllCaps = false
                stateListAnimator = null
                setPadding(dp(16), 0, dp(16), 0)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32))
                UiKit.attachPressScale(this)
                setOnClickListener {
                    isEnabled = false
                    text = "Opening..."
                    launchProfile(profile)
                }
            }
            addView(openBtn)
        }
    }

    // -------------------------------------------------------------------------
    // Tab 2: Profiles List (Apple Files / Contacts Style)
    // -------------------------------------------------------------------------
    private fun buildProfilesTab(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), 0)
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topBar.addView(
            UiKit.iconCircleButton(this, UiKit.IconKind.BACK, UiKit.emerald, Color.argb(240, 255, 255, 255)) {
                switchTab(Tab.HOME, slideRight = false)
            },
        )
        val titleWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(UiKit.text(this@MainActivity, "Profiles", 17.5f, UiKit.ink, bold = true).apply { gravity = Gravity.CENTER })
            profilesCountLabel = UiKit.text(this@MainActivity, "", 11.5f, UiKit.muted).apply { gravity = Gravity.CENTER }
            addView(profilesCountLabel)
        }
        topBar.addView(titleWrap)
        topBar.addView(
            UiKit.iconCircleButton(
                this,
                UiKit.IconKind.PLUS,
                Color.WHITE,
                UiKit.emerald,
                Color.TRANSPARENT,
            ) {
                openCreateProfileSheet()
            }.apply {
                (layoutParams as LinearLayout.LayoutParams).rightMargin = dp(6)
            },
        )
        topBar.addView(
            UiKit.iconCircleButton(
                this,
                UiKit.IconKind.FILTER,
                if (activeTagFilter != null) Color.WHITE else UiKit.ink,
                if (activeTagFilter != null) UiKit.emerald else Color.argb(240, 255, 255, 255),
            ) {
                openTagFilterAndShowProfiles()
            }.apply {
                (layoutParams as LinearLayout.LayoutParams).rightMargin = dp(6)
            },
        )
        topBar.addView(buildSyncButton())
        col.addView(topBar)

        // iOS Search Pill
        val (searchRow, searchInput) = UiKit.searchBar(this, "Search name, notes, tags, OS...", searchQuery)
        searchRow.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12)
        }
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString().orEmpty()
                applyProfileFilters()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        col.addView(searchRow)

        // Native iOS Segmented Control
        val segSwitch = UiKit.AnimatedPillSwitch(
            this,
            listOf("All", "Proxied", "Direct", "Shared"),
            segmentFilter.ordinal,
        ) { idx ->
            segmentFilter = SegmentFilter.entries[idx]
            applyProfileFilters()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36)).apply {
                topMargin = dp(10)
            }
        }
        col.addView(segSwitch)

        // Sort + Quick Actions Row
        val sortBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(2))
        }
        val sortPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiKit.rounded(this@MainActivity, UiKit.cardBg, UiKit.border, 100, 1)
            setPadding(dp(11), dp(6), dp(11), dp(6))
            UiKit.attachPressScale(this)
            setOnClickListener { openSortSheet() }
            addView(ImageView(this@MainActivity).apply {
                setImageDrawable(UiKit.vectorIcon(this@MainActivity, UiKit.IconKind.SORT, UiKit.emerald, 14))
                layoutParams = LinearLayout.LayoutParams(dp(14), dp(14)).apply { rightMargin = dp(6) }
            })
            val labelTv = UiKit.text(this@MainActivity, "Sort: ${sortMode.label}", 12f, UiKit.ink, medium = true)
            sortPillLabel = labelTv
            addView(labelTv)
            addView(ImageView(this@MainActivity).apply {
                setImageDrawable(UiKit.vectorIcon(this@MainActivity, UiKit.IconKind.CHEVRON_DOWN, UiKit.muted, 13))
                layoutParams = LinearLayout.LayoutParams(dp(13), dp(13)).apply { leftMargin = dp(4) }
            })
        }
        sortBar.addView(sortPill)
        sortBar.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        val createChip = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiKit.rounded(this@MainActivity, UiKit.emeraldTint, UiKit.emeraldBorder, 100, 1)
            setPadding(dp(11), dp(6), dp(12), dp(6))
            UiKit.attachPressScale(this)
            setOnClickListener { openCreateProfileSheet() }
            addView(ImageView(this@MainActivity).apply {
                setImageDrawable(UiKit.vectorIcon(this@MainActivity, UiKit.IconKind.PLUS, UiKit.emeraldDeep, 13))
                layoutParams = LinearLayout.LayoutParams(dp(13), dp(13)).apply { rightMargin = dp(4) }
            })
            addView(UiKit.text(this@MainActivity, "New Profile", 12f, UiKit.emeraldDeep, bold = true))
        }
        sortBar.addView(createChip)
        col.addView(sortBar)

        // Tag filter pills
        val tagCounts = collectTagCounts()
        if (tagCounts.isNotEmpty()) {
            val tagRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(10), 0, dp(2))
            }
            fun addTagPill(label: String, selected: Boolean, tagValue: String?) {
                val pill = UiKit.badge(
                    this,
                    label,
                    if (selected) Color.WHITE else UiKit.inkSoft,
                    if (selected) UiKit.emerald else UiKit.cardBg,
                    100,
                ).apply {
                    setPadding(dp(12), dp(5), dp(12), dp(5))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { rightMargin = dp(7) }
                    setOnClickListener {
                        activeTagFilter = tagValue
                        renderCurrentTab(animate = false, slideRight = true)
                    }
                }
                tagRow.addView(pill)
            }
            addTagPill("All (${profiles.size})", activeTagFilter == null, null)
            for ((tag, count) in tagCounts) {
                addTagPill("#$tag ($count)", activeTagFilter == tag, tag)
            }
            col.addView(HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(tagRow)
            })
        }

        val recycler = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            setPadding(0, dp(12), 0, dp(16))
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val adapter = ProfileAdapter(
            onSelect = { p ->
                selectedProfileId = p.id
                switchTab(Tab.DETAILS)
            },
            onLaunch = { p -> launchProfile(p) },
            onMore = { p -> openActionsFor(p) },
        )
        profilesAdapter = adapter
        recycler.adapter = adapter
        col.addView(recycler)
        activeScrollView = recycler

        applyProfileFilters()
        return col
    }

    private fun applyProfileFilters() {
        val q = searchQuery.trim().lowercase(Locale.US)
        val filtered = profiles.filter { p ->
            val segMatch = when (segmentFilter) {
                SegmentFilter.ALL -> true
                SegmentFilter.PROXIED -> p.isProxied
                SegmentFilter.DIRECT -> !p.isProxied
                SegmentFilter.SHARED -> p.isSharedByOther || p.isSharedWithOthers
            }
            val tagMatch = activeTagFilter == null || p.tags.any { it.equals(activeTagFilter, ignoreCase = true) }
            val queryMatch = q.isBlank() ||
                p.name.lowercase(Locale.US).contains(q) ||
                p.notes.lowercase(Locale.US).contains(q) ||
                p.routeLabel.lowercase(Locale.US).contains(q) ||
                p.osName.lowercase(Locale.US).contains(q) ||
                p.tags.any { it.lowercase(Locale.US).contains(q) }
            segMatch && tagMatch && queryMatch
        }
        val sorted = ProfileSort.sort(filtered, sortMode)
        profilesAdapter?.submit(sorted)
        sortPillLabel?.text = "Sort: ${sortMode.label}"
        val tagDesc = activeTagFilter?.let { " • #$it" }.orEmpty()
        profilesCountLabel?.text = "${sorted.size} of ${profiles.size}$tagDesc"
    }

    // -------------------------------------------------------------------------
    // Tab 3: Profile Details (iOS Settings Inspector)
    // -------------------------------------------------------------------------
    private fun buildDetailsTab(): View {
        val target = profiles.firstOrNull { it.id == selectedProfileId } ?: profiles.firstOrNull()
        if (target != null) selectedProfileId = target.id

        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(10))
        }
        topBar.addView(
            UiKit.iconCircleButton(this, UiKit.IconKind.BACK, UiKit.emerald, Color.argb(240, 255, 255, 255)) {
                switchTab(if (previousTab == Tab.PROFILES) Tab.PROFILES else Tab.HOME, slideRight = false)
            },
        )
        topBar.addView(UiKit.text(this, "Profile Details", 17.5f, UiKit.ink, bold = true).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (target != null) {
            topBar.addView(
                UiKit.iconCircleButton(this, UiKit.IconKind.MORE, UiKit.ink, Color.argb(240, 255, 255, 255)) {
                    openActionsFor(target)
                },
            )
        } else {
            topBar.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)) })
        }
        wrap.addView(topBar)

        if (target == null) {
            val empty = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(24), dp(48), dp(24), dp(24))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
                addView(UiKit.text(this@MainActivity, "No Profile Selected", 18f, UiKit.ink, bold = true))
                addView(UiKit.text(this@MainActivity, "Sync profiles or select one from Profiles to inspect its settings.", 13.5f, UiKit.muted).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(8), 0, dp(18))
                })
                addView(UiKit.primaryButton(this@MainActivity, "Browse Profiles").apply {
                    layoutParams = LinearLayout.LayoutParams(dp(200), dp(46))
                    setOnClickListener { switchTab(Tab.PROFILES) }
                })
            }
            wrap.addView(empty)
            return wrap
        }

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        scroll.addView(
            ProfileSheets.buildDetailsView(
                context = this,
                profile = target,
                onLaunch = { p -> launchProfile(p) },
                onShare = { p -> openShareFor(p) },
                onRevokeShare = { p, username -> revokeShareFor(p, username) {} },
                onDelete = { p -> openDeleteFor(p) },
            ),
        )
        wrap.addView(scroll)
        return wrap
    }

    // -------------------------------------------------------------------------
    // Tab 4: Account & Logs (Apple Account Settings style)
    // -------------------------------------------------------------------------
    private fun buildAccountTab(): View {
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(28))
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topBar.addView(
            UiKit.iconCircleButton(this, UiKit.IconKind.BACK, UiKit.emerald, Color.argb(240, 255, 255, 255)) {
                switchTab(Tab.HOME, slideRight = false)
            },
        )
        topBar.addView(UiKit.text(this, "Account", 17.5f, UiKit.ink, bold = true).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        topBar.addView(buildSyncButton())
        col.addView(topBar)
        col.addView(UiKit.spacer(this, 16))

        // Apple ID style Account Banner Card
        val accountCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiKit.groupedCard(this@MainActivity, 16)
            elevation = UiKit.dpf(this@MainActivity, 1f)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        val initial = api.userLabel.firstOrNull()?.uppercase() ?: "H"
        accountCard.addView(
            FrameLayout(this).apply {
                background = UiKit.emeraldHero(this@MainActivity, 28)
                layoutParams = LinearLayout.LayoutParams(dp(52), dp(52))
                addView(UiKit.text(this@MainActivity, initial, 20f, Color.WHITE, bold = true).apply {
                    layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
                })
            },
        )
        accountCard.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(UiKit.text(this@MainActivity, api.userLabel, 18f, UiKit.ink, bold = true))
            addView(UiKit.text(this@MainActivity, "${api.userHandle.ifBlank { "hbrowser.app" }} • ${profiles.size} profiles", 12.5f, UiKit.muted).apply {
                setPadding(0, dp(3), 0, 0)
            })
        })
        val (_, installedVersionName) = VersionChecker.getInstalledVersion(this)
        accountCard.addView(UiKit.badge(this, "v$installedVersionName", UiKit.emerald, UiKit.emeraldTint))
        col.addView(accountCard)

        // Multi-User Accounts & Switcher Section
        col.addView(
            UiKit.text(this, "ACCOUNTS", 12f, UiKit.muted, medium = true).apply {
                letterSpacing = 0.04f
                setPadding(dp(14), dp(20), 0, dp(8))
            },
        )
        val accountsCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.groupedCard(this@MainActivity, 16)
            elevation = UiKit.dpf(this@MainActivity, 1f)
        }
        val savedAccounts = api.getSavedAccounts()
        val activeKey = api.activeAccountKey()
        savedAccounts.forEachIndexed { idx, acc ->
            if (idx > 0) accountsCard.addView(UiKit.insetDividerView(this, 62))
            val isActive = acc.key == activeKey
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(11), dp(12), dp(11))
                UiKit.attachPressScale(this)
                setOnClickListener {
                    if (!isActive) performSwitchAccount(acc)
                }
            }
            row.addView(
                FrameLayout(this).apply {
                    background = if (isActive) UiKit.emeraldHero(this@MainActivity, 18) else UiKit.rounded(this@MainActivity, UiKit.fieldFill, Color.TRANSPARENT, 18, 0)
                    layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
                    addView(
                        UiKit.text(this@MainActivity, acc.initial, 14f, if (isActive) Color.WHITE else UiKit.ink, bold = true).apply {
                            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
                        },
                    )
                },
            )
            row.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, dp(8), 0)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(UiKit.text(this@MainActivity, acc.label, 15f, UiKit.ink, bold = isActive, medium = !isActive))
                if (acc.handle.isNotBlank()) {
                    addView(UiKit.text(this@MainActivity, acc.handle, 12f, UiKit.muted).apply {
                        setPadding(0, dp(2), 0, 0)
                    })
                }
            })
            if (isActive) {
                row.addView(UiKit.badge(this, "Active", UiKit.emerald, UiKit.emeraldTint))
            } else {
                row.addView(
                    UiKit.badge(this, "Switch", UiKit.sky, UiKit.skyTint).apply {
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            rightMargin = dp(6)
                        }
                    },
                )
                row.addView(
                    UiKit.iconCircleButton(this, UiKit.IconKind.CLOSE, UiKit.rose, UiKit.roseTint, Color.TRANSPARENT, 28, 12) {
                        confirmRemoveSavedAccount(acc)
                    },
                )
            }
            accountsCard.addView(row)
        }
        if (savedAccounts.isNotEmpty()) {
            accountsCard.addView(UiKit.insetDividerView(this, 62))
        }
        val addAccountRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            UiKit.attachPressScale(this)
            setOnClickListener { showLogin(initialRegister = false, canCancel = true) }
            addView(UiKit.iosSettingsIcon(this@MainActivity, UiKit.IconKind.PLUS, UiKit.sky, 34, 16))
            addView(
                UiKit.text(this@MainActivity, "Add Account", 15f, UiKit.sky, medium = true).apply {
                    setPadding(dp(12), 0, dp(8), 0)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                },
            )
            addView(ImageView(this@MainActivity).apply {
                setImageDrawable(UiKit.vectorIcon(this@MainActivity, UiKit.IconKind.CHEVRON_RIGHT, UiKit.subtleText, 15))
            })
        }
        accountsCard.addView(addAccountRow)
        col.addView(accountsCard)

        // App Info & Version Section
        col.addView(
            UiKit.text(this, "APPLICATION", 12f, UiKit.muted, medium = true).apply {
                letterSpacing = 0.04f
                setPadding(dp(14), dp(20), 0, dp(8))
            },
        )
        val envCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.groupedCard(this@MainActivity, 16)
            elevation = UiKit.dpf(this@MainActivity, 1f)
        }
        fun addInfoRow(label: String, value: String, onClick: (() -> Unit)? = null) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(13), dp(16), dp(13))
                if (onClick != null) {
                    UiKit.attachPressScale(this)
                    setOnClickListener { onClick() }
                }
                addView(UiKit.text(this@MainActivity, label, 15f, UiKit.ink, medium = true).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(UiKit.text(this@MainActivity, value, 14f, if (onClick != null) UiKit.emerald else UiKit.muted, medium = onClick != null))
                if (onClick != null) {
                    addView(ImageView(this@MainActivity).apply {
                        setImageDrawable(UiKit.vectorIcon(this@MainActivity, UiKit.IconKind.CHEVRON_RIGHT, UiKit.subtleText, 15))
                        layoutParams = LinearLayout.LayoutParams(dp(15), dp(15)).apply { leftMargin = dp(6) }
                    })
                }
            }
            envCard.addView(row)
        }
        addInfoRow("Version", installedVersionName)
        envCard.addView(UiKit.insetDividerView(this, 16))
        addInfoRow("Check for Updates", "Latest Release") {
            toast("Checking for updates...")
            checkAppVersion(manual = true)
        }
        col.addView(envCard)

        // Standalone Destructive Sign Out Row (classic iOS Settings pattern)
        col.addView(UiKit.spacer(this, 16))
        val hasOthers = savedAccounts.count { it.key != activeKey } > 0
        val signOutCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = UiKit.groupedCard(this@MainActivity, 14)
            elevation = UiKit.dpf(this@MainActivity, 1f)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            UiKit.attachPressScale(this)
            setOnClickListener {
                UiKit.showConfirmDialog(
                    context = this@MainActivity,
                    title = "Sign Out ${api.userLabel}?",
                    message = if (hasOthers) {
                        "This removes the current account and switches to your next saved account."
                    } else {
                        "You can sign back in anytime using your hbrowser.app credentials."
                    },
                    confirmLabel = "Sign Out",
                    cancelLabel = "Cancel",
                    destructive = true,
                ) {
                    handleLogoutCurrent()
                }
            }
            addView(UiKit.text(this@MainActivity, "Sign Out", 15.5f, UiKit.rose, bold = true))
        }
        col.addView(signOutCard)

        scroll.addView(col)
        activeScrollView = scroll
        return scroll
    }

    // -------------------------------------------------------------------------
    // Actions: Sync, Share, Revoke, Delete, Filter, Launch
    // -------------------------------------------------------------------------
    private fun loadProfiles() {
        isSyncing = true
        syncStatusLabel = "Syncing..."
        startSyncSpin()
        runAsync(
            work = { api.loadProfiles() },
            done = { loaded ->
                isSyncing = false
                stopSyncSpin()
                swipeRefresh?.isRefreshing = false
                profiles = loaded
                syncStatusLabel = "${loaded.size} synced"
                if (selectedProfileId == null || profiles.none { it.id == selectedProfileId }) {
                    selectedProfileId = profiles.firstOrNull()?.id
                }
                if (currentTab == Tab.PROFILES) {
                    applyProfileFilters()
                } else {
                    renderCurrentTab(animate = false, slideRight = true)
                }
            },
            fail = { err ->
                isSyncing = false
                stopSyncSpin()
                swipeRefresh?.isRefreshing = false
                if (err is AuthExpiredException) {
                    handleLogoutCurrent(err.message ?: "Session expired.")
                    return@runAsync
                }
                syncStatusLabel = "Sync failed"
                toast(err.message ?: "Profile sync failed")
                if (currentTab == Tab.HOME) renderCurrentTab(animate = false, slideRight = true)
            },
        )
    }

    private fun openActionsFor(profile: Profile) {
        ProfileSheets.showActionsSheet(
            context = this,
            profile = profile,
            onDetails = {
                selectedProfileId = profile.id
                switchTab(Tab.DETAILS)
            },
            onLaunch = { launchProfile(profile) },
            onShare = { openShareFor(profile) },
            onDelete = { openDeleteFor(profile) },
        )
    }

    private fun openShareFor(profile: Profile) {
        if (profile.isReadOnly) {
            toast("Read-only shared profiles cannot be reshared.")
            return
        }
        ProfileSheets.showShareSheet(
            context = this,
            profile = profile,
            onShareSubmit = { username, permission, done ->
                runAsync(
                    work = {
                        api.shareProfile(profile.id, username, permission)
                        api.loadProfiles()
                    },
                    done = { updated ->
                        profiles = updated
                        done(null)
                        toast("Profile shared with $username ($permission)")
                        renderCurrentTab(animate = false, slideRight = true)
                    },
                    fail = { err ->
                        if (err is AuthExpiredException) {
                            done(null)
                            handleLogoutCurrent(err.message ?: "Session expired.")
                        } else {
                            done(err.message ?: "Share failed")
                        }
                    },
                )
            },
            onRevoke = { username, done ->
                revokeShareFor(profile, username, done)
            },
        )
    }

    private fun revokeShareFor(profile: Profile, username: String, done: (String?) -> Unit) {
        runAsync(
            work = {
                api.unshareProfile(profile.id, username)
                api.loadProfiles()
            },
            done = { updated ->
                profiles = updated
                done(null)
                toast("Removed access for $username")
                renderCurrentTab(animate = false, slideRight = true)
            },
            fail = { err ->
                if (err is AuthExpiredException) {
                    done(null)
                    handleLogoutCurrent(err.message ?: "Session expired.")
                } else {
                    done(err.message ?: "Unshare failed")
                    toast(err.message ?: "Unshare failed")
                }
            },
        )
    }

    private fun openDeleteFor(profile: Profile) {
        if (profile.isReadOnly) {
            toast("Read-only shared profiles cannot be deleted.")
            return
        }
        ProfileSheets.showDeleteSheet(this, profile) { done ->
            runAsync(
                work = {
                    api.deleteProfile(profile.id)
                    api.loadProfiles()
                },
                done = { updated ->
                    profiles = updated
                    if (selectedProfileId == profile.id) {
                        selectedProfileId = profiles.firstOrNull()?.id
                    }
                    done(null)
                    toast("Profile deleted")
                    if (currentTab == Tab.DETAILS) {
                        switchTab(Tab.PROFILES, slideRight = false)
                    } else {
                        renderCurrentTab(animate = false, slideRight = true)
                    }
                },
                fail = { err ->
                    if (err is AuthExpiredException) {
                        done(null)
                        handleLogoutCurrent(err.message ?: "Session expired.")
                    } else {
                        done(err.message ?: "Delete failed")
                    }
                },
            )
        }
    }

    private fun openTagFilterAndShowProfiles() {
        val counts = collectTagCounts()
        ProfileSheets.showTagFilterSheet(this, counts, activeTagFilter) { picked ->
            activeTagFilter = picked
            if (currentTab == Tab.PROFILES) {
                renderCurrentTab(animate = false, slideRight = true)
            } else {
                switchTab(Tab.PROFILES)
            }
        }
    }

    private fun collectTagCounts(): List<Pair<String, Int>> {
        val counts = linkedMapOf<String, Int>()
        for (p in profiles) {
            for (tag in p.tags) {
                counts[tag] = (counts[tag] ?: 0) + 1
            }
        }
        return counts.entries.sortedByDescending { it.value }.map { it.key to it.value }
    }

    private fun openSortSheet() {
        ProfileSheets.showSortSheet(this, sortMode) { picked ->
            sortMode = picked
            getSharedPreferences("hs_ui_prefs", MODE_PRIVATE)
                .edit()
                .putString("profile_sort", picked.key)
                .apply()
            applyProfileFilters()
        }
    }

    private fun openCreateProfileSheet() {
        ProfileSheets.showCreateProfileSheet(this) { input, onDone ->
            runAsync(
                work = { api.createProfile(input) },
                done = { created ->
                    onDone(null)
                    profiles = listOf(created) + profiles.filterNot { it.id == created.id }
                    selectedProfileId = created.id
                    syncStatusLabel = "${profiles.size} synced"
                    if (currentTab == Tab.PROFILES) applyProfileFilters()
                    toast("Profile \"${created.name}\" created & synced")
                    loadProfiles()
                },
                fail = { err ->
                    if (err is AuthExpiredException) {
                        onDone(null)
                        handleLogoutCurrent(err.message ?: "Session expired.")
                    } else {
                        onDone(err.message ?: "Failed to create profile")
                    }
                },
            )
        }
    }

    private fun checkAppVersion(manual: Boolean) {
        runAsync(
            work = { VersionChecker.check(this) },
            done = { res ->
                res.onSuccess { info ->
                    if (info.isUpdateAvailable) {
                        UiKit.showUpdateDialog(this, info)
                    } else if (manual) {
                        toast("You are using the latest version (${info.currentName}).")
                    }
                }.onFailure {
                    if (manual) {
                        toast("Unable to check for updates right now.")
                    }
                }
            },
            fail = {
                if (manual) {
                    toast("Unable to check for updates right now.")
                }
            },
        )
    }

    private fun launchProfile(profile: Profile) {
        if (profile.usesUnsupportedSocksAuth) {
            toast("Authenticated ${profile.proxyType.uppercase()} proxy is not supported on mobile yet.")
        }
        AppLog.clear(this)
        val intent = Intent(this, BrowserActivity::class.java).apply {
            putExtra("profile", profile.rawJson)
        }
        startActivity(intent)
    }

    private fun startSyncSpin() {
        val icon = syncFabIcon ?: return
        icon.animate().cancel()
        icon.rotation = 0f
        icon.animate()
            .rotationBy(360f)
            .setDuration(750)
            .setInterpolator(LinearInterpolator())
            .withEndAction { if (isSyncing) startSyncSpin() else icon.rotation = 0f }
            .start()
    }

    private fun stopSyncSpin() {
        syncFabIcon?.let {
            it.animate().cancel()
            it.rotation = 0f
        }
    }

    private fun greetingLine(): String {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when {
            hour < 12 -> "Good Morning"
            hour < 17 -> "Good Afternoon"
            else -> "Good Evening"
        }
    }

    private fun <T> runAsync(work: () -> T, done: (T) -> Unit, fail: (Throwable) -> Unit) {
        executor.execute {
            try {
                val result = work()
                runOnUiThread { if (!isFinishing && !isDestroyed) done(result) }
            } catch (t: Throwable) {
                runOnUiThread { if (!isFinishing && !isDestroyed) fail(t) }
            }
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun dp(value: Int): Int = UiKit.dp(this, value)
}
