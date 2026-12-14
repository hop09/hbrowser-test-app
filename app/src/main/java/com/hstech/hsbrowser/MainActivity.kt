package com.hstech.hsbrowser

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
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

    private val storagePermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
            val denied = results.filterValues { !it }.keys
            if (denied.isNotEmpty()) {
                AppLog.log(this, "PERM", "Startup storage permissions denied: ${denied.joinToString(",")}")
            } else if (results.isNotEmpty()) {
                AppLog.log(this, "PERM", "Startup storage permissions granted")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        api = ApiClient(this)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!api.isLoggedIn) {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    return
                }
                when (currentTab) {
                    Tab.DETAILS -> switchTab(if (previousTab == Tab.PROFILES) Tab.PROFILES else Tab.HOME, slideRight = false)
                    Tab.PROFILES, Tab.ACCOUNT -> switchTab(Tab.HOME, slideRight = false)
                    Tab.HOME -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })

        if (api.isLoggedIn) {
            profiles = api.cachedProfiles()
            syncStatusLabel = if (profiles.isEmpty()) "Syncing..." else "${profiles.size} cached"
            showShell()
            loadProfiles()
        } else {
            showLogin()
        }
        if (savedInstanceState == null) {
            requestStartupStoragePermissions()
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

    private fun showLogin(initialRegister: Boolean = false) {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        val (root, insetTargets) = AuthScreen.build(
            context = this,
            initialRegister = initialRegister,
            onSubmit = { registerMode, u, e, p, onError, onReset ->
                runAsync(
                    work = {
                        if (registerMode) {
                            api.register(u, e, p)
                        }
                        api.login(u, p)
                    },
                    done = {
                        profiles = api.cachedProfiles()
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

    private fun showShell() {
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
            clipChildren = false
            clipToPadding = false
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

        // Bottom 5-slot Bar matching the reference layout (Home, Profiles, Center Sync FAB, Details, Profile)
        val bottomWrap = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiKit.rounded(this@MainActivity, Color.argb(250, 255, 255, 255), UiKit.border, 0, 0)
            elevation = dp(8).toFloat()
            setPadding(dp(8), dp(10), dp(8), dp(10))
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
                topMargin = dp(18)
            }
        }

        val slotMap = linkedMapOf<Tab, Pair<ImageView, TextView>>()
        fun makeNavSlot(tab: Tab, label: String, icon: UiKit.IconKind): LinearLayout {
            val iv = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(20), dp(20)).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                }
            }
            val tv = UiKit.text(this, label, 10.5f, UiKit.muted, medium = true).apply {
                maxLines = 1
                gravity = Gravity.CENTER
                textAlignment = View.TEXT_ALIGNMENT_CENTER
                setPadding(0, dp(4), 0, 0)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            slotMap[tab] = iv to tv
            return LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setPadding(0, dp(4), 0, dp(4))
                addView(iv)
                addView(tv)
                UiKit.attachPressScale(this)
                setOnClickListener { switchTab(tab) }
            }
        }

        bar.addView(makeNavSlot(Tab.HOME, "Home", UiKit.IconKind.HOME))
        bar.addView(makeNavSlot(Tab.PROFILES, "Profiles", UiKit.IconKind.PROFILES))
        // Center spacer reserved for floating emerald Sync button
        bar.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
        })
        bar.addView(makeNavSlot(Tab.DETAILS, "Details", UiKit.IconKind.DETAILS))
        bar.addView(makeNavSlot(Tab.ACCOUNT, "Profile", UiKit.IconKind.USER))

        val fab = FrameLayout(this).apply {
            background = UiKit.emeraldPill(this@MainActivity, 27)
            elevation = dp(14).toFloat()
            layoutParams = FrameLayout.LayoutParams(dp(54), dp(54), Gravity.TOP or Gravity.CENTER_HORIZONTAL)
            val icon = ImageView(this@MainActivity).apply {
                setImageDrawable(UiKit.vectorIcon(this@MainActivity, UiKit.IconKind.SYNC, Color.WHITE, 22))
                layoutParams = FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER)
            }
            syncFabIcon = icon
            addView(icon)
            UiKit.attachPressScale(this)
            setOnClickListener { loadProfiles() }
        }

        bottomWrap.addView(bar)
        bottomWrap.addView(UiKit.dividerView(this).apply {
            elevation = dp(9).toFloat()
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1).coerceAtLeast(1), Gravity.TOP).apply {
                topMargin = dp(18)
            }
        })
        bottomWrap.addView(fab)
        navSlots = slotMap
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
            pair.first.setImageDrawable(UiKit.vectorIcon(this, iconKinds.getValue(tab), color, 20))
            pair.second.setTextColor(color)
            pair.second.typeface = Typeface.create("sans-serif", if (active) Typeface.BOLD else Typeface.NORMAL)
        }
        swipeRefresh?.isEnabled = currentTab == Tab.HOME || currentTab == Tab.PROFILES
    }

    private fun renderCurrentTab(animate: Boolean, slideRight: Boolean) {
        val container = contentContainer ?: return
        activeScrollView = null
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
    }

    // -------------------------------------------------------------------------
    // Tab 1: Home (Matches Reference Screen 1 structure in HS Emerald Theme)
    // -------------------------------------------------------------------------
    private fun buildHomeTab(): View {
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(24))
        }

        // Top Bar: Menu / Filter circle on left + Logs Bell circle on right
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topBar.addView(UiKit.iconCircleButton(this, UiKit.IconKind.MENU, UiKit.ink, Color.argb(235, 255, 255, 255)) {
            openTagFilterAndShowProfiles()
        }.apply {
            elevation = dp(3).toFloat()
        })
        topBar.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        topBar.addView(UiKit.iconCircleButton(this, UiKit.IconKind.BELL, UiKit.ink, Color.argb(235, 255, 255, 255)) {
            switchTab(Tab.ACCOUNT)
        }.apply {
            elevation = dp(3).toFloat()
        })
        col.addView(topBar)

        // Greeting Header
        col.addView(UiKit.text(this, greetingLine(), 13.5f, UiKit.muted, medium = true).apply {
            setPadding(0, dp(16), 0, 0)
        })
        col.addView(UiKit.text(this, "${api.userLabel} 👋", 23f, UiKit.ink, bold = true).apply {
            setPadding(0, dp(3), 0, dp(16))
        })

        // Emerald Gradient Hero Card (Synced Profiles)
        val proxiedCount = profiles.count { it.isProxied }
        val directCount = profiles.size - proxiedCount
        val sharedCount = profiles.count { it.isSharedByOther || it.isSharedWithOthers }

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = UiKit.emeraldHero(this@MainActivity, 24)
            elevation = dp(8).toFloat()
            setPadding(dp(20), dp(20), dp(20), dp(20))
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
        heroLeft.addView(UiKit.text(this, "Synced Profiles  •  $syncStatusLabel", 12.5f, Color.argb(225, 232, 245, 239), medium = true))
        heroLeft.addView(UiKit.text(this, "${profiles.size} Profiles", 30f, Color.WHITE, bold = true).apply {
            setPadding(0, dp(6), 0, dp(8))
        })
        val heroPills = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun addHeroPill(text: String) {
            heroPills.addView(UiKit.badge(this, text, Color.WHITE, Color.argb(46, 255, 255, 255), 10).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    rightMargin = dp(6)
                }
            })
        }
        addHeroPill("$proxiedCount Proxied")
        addHeroPill("$directCount Direct")
        if (sharedCount > 0) addHeroPill("$sharedCount Shared")
        heroLeft.addView(heroPills)
        hero.addView(heroLeft)

        val heroTile = FrameLayout(this).apply {
            background = UiKit.rounded(this@MainActivity, Color.argb(48, 255, 255, 255), Color.argb(85, 255, 255, 255), 18, 1)
            layoutParams = LinearLayout.LayoutParams(dp(54), dp(54))
            addView(ImageView(this@MainActivity).apply {
                setImageDrawable(UiKit.vectorIcon(this@MainActivity, UiKit.IconKind.PROFILES, Color.WHITE, 24))
                layoutParams = FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER)
            })
        }
        hero.addView(heroTile)
        col.addView(hero)

        // Section 1: Workspaces Card (Accounts-style grouped rows)
        col.addView(sectionHeader("Workspaces", "See All") {
            segmentFilter = SegmentFilter.ALL
            activeTagFilter = null
            switchTab(Tab.PROFILES)
        })
        val workspacesCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.glassCard(this@MainActivity, 20)
            elevation = dp(2).toFloat()
            setPadding(dp(14), dp(6), dp(14), dp(6))
        }
        workspacesCard.addView(workspaceRow("Proxied Profiles", "$proxiedCount", UiKit.IconKind.GLOBE, UiKit.emerald, UiKit.emeraldTint) {
            segmentFilter = SegmentFilter.PROXIED
            activeTagFilter = null
            switchTab(Tab.PROFILES)
        })
        workspacesCard.addView(UiKit.dividerView(this, 4))
        workspacesCard.addView(workspaceRow("Direct Route", "$directCount", UiKit.IconKind.SHIELD, UiKit.sky, UiKit.skyTint) {
            segmentFilter = SegmentFilter.DIRECT
            activeTagFilter = null
            switchTab(Tab.PROFILES)
        })
        workspacesCard.addView(UiKit.dividerView(this, 4))
        workspacesCard.addView(workspaceRow("Shared Profiles", "$sharedCount", UiKit.IconKind.SHARE, UiKit.violet, UiKit.violetTint) {
            segmentFilter = SegmentFilter.SHARED
            activeTagFilter = null
            switchTab(Tab.PROFILES)
        })
        col.addView(workspacesCard)

        // Section 2: Recent Profiles / Quick Launch (replaces unneeded Donut Chart cleanly)
        col.addView(sectionHeader("Recent Profiles", "See All") {
            segmentFilter = SegmentFilter.ALL
            activeTagFilter = null
            switchTab(Tab.PROFILES)
        })
        val recentCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.glassCard(this@MainActivity, 20)
            elevation = dp(2).toFloat()
            setPadding(dp(14), dp(8), dp(14), dp(8))
        }
        val recent = profiles
            .sortedByDescending {
                ProfileParser.parseIsoUtc(it.lastUsed.ifBlank { it.updatedAt }) ?: 0L
            }
            .take(3)
        if (recent.isEmpty()) {
            recentCard.addView(
                UiKit.text(this, if (isSyncing) "Loading profiles from hbrowser.app..." else "No profiles yet. Tap Sync below.", 13f, UiKit.muted).apply {
                    setPadding(dp(4), dp(16), dp(4), dp(16))
                    gravity = Gravity.CENTER
                },
            )
        } else {
            recent.forEachIndexed { idx, p ->
                if (idx > 0) recentCard.addView(UiKit.dividerView(this, 4))
                recentCard.addView(recentProfileRow(p))
            }
        }
        col.addView(recentCard)
        UiKit.animateIn(hero, 0, 14)
        UiKit.animateIn(workspacesCard, 65, 16)
        UiKit.animateIn(recentCard, 125, 18)
        scroll.addView(col)
        activeScrollView = scroll
        return scroll
    }

    private fun sectionHeader(title: String, actionLabel: String, onAction: () -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(18), dp(2), dp(10))
            addView(UiKit.text(this@MainActivity, title, 16.5f, UiKit.ink, bold = true).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(UiKit.text(this@MainActivity, "$actionLabel ›", 13f, UiKit.emerald, bold = true).apply {
                setPadding(dp(8), dp(4), dp(2), dp(4))
                setOnClickListener { onAction() }
            })
        }
    }

    private fun workspaceRow(
        title: String,
        count: String,
        icon: UiKit.IconKind,
        fg: Int,
        bg: Int,
        onClick: () -> Unit,
    ): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(11), dp(2), dp(11))
            UiKit.attachPressScale(this)
            setOnClickListener { onClick() }
            addView(UiKit.pastelBadgeIcon(this@MainActivity, icon, fg, bg, 38, 18, false))
            addView(UiKit.text(this@MainActivity, title, 14.5f, UiKit.ink, medium = true).apply {
                setPadding(dp(12), 0, dp(8), 0)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            addView(UiKit.text(this@MainActivity, count, 14.5f, UiKit.ink, bold = true))
            addView(ImageView(this@MainActivity).apply {
                setImageDrawable(UiKit.vectorIcon(this@MainActivity, UiKit.IconKind.CHEVRON_RIGHT, UiKit.subtleText, 16))
                layoutParams = LinearLayout.LayoutParams(dp(16), dp(16)).apply { leftMargin = dp(6) }
            })
        }
    }

    private fun recentProfileRow(profile: Profile): LinearLayout {
        val (osKind, fg, bg) = UiKit.osPalette(profile.osName)
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(10), dp(2), dp(10))
            UiKit.attachPressScale(this)
            setOnClickListener {
                selectedProfileId = profile.id
                switchTab(Tab.DETAILS)
            }
            addView(UiKit.pastelBadgeIcon(this@MainActivity, osKind, fg, bg, 40, 18, true))
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, dp(8), 0)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(UiKit.text(this@MainActivity, profile.name, 14.5f, UiKit.ink, bold = true).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                })
                addView(UiKit.text(this@MainActivity, "${profile.routeLabel} • ${profile.timeLabel}", 11.5f, UiKit.muted).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, dp(2), 0, 0)
                })
            })
            val openBtn = Button(this@MainActivity).apply {
                text = "Open"
                textSize = 12f
                setTextColor(Color.WHITE)
                background = UiKit.emeraldPill(this@MainActivity, 14)
                isAllCaps = false
                stateListAnimator = null
                setPadding(dp(14), 0, dp(14), 0)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34))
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
    // Tab 2: Profiles List (Matches Reference Screen 2 structure)
    // -------------------------------------------------------------------------
    private fun buildProfilesTab(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), 0)
        }

        // Top Bar: Back circle + Title + Filter circle
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topBar.addView(UiKit.iconCircleButton(this, UiKit.IconKind.BACK, UiKit.ink) {
            switchTab(Tab.HOME, slideRight = false)
        })
        val titleWrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(UiKit.text(this@MainActivity, "Profiles", 18f, UiKit.ink, bold = true).apply { gravity = Gravity.CENTER })
            profilesCountLabel = UiKit.text(this@MainActivity, "", 11f, UiKit.muted).apply { gravity = Gravity.CENTER }
            addView(profilesCountLabel)
        }
        topBar.addView(titleWrap)
        topBar.addView(UiKit.iconCircleButton(
            this,
            UiKit.IconKind.FILTER,
            if (activeTagFilter != null) UiKit.emerald else UiKit.ink,
            if (activeTagFilter != null) UiKit.emeraldTint else UiKit.cardBg,
        ) {
            openTagFilterAndShowProfiles()
        })
        col.addView(topBar)

        // Sliding Segmented Pill Bar (All | Proxied | Direct | Shared)
        val segSwitch = UiKit.AnimatedPillSwitch(
            this,
            listOf("All", "Proxied", "Direct", "Shared"),
            segmentFilter.ordinal,
        ) { idx ->
            segmentFilter = SegmentFilter.entries[idx]
            applyProfileFilters()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)).apply {
                topMargin = dp(14)
            }
        }
        col.addView(segSwitch)

        // Search input
        val searchBox = UiKit.input(this, "Search name, notes, tags, proxy, OS...", searchQuery).apply {
            background = UiKit.rounded(this@MainActivity, UiKit.cardBg, UiKit.border, 16, 1)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10)
            }
        }
        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString().orEmpty()
                applyProfileFilters()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        col.addView(searchBox)

        // Tag chips bar (PC FolderTabs parity)
        val tagCounts = collectTagCounts()
        if (tagCounts.isNotEmpty()) {
            val tagRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(10), 0, dp(4))
            }
            fun addTagPill(label: String, selected: Boolean, tagValue: String?) {
                val pill = UiKit.badge(
                    this,
                    label,
                    if (selected) Color.WHITE else UiKit.inkSoft,
                    if (selected) UiKit.emerald else UiKit.cardBg,
                    14,
                ).apply {
                    if (!selected) background = UiKit.rounded(this@MainActivity, UiKit.cardBg, UiKit.border, 14, 1)
                    setPadding(dp(12), dp(6), dp(12), dp(6))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { rightMargin = dp(8) }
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
            setPadding(0, dp(10), 0, dp(14))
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
        profilesAdapter?.submit(filtered)
        val tagDesc = activeTagFilter?.let { " • #$it" }.orEmpty()
        profilesCountLabel?.text = "${filtered.size} of ${profiles.size}$tagDesc"
    }

    // -------------------------------------------------------------------------
    // Tab 3: Profile Details (Matches Reference Screen 3 structure)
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
            setPadding(dp(16), dp(14), dp(16), dp(10))
        }
        topBar.addView(UiKit.iconCircleButton(this, UiKit.IconKind.BACK, UiKit.ink) {
            switchTab(if (previousTab == Tab.PROFILES) Tab.PROFILES else Tab.HOME, slideRight = false)
        })
        topBar.addView(UiKit.text(this, "Profile Details", 18f, UiKit.ink, bold = true).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (target != null) {
            topBar.addView(UiKit.iconCircleButton(this, UiKit.IconKind.MORE, UiKit.ink) {
                openActionsFor(target)
            })
        } else {
            topBar.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)) })
        }
        wrap.addView(topBar)

        if (target == null) {
            val empty = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(24), dp(48), dp(24), dp(24))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
                addView(UiKit.text(this@MainActivity, "No profile selected", 17f, UiKit.ink, bold = true))
                addView(UiKit.text(this@MainActivity, "Sync profiles or select one from Profiles to inspect its full configuration.", 13f, UiKit.muted).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, dp(8), 0, dp(16))
                })
                addView(UiKit.primaryButton(this@MainActivity, "Go to Profiles").apply {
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
    // Tab 4: Account & Logs
    // -------------------------------------------------------------------------
    private fun buildAccountTab(): View {
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(24))
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topBar.addView(UiKit.iconCircleButton(this, UiKit.IconKind.BACK, UiKit.ink) {
            switchTab(Tab.HOME, slideRight = false)
        })
        topBar.addView(UiKit.text(this, "Account & Logs", 18f, UiKit.ink, bold = true).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        topBar.addView(UiKit.iconCircleButton(this, UiKit.IconKind.SYNC, UiKit.emerald, UiKit.emeraldTint) {
            loadProfiles()
        })
        col.addView(topBar)
        col.addView(UiKit.spacer(this, 14))

        // Account Card
        val accountCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.glassCard(this@MainActivity, 22)
            elevation = dp(3).toFloat()
            setPadding(dp(18), dp(18), dp(18), dp(18))
        }
        val userRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        userRow.addView(UiKit.pastelBadgeIcon(this, UiKit.IconKind.USER, UiKit.emerald, UiKit.emeraldTint, 46, 22, true))
        userRow.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(UiKit.text(this@MainActivity, api.userLabel, 17f, UiKit.ink, bold = true))
            addView(UiKit.text(this@MainActivity, "${api.userHandle.ifBlank { "hbrowser.app" }} • ${profiles.size} profiles", 12f, UiKit.muted).apply {
                setPadding(0, dp(2), 0, 0)
            })
        })
        userRow.addView(UiKit.badge(this, "v1.0.8", UiKit.emerald, UiKit.emeraldTint))
        accountCard.addView(userRow)

        val logoutBtn = UiKit.softButton(this, "Logout", UiKit.rose, UiKit.roseTint).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)).apply {
                topMargin = dp(14)
            }
            setOnClickListener {
                api.logout()
                profiles = emptyList()
                selectedProfileId = null
                showLogin()
            }
        }
        accountCard.addView(logoutBtn)
        col.addView(accountCard)

        // Launch Logs Card
        col.addView(UiKit.text(this, "Diagnostic Logs", 16f, UiKit.ink, bold = true).apply {
            setPadding(dp(4), dp(18), 0, dp(4))
        })
        col.addView(UiKit.text(this, "Cookie values, proxy passwords, and URL tokens are redacted.", 12f, UiKit.muted).apply {
            setPadding(dp(4), 0, 0, dp(10))
        })
        val logCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.glassCard(this@MainActivity, 22)
            elevation = dp(2).toFloat()
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        val logText = UiKit.text(this, AppLog.read(this), 11f, UiKit.ink, mono = true).apply {
            setTextIsSelectable(true)
            background = UiKit.rounded(this@MainActivity, UiKit.cardAlt, UiKit.border, 14, 1)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        logCard.addView(logText)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, 0)
        }
        val refreshBtn = UiKit.primaryButton(this, "Refresh").apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
            setOnClickListener { logText.text = AppLog.read(this@MainActivity) }
        }
        val copyBtn = UiKit.softButton(this, "Copy").apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f).apply { leftMargin = dp(8) }
            setOnClickListener {
                val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cb.setPrimaryClip(ClipData.newPlainText("HS Browser logs", logText.text.toString()))
                toast("Logs copied")
            }
        }
        val clearBtn = UiKit.softButton(this, "Clear", UiKit.rose, UiKit.roseTint).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f).apply { leftMargin = dp(8) }
            setOnClickListener {
                AppLog.clear(this@MainActivity)
                logText.text = AppLog.read(this@MainActivity)
            }
        }
        btnRow.addView(refreshBtn)
        btnRow.addView(copyBtn)
        btnRow.addView(clearBtn)
        logCard.addView(btnRow)
        col.addView(logCard)

        scroll.addView(col)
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
                    api.logout()
                    toast(err.message ?: "Session expired")
                    showLogin()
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
                            api.logout()
                            showLogin()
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
                    api.logout()
                    showLogin()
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
                        api.logout()
                        showLogin()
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

    private fun launchProfile(profile: Profile) {
        if (profile.usesUnsupportedSocksAuth) {
            toast("Warning: Authenticated ${profile.proxyType.uppercase()} proxy is not supported on mobile yet.")
        }
        AppLog.clear(this)
        AppLog.log(this, "LAUNCH", "Launch clicked profileId=${profile.id} name=${profile.name}")
        AppLog.log(this, "LAUNCH", "Start URL=${AppLog.redactUrl(profile.startUrl)}")
        AppLog.log(
            this,
            "LAUNCH",
            "Route=${profile.routeLabel} proxyEnabled=${profile.proxyEnabled} proxyType=${profile.proxyType} auth=${profile.hasProxyAuth}",
        )
        AppLog.log(
            this,
            "LAUNCH",
            "Lang=${profile.language}(${profile.languagesMode}) TZ=${profile.timezone}(${profile.timezoneMode}) Geo=${profile.geoMode}(${profile.geolocationMode}) WebRTC=${profile.effectiveWebRtc}",
        )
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
            hour < 12 -> "Good Morning,"
            hour < 17 -> "Good Afternoon,"
            else -> "Good Evening,"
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
