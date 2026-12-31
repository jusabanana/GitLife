package jab.gitlife

import android.Manifest
import android.animation.ObjectAnimator
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.Base64
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.zip.ZipInputStream
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class MainActivity : AppCompatActivity() {
    private enum class Screen { HOME, MY_APPS, SETTINGS, DETAILS }

    private val homeCategories = listOf("Trending", "New", "Tech", "Gaming")
    private val executor = Executors.newFixedThreadPool(4)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val activeDownloads = ConcurrentHashMap.newKeySet<String>()

    private lateinit var db: StoreDb
    private lateinit var api: GitHubApi

    private lateinit var rootLayout: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var bottomNav: LinearLayout
    private lateinit var backBtn: ImageButton
    private lateinit var brandIcon: ImageView
    private lateinit var titleText: TextView
    private lateinit var starRepoBtn: ImageButton
    private lateinit var moreBtn: ImageButton
    private lateinit var searchBar: LinearLayout
    private lateinit var searchInput: EditText
    private lateinit var clearSearchBtn: ImageButton
    private lateinit var searchGoBtn: TextView
    private lateinit var filterScroll: HorizontalScrollView
    private lateinit var filterRow: LinearLayout
    private lateinit var statusBanner: TextView
    private lateinit var loadingBar: LilacLinearLoaderView
    private lateinit var centerLoader: LilacLoaderView
    private lateinit var emptyStateText: TextView
    private lateinit var listView: RecyclerView
    private lateinit var homeSectionsScroll: ScrollView
    private lateinit var homeSectionsContainer: LinearLayout
    private lateinit var detailScroll: ScrollView
    private lateinit var detailContainer: LinearLayout
    private lateinit var navButtons: Map<Screen, TextView>

    private var screen = Screen.HOME
    private var previousScreen = Screen.HOME
    private var detailsOffline = false
    private var themePref = "system"
    private var oledMode = false
    private var autoUpdatesEnabled = false
    private var wifiOnlyUpdates = true
    private var myAppsFilter = "all"
    private var homeQuery = ""
    private var myAppsQuery = ""

    private var cachedApps = listOf<AppEntry>()
    private val cachedCategoryApps = ConcurrentHashMap<String, List<AppEntry>>()
    private val repoToPackage = ConcurrentHashMap<String, String>()
    private val installedVersions = ConcurrentHashMap<String, String>()

    private var selectedApp: AppEntry? = null
    private var detailProgressBar: ProgressBar? = null
    private var detailProgressLabel: TextView? = null
    private var detailInstallBtn: TextView? = null
    private var detailProgressRow: LinearLayout? = null
    private var activeDownloadAdapter: DownloadAdapter? = null
    private var activeProgressAnim: ObjectAnimator? = null
    private var filterDebounce: Runnable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        db = StoreDb(this)
        themePref = db.getSetting("theme", "system")
        oledMode = resolveIsDark(themePref)
        autoUpdatesEnabled = db.getSetting("auto_updates", "0") == "1"
        wifiOnlyUpdates = db.getSetting("wifi_only", "1") == "1"
        setTheme(if (oledMode) R.style.Theme_GitLife_Oled else R.style.Theme_GitLife_Light)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        api = GitHubApi(this) { loadToken() }
        createNotificationChannels()
        requestNotificationPermissionIfNeeded()

        rootLayout = findViewById(R.id.rootLayout)
        topBar = findViewById(R.id.topBar)
        bottomNav = findViewById(R.id.bottomNav)
        backBtn = findViewById(R.id.backBtn)
        brandIcon = findViewById(R.id.brandIcon)
        titleText = findViewById(R.id.titleText)
        starRepoBtn = findViewById(R.id.starRepoBtn)
        moreBtn = findViewById(R.id.moreBtn)
        searchBar = findViewById(R.id.searchBar)
        searchInput = findViewById(R.id.searchInput)
        clearSearchBtn = findViewById(R.id.clearSearchBtn)
        searchGoBtn = findViewById(R.id.searchGoBtn)
        filterScroll = findViewById(R.id.filterScroll)
        filterRow = findViewById(R.id.filterRow)
        statusBanner = findViewById(R.id.statusBanner)
        loadingBar = findViewById(R.id.loadingBar)
        centerLoader = findViewById(R.id.centerLoader)
        emptyStateText = findViewById(R.id.emptyStateText)
        listView = findViewById(R.id.listView)
        homeSectionsScroll = findViewById(R.id.homeSectionsScroll)
        homeSectionsContainer = findViewById(R.id.homeSectionsContainer)
        detailScroll = findViewById(R.id.detailScroll)
        detailContainer = findViewById(R.id.detailContainer)

        navButtons = mapOf(
            Screen.HOME to findViewById(R.id.navHome),
            Screen.MY_APPS to findViewById(R.id.navMyApps),
            Screen.SETTINGS to findViewById(R.id.navSettings)
        )

        listView.layoutManager = LinearLayoutManager(this)
        listView.itemAnimator = null

        navButtons.forEach { (tab, view) ->
            view.setOnClickListener {
                if (screen != tab) switchScreen(tab)
            }
        }

        backBtn.setOnClickListener { switchScreen(previousScreen) }

        starRepoBtn.setOnClickListener {
            val app = selectedApp ?: return@setOnClickListener
            val nowFav = db.toggleFavourite(app.repoFullName)
            starRepoBtn.setImageResource(if (nowFav) R.drawable.ic_star_filled else R.drawable.ic_star_outline)
            
            starRepoBtn.animate().scaleX(1.22f).scaleY(1.22f).setDuration(90).withEndAction {
                starRepoBtn.animate().scaleX(1f).scaleY(1f).setDuration(90).start()
            }.start()
            
            if (loadToken().isNotEmpty()) {
                starRepoBtn.isEnabled = false
                
                executor.execute {
                    val stat = if (nowFav) api.starRepo(app.repoFullName) else api.unstarRepo(app.repoFullName)
                    runOnUiThread {
                        starRepoBtn.isEnabled = true
                        
                        Toast.makeText(
                            this,
                            if ((stat in 200..299 || stat == 304) && nowFav) "Starred ${app.repoFullName} on GitHub & saved" else if ((stat in 200..299 || stat == 304) && !nowFav) "Unstarred ${app.repoFullName} on GitHub & unsaved" else if (nowFav) "Saved ${app.repoFullName} locally ($stat)" else "Unsaved ${app.repoFullName} ($stat)",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            } else {
                Toast.makeText(this, if (nowFav) "Saved ${app.repoFullName} locally" else "Unsaved ${app.repoFullName}", Toast.LENGTH_SHORT).show()
            }
        }

        moreBtn.setOnClickListener { anchor ->
            val app = selectedApp ?: return@setOnClickListener
            val menu = PopupMenu(this, anchor)
            menu.menu.add("Visit repository")
            menu.menu.add("Share")
            menu.menu.add("Copy URL")
            menu.setOnMenuItemClickListener { item ->
                when (item.title.toString()) {
                    "Visit repository" -> if (app.repoUrl.isNotBlank()) startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(app.repoUrl)))
                    "Share" -> {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, app.repoUrl)
                        }
                        startActivity(Intent.createChooser(send, app.name))
                    }
                    "Copy URL" -> {
                        val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cb.setPrimaryClip(ClipData.newPlainText("GitLife", app.repoUrl))
                        Toast.makeText(this, "Copied repository URL", Toast.LENGTH_SHORT).show()
                    }
                }
                true
            }
            menu.show()
        }

        searchGoBtn.setOnClickListener {
            val q = searchInput.text.toString()
            if (screen == Screen.MY_APPS) {
                myAppsQuery = q
                renderMyApps()
            } else {
                homeQuery = q
                runSearch(q)
            }
        }
        clearSearchBtn.setOnClickListener {
            searchInput.setText("")
            if (screen == Screen.MY_APPS) {
                myAppsQuery = ""
                renderMyApps()
            } else {
                homeQuery = ""
                switchScreen(Screen.HOME)
            }
        }
        searchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                val q = searchInput.text.toString()
                if (screen == Screen.MY_APPS) {
                    myAppsQuery = q
                    renderMyApps()
                } else {
                    homeQuery = q
                    runSearch(q)
                }
                true
            } else {
                false
            }
        }
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val text = s?.toString() ?: ""
                clearSearchBtn.visibility = if (text.isNotEmpty()) View.VISIBLE else View.GONE
                filterDebounce?.let { mainHandler.removeCallbacks(it) }
                val task = Runnable {
                    if (screen == Screen.MY_APPS) {
                        myAppsQuery = text
                        renderMyApps()
                    } else if (screen == Screen.HOME) {
                        homeQuery = text
                        if (text.isBlank()) {
                            showHomeSections()
                        } else {
                            val local = filterCachedApps(text)
                            renderSearchResults(local)
                        }
                    }
                }
                filterDebounce = task
                mainHandler.postDelayed(task, 140L)
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        warmCachesAsync {
            runOnUiThread {
                if (screen == Screen.HOME && homeQuery.isBlank()) renderHomeSections()
                if (hasNetwork()) {
                    loadHomeSectionsFromNetwork()
                } else if (cachedCategoryApps.isEmpty()) {
                    showBanner("You are offline. Showing cached apps.")
                }
            }
        }
        switchScreen(Screen.HOME)
    }

    override fun onResume() {
        super.onResume()
        executor.execute {
            val changed = refreshInstalledAndCleanup()
            if (changed) {
                runOnUiThread {
                    when (screen) {
                        Screen.HOME -> if (homeQuery.isBlank()) renderHomeSections() else renderSearchResults(filterCachedApps(homeQuery))
                        Screen.MY_APPS -> renderMyApps()
                        Screen.DETAILS -> selectedApp?.let { renderDetails(it, detailsOffline) }
                        Screen.SETTINGS -> Unit
                    }
                }
            }
        }
    }

    private fun resolveIsDark(pref: String): Boolean {
        return when (pref) {
            "dark", "oled" -> true
            "light" -> false
            else -> {
                val mode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                mode == Configuration.UI_MODE_NIGHT_YES
            }
        }
    }

    private fun warmCachesAsync(onDone: () -> Unit) {
        executor.execute {
            cachedApps = db.loadApps()
            for (cat in homeCategories) {
                val items = cachedApps.filter { it.category == cat }
                if (items.isNotEmpty()) cachedCategoryApps[cat] = items
            }
            repoToPackage.clear()
            repoToPackage.putAll(db.loadAllPackageMappings())
            refreshInstalledAndCleanup()
            onDone()
        }
    }

    private fun refreshInstalledAndCleanup(): Boolean {
        var changed = false
        val newVersions = mutableMapOf<String, String>()
        for ((repo, pkg) in repoToPackage) {
            val ver = getInstalledVersion(pkg)
            if (ver != null) {
                newVersions[repo] = ver
                val prev = installedVersions[repo]
                if (prev != ver) changed = true
                val dl = db.findDownloadForRepo(repo)
                if (dl != null && dl.status == "completed") {
                    val f = File(dl.targetPath)
                    if (f.exists()) f.delete()
                    db.updateDownload(dl.id, dl.downloadedBytes, dl.totalBytes, "installed", "", pkg)
                    changed = true
                }
            } else if (installedVersions.containsKey(repo)) {
                changed = true
            }
        }
        installedVersions.clear()
        installedVersions.putAll(newVersions)
        return changed
    }

    private fun getInstalledVersion(packageName: String): String? {
        if (packageName.isBlank()) return null
        return try {
            @Suppress("DEPRECATION")
            val info = packageManager.getPackageInfo(packageName, 0)
            info.versionName ?: "installed"
        } catch (_: Exception) {
            null
        }
    }

    private fun getInstalledPackageForRepo(repo: String): String? {
        val pkg = repoToPackage[repo] ?: return null
        return if (installedVersions.containsKey(repo)) pkg else null
    }

    private fun launchInstalledApp(packageName: String) {
        val launch = packageManager.getLaunchIntentForPackage(packageName)
        if (launch != null) {
            startActivity(launch)
        } else {
            Toast.makeText(this, "Cannot open app", Toast.LENGTH_SHORT).show()
        }
    }

    private fun uninstallApp(packageName: String) {
        val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
    }

    private fun filterCachedApps(query: String): List<AppEntry> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return cachedApps
        return cachedApps.filter {
            it.name.lowercase().contains(q) ||
                it.repoFullName.lowercase().contains(q) ||
                it.description.lowercase().contains(q)
        }
    }

    private fun animateProgress(bar: ProgressBar, target: Int) {
        val clamped = target.coerceIn(0, 100)
        activeProgressAnim?.cancel()
        activeProgressAnim = ObjectAnimator.ofInt(bar, "progress", bar.progress, clamped).apply {
            duration = 160L
            interpolator = DecelerateInterpolator()
            start()
        }
    }

    private fun setTopLoading(loading: Boolean, showCenterIfEmpty: Boolean = false) {
        loadingBar.visibility = if (loading) View.VISIBLE else View.GONE
        centerLoader.visibility = if (loading && showCenterIfEmpty) View.VISIBLE else View.GONE
    }

    private fun pillPrimaryBg(): Int = if (oledMode) R.drawable.bg_btn_primary_oled else R.drawable.bg_btn_primary_light
    private fun pillChipBg(): Int = if (oledMode) R.drawable.bg_btn_chip_oled else R.drawable.bg_btn_chip_light
    private fun circlePrimaryBg(): Int = if (oledMode) R.drawable.bg_circle_primary_oled else R.drawable.bg_circle_primary_light
    private fun segmentedBg(): Int = if (oledMode) R.drawable.bg_segmented_oled else R.drawable.bg_segmented_light
    private fun cardBg(): Int = if (oledMode) R.drawable.bg_card_oled else R.drawable.bg_card_light
    private fun warningBg(): Int = if (oledMode) R.drawable.bg_warning_oled else R.drawable.bg_warning_light
    private fun inputBg(): Int = if (oledMode) R.drawable.bg_input_oled else R.drawable.bg_input_light
    private fun txtColor(): Int = ContextCompat.getColor(this, if (oledMode) R.color.oled_text else R.color.light_text)
    private fun mutedColor(): Int = ContextCompat.getColor(this, if (oledMode) R.color.oled_muted else R.color.light_muted)
    private fun accentColor(): Int = ContextCompat.getColor(this, if (oledMode) R.color.oled_accent else R.color.light_accent)
    private fun primaryBtnTextColor(): Int = if (oledMode) Color.BLACK else Color.WHITE
    private fun warningTextColor(): Int = if (oledMode) Color.parseColor("#FFD180") else Color.parseColor("#7A4400")

    private fun makePillButton(label: String, primary: Boolean = true, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            setBackgroundResource(if (primary) pillPrimaryBg() else pillChipBg())
            setTextColor(if (primary) primaryBtnTextColor() else txtColor())
            setPadding(dp(18), dp(10), dp(18), dp(10))
            setOnClickListener { onClick() }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun applyChrome() {
        val bg = ContextCompat.getColor(this, if (oledMode) R.color.oled_bg else R.color.light_bg)
        val bar = ContextCompat.getColor(this, if (oledMode) R.color.oled_bar else R.color.light_bar)
        rootLayout.setBackgroundColor(bg)
        topBar.setBackgroundColor(bar)
        bottomNav.setBackgroundColor(bar)
        titleText.setTextColor(txtColor())
        emptyStateText.setTextColor(mutedColor())
        searchInput.setBackgroundResource(inputBg())
        searchInput.setTextColor(txtColor())
        searchInput.setHintTextColor(mutedColor())
        searchGoBtn.setBackgroundResource(pillPrimaryBg())
        searchGoBtn.setTextColor(primaryBtnTextColor())
        statusBanner.setBackgroundColor(bar)
        statusBanner.setTextColor(txtColor())
        loadingBar.setTheme(oledMode)
        centerLoader.setTheme(oledMode)

        navButtons.forEach { (tab, view) ->
            if (tab == screen || (screen == Screen.DETAILS && tab == previousScreen)) {
                view.setBackgroundResource(pillPrimaryBg())
                view.setTextColor(primaryBtnTextColor())
            } else {
                view.background = null
                view.setTextColor(mutedColor())
            }
        }
    }

    private fun switchScreen(target: Screen) {
        if (target != Screen.DETAILS) previousScreen = target
        screen = target
        statusBanner.visibility = View.GONE
        emptyStateText.visibility = View.GONE
        detailProgressBar = null
        detailProgressLabel = null
        detailProgressRow = null
        detailInstallBtn = null
        activeDownloadAdapter = null
        activeProgressAnim?.cancel()
        setTopLoading(false)

        val isDetails = target == Screen.DETAILS
        backBtn.visibility = if (isDetails) View.VISIBLE else View.GONE
        brandIcon.visibility = if (isDetails) View.GONE else View.VISIBLE
        starRepoBtn.visibility = if (isDetails) View.VISIBLE else View.GONE
        moreBtn.visibility = if (isDetails) View.VISIBLE else View.GONE

        searchBar.visibility = if (target == Screen.HOME || target == Screen.MY_APPS) View.VISIBLE else View.GONE
        searchInput.hint = if (target == Screen.MY_APPS) "Search your apps" else "Search GitHub apps"
        val desiredQuery = if (target == Screen.MY_APPS) myAppsQuery else homeQuery
        if (searchInput.text.toString() != desiredQuery) {
            searchInput.setText(desiredQuery)
            searchInput.setSelection(desiredQuery.length)
        }
        clearSearchBtn.visibility = if (desiredQuery.isNotEmpty()) View.VISIBLE else View.GONE
        filterScroll.visibility = if (target == Screen.MY_APPS) View.VISIBLE else View.GONE

        detailScroll.visibility = if (isDetails || target == Screen.SETTINGS) View.VISIBLE else View.GONE
        homeSectionsScroll.visibility = if (target == Screen.HOME && homeQuery.isBlank()) View.VISIBLE else View.GONE
        listView.visibility = if (target == Screen.MY_APPS || (target == Screen.HOME && homeQuery.isNotBlank())) View.VISIBLE else View.GONE

        titleText.text = when (target) {
            Screen.HOME -> "GitLife"
            Screen.MY_APPS -> "My Apps"
            Screen.SETTINGS -> "Settings"
            Screen.DETAILS -> selectedApp?.name ?: "App"
        }

        applyChrome()
        when (target) {
            Screen.HOME -> {
                if (homeQuery.isBlank()) {
                    showHomeSections()
                } else {
                    renderSearchResults(filterCachedApps(homeQuery))
                }
            }
            Screen.MY_APPS -> {
                buildMyAppsFilters()
                renderMyApps()
            }
            Screen.SETTINGS -> renderSettings()
            Screen.DETAILS -> selectedApp?.let { renderDetails(it, detailsOffline) }
        }
    }

    private fun showHomeSections() {
        homeSectionsScroll.visibility = View.VISIBLE
        listView.visibility = View.GONE
        emptyStateText.visibility = View.GONE
        renderHomeSections()
    }

    private fun loadHomeSectionsFromNetwork() {
        setTopLoading(true, showCenterIfEmpty = cachedCategoryApps.isEmpty())
        val remaining = java.util.concurrent.atomic.AtomicInteger(homeCategories.size)
        for (cat in homeCategories) {
            executor.execute {
                try {
                    val items = api.discoverCategory(cat)
                    db.upsertApps(items, categoryOverride = cat)
                    cachedCategoryApps[cat] = items
                    cachedApps = db.loadApps()
                    runOnUiThread {
                        if (screen == Screen.HOME && homeQuery.isBlank()) {
                            renderHomeSections()
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    if (remaining.decrementAndGet() == 0) {
                        runOnUiThread {
                            setTopLoading(false)
                            if (cachedCategoryApps.isEmpty() && screen == Screen.HOME && homeQuery.isBlank()) {
                                showBanner("Unable to reach GitHub right now")
                            }
                        }
                    }
                }
            }
        }
    }

    private fun renderHomeSections() {
        homeSectionsContainer.removeAllViews()
        var any = false
        for (cat in homeCategories) {
            val items = cachedCategoryApps[cat] ?: emptyList()
            if (items.isEmpty()) continue
            any = true
            homeSectionsContainer.addView(TextView(this).apply {
                text = cat
                textSize = 19f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(txtColor())
                setPadding(dp(16), dp(14), dp(16), dp(8))
            })
            val hs = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                setPadding(dp(14), 0, dp(14), dp(4))
                clipToPadding = false
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            for (app in items.take(12)) {
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    setBackgroundResource(cardBg())
                    setPadding(dp(12), dp(12), dp(12), dp(12))
                    val lp = LinearLayout.LayoutParams(dp(122), LinearLayout.LayoutParams.WRAP_CONTENT)
                    lp.marginEnd = dp(10)
                    layoutParams = lp
                    setOnClickListener { openDetails(app, offline = false) }
                }
                val icon = ImageView(this).apply {
                    setBackgroundResource(R.drawable.bg_icon_rounded)
                    clipToOutline = true
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
                }
                IconLoader.load(app.iconUrl, icon)
                val nameView = TextView(this).apply {
                    text = app.name
                    textSize = 13f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(txtColor())
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    lp.topMargin = dp(8)
                    lp.bottomMargin = dp(8)
                    layoutParams = lp
                }
                val installedPkg = getInstalledPackageForRepo(app.repoFullName)
                val btnLabel = if (installedPkg != null) "Open" else "Get"
                val btn = makePillButton(btnLabel, primary = true) {
                    if (installedPkg != null) launchInstalledApp(installedPkg) else openDetails(app, offline = false)
                }.apply {
                    textSize = 12f
                    setPadding(dp(14), dp(6), dp(14), dp(6))
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(32))
                }
                card.addView(icon)
                card.addView(nameView)
                card.addView(btn)
                row.addView(card)
            }
            hs.addView(row)
            homeSectionsContainer.addView(hs)
        }
        emptyStateText.visibility = if (!any && loadingBar.visibility != View.VISIBLE) View.VISIBLE else View.GONE
        emptyStateText.text = "No apps loaded yet"
    }

    private fun buildMyAppsFilters() {
        filterRow.removeAllViews()
        val items = listOf(
            "all" to "All",
            "downloading" to "Downloading",
            "completed" to "Downloaded",
            "failed" to "Failed",
            "saved" to "Saved"
        )
        for ((key, label) in items) {
            val active = myAppsFilter == key
            val chip = TextView(this).apply {
                text = label
                textSize = 12f
                setTypeface(typeface, Typeface.BOLD)
                setBackgroundResource(if (active) pillPrimaryBg() else pillChipBg())
                setTextColor(if (active) primaryBtnTextColor() else txtColor())
                setPadding(dp(14), dp(7), dp(14), dp(7))
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.marginEnd = dp(8)
                layoutParams = lp
                setOnClickListener {
                    myAppsFilter = key
                    buildMyAppsFilters()
                    renderMyApps()
                }
            }
            filterRow.addView(chip)
        }
    }

    private fun runSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            showHomeSections()
            return
        }
        val local = filterCachedApps(trimmed)
        renderSearchResults(local)
        if (!hasNetwork()) return
        setTopLoading(true, showCenterIfEmpty = local.isEmpty())
        executor.execute {
            try {
                val remote = api.search(trimmed)
                db.upsertApps(remote)
                cachedApps = db.loadApps()
                runOnUiThread {
                    setTopLoading(false)
                    if (screen == Screen.HOME && homeQuery.trim() == trimmed) {
                        renderSearchResults(remote)
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    setTopLoading(false)
                    if (local.isEmpty()) {
                        emptyStateText.text = "No results"
                        emptyStateText.visibility = View.VISIBLE
                    }
                    showBanner(e.message ?: "Search failed")
                }
            }
        }
    }

    private fun renderSearchResults(list: List<AppEntry>) {
        activeDownloadAdapter = null
        homeSectionsScroll.visibility = View.GONE
        listView.visibility = View.VISIBLE
        if (list.isEmpty()) {
            listView.adapter = null
            emptyStateText.text = "No results"
            emptyStateText.visibility = View.VISIBLE
            return
        }
        emptyStateText.visibility = View.GONE
        listView.adapter = AppAdapter(
            items = list,
            oled = oledMode,
            installedLookup = { repo -> getInstalledPackageForRepo(repo) },
            onCardClick = { app -> openDetails(app, offline = false) },
            onActionClick = { app, pkg ->
                if (pkg != null) launchInstalledApp(pkg) else openDetails(app, offline = false)
            }
        )
    }

    private fun renderMyApps() {
        val q = myAppsQuery.trim()
        executor.execute {
            if (myAppsFilter == "saved") {
                val saved = db.loadApps(onlyFavourites = true, query = q)
                runOnUiThread {
                    if (screen != Screen.MY_APPS || myAppsFilter != "saved") return@runOnUiThread
                    activeDownloadAdapter = null
                    emptyStateText.text = if (q.isNotBlank()) "No results" else "No saved apps"
                    emptyStateText.visibility = if (saved.isEmpty()) View.VISIBLE else View.GONE
                    listView.adapter = AppAdapter(
                        items = saved,
                        oled = oledMode,
                        installedLookup = { repo -> getInstalledPackageForRepo(repo) },
                        onCardClick = { app -> openDetails(app, offline = true) },
                        onActionClick = { app, pkg ->
                            if (pkg != null) launchInstalledApp(pkg) else openDetails(app, offline = true)
                        }
                    )
                }
                return@execute
            }
            val list = db.loadDownloadsDeduplicated(query = q, statusFilter = myAppsFilter).toMutableList()
            runOnUiThread {
                if (screen != Screen.MY_APPS || myAppsFilter == "saved") return@runOnUiThread
                emptyStateText.text = when {
                    q.isNotBlank() -> "No results"
                    myAppsFilter == "failed" -> "No failed downloads"
                    else -> "No apps here yet"
                }
                emptyStateText.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
                val adapter = DownloadAdapter(
                    items = list,
                    oled = oledMode,
                    installedLookup = { repo -> getInstalledPackageForRepo(repo) },
                    onCardClick = { rec ->
                        val match = cachedApps.firstOrNull { it.repoFullName == rec.repoFullName }
                            ?: AppEntry(
                                repoFullName = rec.repoFullName,
                                name = rec.appName,
                                owner = rec.repoFullName.substringBefore("/", rec.appName),
                                description = "",
                                repoUrl = "https://github.com/${rec.repoFullName}",
                                iconUrl = rec.iconUrl,
                                license = "",
                                stars = 0L,
                                updatedAt = "",
                                latestVersion = rec.version,
                                packageName = rec.packageName
                            )
                        openDetails(match, offline = true)
                    },
                    onActionClick = { rec, pkg ->
                        when {
                            pkg != null -> launchInstalledApp(pkg)
                            rec.status == "completed" && File(rec.targetPath).exists() -> installPackageFile(rec.targetPath, rec.repoFullName)
                            rec.status == "failed" -> {
                                val match = cachedApps.firstOrNull { it.repoFullName == rec.repoFullName }
                                if (match != null) openDetails(match, offline = false)
                            }
                            else -> {
                                val match = cachedApps.firstOrNull { it.repoFullName == rec.repoFullName }
                                if (match != null) openDetails(match, offline = true)
                            }
                        }
                    }
                )
                activeDownloadAdapter = adapter
                listView.adapter = adapter
            }
        }
    }

    private fun openDetails(app: AppEntry, offline: Boolean) {
        selectedApp = app
        detailsOffline = offline
        switchScreen(Screen.DETAILS)
    }

    private fun renderDetails(app: AppEntry, offline: Boolean) {
        detailContainer.removeAllViews()
        starRepoBtn.setImageResource(if (db.isFavourite(app.repoFullName)) R.drawable.ic_star_filled else R.drawable.ic_star_outline)

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val icon = ImageView(this).apply {
            setBackgroundResource(R.drawable.bg_icon_rounded)
            clipToOutline = true
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = LinearLayout.LayoutParams(dp(72), dp(72))
        }
        IconLoader.load(app.iconUrl, icon)
        headerRow.addView(icon)

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            lp.marginStart = dp(14)
            layoutParams = lp
        }
        titleCol.addView(TextView(this).apply {
            text = app.name
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(txtColor())
        })
        titleCol.addView(TextView(this).apply {
            text = "${app.owner} · ${app.stars} stars"
            textSize = 13f
            setTextColor(mutedColor())
        })
        if (app.license.isNotBlank()) {
            titleCol.addView(TextView(this).apply {
                text = app.license
                textSize = 12f
                setTextColor(accentColor())
            })
        }
        headerRow.addView(titleCol)
        detailContainer.addView(headerRow)

        val installedPkg = getInstalledPackageForRepo(app.repoFullName)
        val installedVer = installedVersions[app.repoFullName]

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(16)
            layoutParams = lp
        }
        val installBtn = makePillButton(if (installedPkg != null) "Uninstall" else "Loading...", true) {}
        val btnLp = LinearLayout.LayoutParams(0, dp(46), 1f)
        installBtn.layoutParams = btnLp
        detailInstallBtn = installBtn
        actionRow.addView(installBtn)

        if (installedPkg != null) {
            val playBtn = ImageButton(this).apply {
                setImageResource(R.drawable.ic_play)
                setBackgroundResource(circlePrimaryBg())
                imageTintList = android.content.res.ColorStateList.valueOf(primaryBtnTextColor())
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                contentDescription = "Open app"
                setPadding(dp(12), dp(12), dp(12), dp(12))
                val lp = LinearLayout.LayoutParams(dp(46), dp(46))
                lp.marginStart = dp(10)
                layoutParams = lp
                setOnClickListener { launchInstalledApp(installedPkg) }
            }
            actionRow.addView(playBtn)
        }
        detailContainer.addView(actionRow)

        val progressRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(cardBg())
            setPadding(dp(14), dp(12), dp(14), dp(12))
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(10)
            layoutParams = lp
            visibility = View.GONE
        }
        val progressLabel = TextView(this).apply {
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(txtColor())
            setPadding(0, 0, 0, dp(6))
        }
        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressDrawable = ContextCompat.getDrawable(this@MainActivity, R.drawable.progress_purple)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(8))
        }
        progressRow.addView(progressLabel)
        progressRow.addView(progress)
        detailProgressRow = progressRow
        detailProgressBar = progress
        detailProgressLabel = progressLabel
        detailContainer.addView(progressRow)

        val existingDl = db.findDownloadForRepo(app.repoFullName)
        val isDownloading = activeDownloads.contains(app.repoFullName) || existingDl?.status == "downloading"
        if (isDownloading) {
            progressRow.visibility = View.VISIBLE
            val pct = if (existingDl != null && existingDl.totalBytes > 0) {
                ((existingDl.downloadedBytes * 100) / existingDl.totalBytes).toInt().coerceIn(0, 100)
            } else {
                0
            }
            progress.progress = pct
            progressLabel.text = "Downloading $pct%"
            installBtn.text = "Downloading..."
            installBtn.isEnabled = false
            installBtn.alpha = 0.65f
        } else if (installedPkg != null) {
            installBtn.text = "Uninstall"
            installBtn.setOnClickListener { uninstallApp(installedPkg) }
        } else if (existingDl != null && existingDl.status == "completed" && File(existingDl.targetPath).exists()) {
            installBtn.text = "Install ${existingDl.version}"
            installBtn.setOnClickListener { installPackageFile(existingDl.targetPath, app.repoFullName) }
        }

        val stableRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(cardBg())
            setPadding(dp(14), dp(10), dp(14), dp(10))
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(14)
            layoutParams = lp
        }
        val stableCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        stableCol.addView(TextView(this).apply {
            text = "Stable updates only"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(txtColor())
        })
        stableCol.addView(TextView(this).apply {
            text = "Skips beta, nightly, and canary builds"
            textSize = 12f
            setTextColor(mutedColor())
        })
        val stableSwitch = Switch(this).apply {
            isChecked = db.isStableOnly(app.repoFullName)
            setOnCheckedChangeListener { _, checked ->
                db.setStableOnly(app.repoFullName, checked)
                renderDetails(app, offline)
            }
        }
        stableRow.addView(stableCol)
        stableRow.addView(stableSwitch)
        detailContainer.addView(stableRow)

        val aboutCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(cardBg())
            setPadding(dp(16), dp(14), dp(16), dp(14))
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(14)
            layoutParams = lp
        }
        aboutCard.addView(TextView(this).apply {
            text = "About this app"
            textSize = 17f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(txtColor())
            setPadding(0, 0, 0, dp(6))
        })
        aboutCard.addView(TextView(this).apply {
            text = MarkdownRenderer.render(
                app.description.ifBlank { "No description provided by the developer." },
                accentColor(),
                accentColor()
            )
            textSize = 14f
            setTextColor(txtColor())
            setLineSpacing(dp(2).toFloat(), 1.15f)
        })
        detailContainer.addView(aboutCard)

        val ratingCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(cardBg())
            setPadding(dp(16), dp(14), dp(16), dp(14))
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(12)
            layoutParams = lp
        }
        val currentRating = db.getRating(app.repoFullName)
        ratingCard.addView(TextView(this).apply {
            text = "Your rating (local)"
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(txtColor())
        })
        val ratingRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        for (s in 1..5) {
            val btn = makePillButton("$s", currentRating >= s) {
                db.setRating(app.repoFullName, s)
                renderDetails(app, offline)
            }
            val lp = LinearLayout.LayoutParams(0, dp(36), 1f)
            lp.marginEnd = if (s < 5) dp(6) else 0
            btn.layoutParams = lp
            btn.setPadding(0, 0, 0, 0)
            ratingRow.addView(btn)
        }
        ratingCard.addView(ratingRow)
        detailContainer.addView(ratingCard)

        val releasesHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        detailContainer.addView(releasesHost)

        val stableOnly = db.isStableOnly(app.repoFullName)
        if (offline) {
            executor.execute {
                val raw = db.loadReleasesCache(app.repoFullName)
                val cachedReleases = api.parseReleases(raw)
                runOnUiThread {
                    if (selectedApp?.repoFullName != app.repoFullName || screen != Screen.DETAILS) return@runOnUiThread
                    bindReleasesToDetails(app, cachedReleases, stableOnly, installedPkg, installedVer, existingDl, isDownloading, installBtn, releasesHost, offline = true)
                }
            }
            return
        }

        setTopLoading(true)
        executor.execute {
            try {
                val (allReleases, raw) = api.releasesWithRaw(app.repoFullName)
                db.saveReleasesCache(app.repoFullName, raw)
                runOnUiThread {
                    setTopLoading(false)
                    if (selectedApp?.repoFullName != app.repoFullName || screen != Screen.DETAILS) return@runOnUiThread
                    bindReleasesToDetails(app, allReleases, stableOnly, installedPkg, installedVer, existingDl, isDownloading, installBtn, releasesHost, offline = false)
                }
            } catch (e: Exception) {
                val raw = db.loadReleasesCache(app.repoFullName)
                val fallback = api.parseReleases(raw)
                runOnUiThread {
                    setTopLoading(false)
                    if (selectedApp?.repoFullName != app.repoFullName || screen != Screen.DETAILS) return@runOnUiThread
                    if (fallback.isNotEmpty()) {
                        bindReleasesToDetails(app, fallback, stableOnly, installedPkg, installedVer, existingDl, isDownloading, installBtn, releasesHost, offline = true)
                    } else {
                        releasesHost.addView(TextView(this).apply {
                            text = e.message ?: "Failed to load releases"
                            textSize = 13f
                            setTextColor(mutedColor())
                            setPadding(0, dp(12), 0, 0)
                        })
                    }
                }
            }
        }
    }

    private fun bindReleasesToDetails(
        app: AppEntry,
        allReleases: List<ReleaseInfo>,
        stableOnly: Boolean,
        installedPkg: String?,
        installedVer: String?,
        existingDl: DownloadRecord?,
        isDownloading: Boolean,
        installBtn: TextView,
        releasesHost: LinearLayout,
        offline: Boolean
    ) {
        releasesHost.removeAllViews()
        val selection = findBestRelease(allReleases, stableOnly)
        val chosen = selection.release

        if (chosen == null) {
            val isNoStable = stableOnly && allReleases.isNotEmpty()
            if (!isDownloading && installedPkg == null) {
                installBtn.text = if (isNoStable) "No stable build found" else "No releases available"
                installBtn.setBackgroundResource(pillChipBg())
                installBtn.setTextColor(mutedColor())
                installBtn.isEnabled = isNoStable
                installBtn.setOnClickListener {
                    if (isNoStable) {
                        db.setStableOnly(app.repoFullName, false)
                        renderDetails(app, offline)
                    }
                }
            }
            val warnCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(if (isNoStable) warningBg() else cardBg())
                setPadding(dp(16), dp(14), dp(16), dp(14))
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.topMargin = dp(14)
                layoutParams = lp
            }
            warnCard.addView(TextView(this).apply {
                text = if (isNoStable) "No stable build available" else "No published releases found"
                textSize = 16f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(if (isNoStable) warningTextColor() else txtColor())
            })
            warnCard.addView(TextView(this).apply {
                text = if (isNoStable) {
                    "Checked ${allReleases.size} release(s) — none matched 'Stable updates only' (skipping prereleases, beta, nightly, and canary builds)."
                } else {
                    if (offline) "No cached release notes saved for offline viewing." else "This repository hasn't published any installable Android releases on GitHub."
                }
                textSize = 13f
                setTextColor(if (isNoStable) warningTextColor() else mutedColor())
                setPadding(0, dp(6), 0, if (isNoStable) dp(12) else 0)
            })
            if (isNoStable) {
                val showAllBtn = makePillButton("Show all releases (incl. pre-releases)", true) {
                    db.setStableOnly(app.repoFullName, false)
                    renderDetails(app, offline)
                }
                showAllBtn.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40))
                warnCard.addView(showAllBtn)
            }
            releasesHost.addView(warnCard)
            return
        }

        if (stableOnly && selection.skippedCount > 0) {
            releasesHost.addView(TextView(this).apply {
                text = "Showing latest stable (${chosen.tagName}) · skipped ${selection.skippedCount} newer unstable build(s)"
                textSize = 12f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(accentColor())
                setBackgroundResource(pillChipBg())
                setPadding(dp(12), dp(8), dp(12), dp(8))
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.topMargin = dp(12)
                layoutParams = lp
            })
        }

        val installableAssets = selection.assets
        val best = installableAssets.firstOrNull()
        val hasDownloadedFile = existingDl != null &&
            existingDl.status == "completed" &&
            existingDl.version == chosen.tagName &&
            File(existingDl.targetPath).exists()
        val updateAvailable = installedPkg != null && installedVer != null && isNewerVersion(chosen.tagName, installedVer)

        if (!isDownloading) {
            installBtn.isEnabled = true
            installBtn.alpha = 1f
            installBtn.setBackgroundResource(pillPrimaryBg())
            installBtn.setTextColor(primaryBtnTextColor())
            when {
                hasDownloadedFile -> {
                    installBtn.text = "Install ${chosen.tagName}"
                    installBtn.setOnClickListener { installPackageFile(existingDl!!.targetPath, app.repoFullName) }
                }
                installedPkg != null && updateAvailable && best != null -> {
                    installBtn.text = "Update ${chosen.tagName}"
                    installBtn.setOnClickListener { startDownload(app, chosen.tagName, best) }
                }
                installedPkg != null -> {
                    installBtn.text = "Uninstall"
                    installBtn.setOnClickListener { uninstallApp(installedPkg) }
                }
                best != null -> {
                    installBtn.text = "Download ${chosen.tagName}"
                    installBtn.setOnClickListener { startDownload(app, chosen.tagName, best) }
                }
            }
        }

        if (chosen.body.isNotBlank()) {
            val whatsNewCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(cardBg())
                setPadding(dp(16), dp(14), dp(16), dp(14))
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.topMargin = dp(12)
                layoutParams = lp
            }
            whatsNewCard.addView(TextView(this).apply {
                text = "What's new · ${chosen.tagName}"
                textSize = 17f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(txtColor())
                setPadding(0, 0, 0, dp(6))
            })
            whatsNewCard.addView(TextView(this).apply {
                text = MarkdownRenderer.render(chosen.body, accentColor(), accentColor())
                textSize = 13f
                setTextColor(txtColor())
                setLineSpacing(dp(2).toFloat(), 1.15f)
            })
            releasesHost.addView(whatsNewCard)
        }

        if (installableAssets.isNotEmpty() && !offline) {
            releasesHost.addView(TextView(this).apply {
                text = "Available packages"
                textSize = 16f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(txtColor())
                setPadding(0, dp(14), 0, dp(6))
            })
            for (asset in installableAssets) {
                val sizeMb = String.format("%.1f MB", asset.sizeBytes / 1048576.0)
                val b = makePillButton("${asset.name} ($sizeMb · ${asset.architecture})", false) {
                    val already = db.findDownloadForRepo(app.repoFullName)
                    if (already != null && already.status == "completed" && already.assetName == asset.name && File(already.targetPath).exists()) {
                        installPackageFile(already.targetPath, app.repoFullName)
                    } else {
                        startDownload(app, chosen.tagName, asset)
                    }
                }
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.bottomMargin = dp(8)
                b.layoutParams = lp
                releasesHost.addView(b)
            }
        }
    }

    private fun startDownload(app: AppEntry, version: String, asset: ReleaseAsset) {
        if (!activeDownloads.add(app.repoFullName)) return

        val dir = File(filesDir, "downloads")
        if (!dir.exists()) dir.mkdirs()
        val safeName = asset.name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val target = File(dir, safeName)
        if (target.exists() && target.length() > 0 && target.length() == asset.sizeBytes) {
            activeDownloads.remove(app.repoFullName)
            installPackageFile(target.absolutePath, app.repoFullName)
            return
        }

        val part = File(dir, "$safeName.part")
        val id = db.insertDownload(
            DownloadRecord(0L, app.repoFullName, app.name, app.iconUrl, version, asset.name, asset.downloadUrl, target.absolutePath, 0L, asset.sizeBytes, "downloading")
        )

        if (screen == Screen.DETAILS && selectedApp?.repoFullName == app.repoFullName) {
            detailProgressRow?.visibility = View.VISIBLE
            detailProgressBar?.progress = 0
            detailProgressLabel?.text = "Connecting..."
            detailInstallBtn?.text = "Downloading..."
            detailInstallBtn?.isEnabled = false
            detailInstallBtn?.alpha = 0.65f
        }

        executor.execute {
            try {
                val existing = if (part.exists()) part.length() else 0L
                val conn = URL(asset.downloadUrl).openConnection() as HttpURLConnection
                conn.connectTimeout = 15000
                conn.readTimeout = 30000
                if (existing > 0) conn.setRequestProperty("Range", "bytes=$existing-")
                val total = if (asset.sizeBytes > 0) asset.sizeBytes else conn.contentLengthLong
                var downloaded = existing
                conn.inputStream.use { input ->
                    FileOutputStream(part, existing > 0).use { output ->
                        val buffer = ByteArray(32768)
                        var lastUi = 0L
                        var lastDb = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastDb > 600) {
                                lastDb = now
                                db.updateDownload(id, downloaded, total, "downloading")
                            }
                            if (now - lastUi > 160) {
                                lastUi = now
                                val pct = if (total > 0) ((downloaded * 100) / total).toInt().coerceIn(0, 100) else 0
                                val label = String.format("Downloading %d%% · %.1f / %.1f MB", pct, downloaded / 1048576.0, total / 1048576.0)
                                val snapDl = downloaded
                                val snapTot = total
                                runOnUiThread {
                                    if (screen == Screen.DETAILS && selectedApp?.repoFullName == app.repoFullName) {
                                        detailProgressRow?.visibility = View.VISIBLE
                                        detailProgressBar?.let { animateProgress(it, pct) }
                                        detailProgressLabel?.text = label
                                    } else if (screen == Screen.MY_APPS) {
                                        activeDownloadAdapter?.updateItemProgress(id, snapDl, snapTot, "downloading", "")
                                    }
                                }
                            }
                        }
                    }
                }
                conn.disconnect()
                if (part.exists()) part.renameTo(target)
                val apkPkg = extractPackageName(target)
                if (apkPkg.isNotEmpty()) {
                    repoToPackage[app.repoFullName] = apkPkg
                    db.setPackageName(app.repoFullName, apkPkg)
                }
                db.updateDownload(id, downloaded, total.coerceAtLeast(downloaded), "completed", "", apkPkg)
                activeDownloads.remove(app.repoFullName)
                notifyUser(id.toInt(), "Download complete", "${app.name} $version is ready to install")
                runOnUiThread {
                    if (screen == Screen.DETAILS && selectedApp?.repoFullName == app.repoFullName) {
                        detailProgressBar?.let { animateProgress(it, 100) }
                        detailProgressLabel?.text = "Downloaded · ready to install"
                        detailInstallBtn?.text = "Install $version"
                        detailInstallBtn?.isEnabled = true
                        detailInstallBtn?.alpha = 1f
                        detailInstallBtn?.setOnClickListener { installPackageFile(target.absolutePath, app.repoFullName) }
                    } else if (screen == Screen.MY_APPS) {
                        activeDownloadAdapter?.updateItemProgress(id, downloaded, total.coerceAtLeast(downloaded), "completed", "")
                    }
                }
            } catch (e: Exception) {
                activeDownloads.remove(app.repoFullName)
                val errMsg = e.message ?: "Download failed"
                db.updateDownload(id, 0L, asset.sizeBytes, "failed", errMsg)
                runOnUiThread {
                    if (screen == Screen.DETAILS && selectedApp?.repoFullName == app.repoFullName) {
                        detailProgressLabel?.text = errMsg
                        detailInstallBtn?.text = "Retry download"
                        detailInstallBtn?.isEnabled = true
                        detailInstallBtn?.alpha = 1f
                        detailInstallBtn?.setOnClickListener { startDownload(app, version, asset) }
                    } else if (screen == Screen.MY_APPS) {
                        renderMyApps()
                    }
                }
            }
        }
    }

    private fun extractPackageName(file: File): String {
        return try {
            @Suppress("DEPRECATION")
            val info = packageManager.getPackageArchiveInfo(file.absolutePath, 0)
            info?.packageName ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun renderSettings() {
        detailContainer.removeAllViews()

        val themeCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(cardBg())
            setPadding(dp(16), dp(14), dp(16), dp(14))
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.bottomMargin = dp(10)
            layoutParams = lp
        }
        themeCard.addView(TextView(this).apply {
            text = "Theme"
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(txtColor())
            setPadding(0, 0, 0, dp(10))
        })
        val segmented = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundResource(segmentedBg())
            setPadding(dp(4), dp(4), dp(4), dp(4))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(42))
        }
        val themeOptions = listOf("system" to "System", "light" to "Light", "dark" to "Dark")
        for ((key, label) in themeOptions) {
            val active = themePref == key || (themePref == "oled" && key == "dark")
            val seg = TextView(this).apply {
                text = label
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                if (active) {
                    setBackgroundResource(pillPrimaryBg())
                    setTextColor(primaryBtnTextColor())
                } else {
                    background = null
                    setTextColor(txtColor())
                }
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                setOnClickListener {
                    if (themePref != key) {
                        db.setSetting("theme", key)
                        recreate()
                    }
                }
            }
            segmented.addView(seg)
        }
        themeCard.addView(segmented)
        detailContainer.addView(themeCard)

        fun addSwitchRow(title: String, subtitle: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(cardBg())
                setPadding(dp(16), dp(12), dp(16), dp(12))
                val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                lp.bottomMargin = dp(10)
                layoutParams = lp
            }
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(TextView(this).apply {
                text = title
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(txtColor())
            })
            col.addView(TextView(this).apply {
                text = subtitle
                textSize = 12f
                setTextColor(mutedColor())
            })
            val sw = Switch(this).apply {
                isChecked = checked
                setOnCheckedChangeListener { _, isChecked -> onToggle(isChecked) }
            }
            row.addView(col)
            row.addView(sw)
            detailContainer.addView(row)
        }

        addSwitchRow("Auto updates", "Automatically download updates for saved apps", autoUpdatesEnabled) { enabled ->
            autoUpdatesEnabled = enabled
            db.setSetting("auto_updates", if (enabled) "1" else "0")
        }

        addSwitchRow("Wi-Fi only", "Only auto-download updates on Wi-Fi", wifiOnlyUpdates) { enabled ->
            wifiOnlyUpdates = enabled
            db.setSetting("wifi_only", if (enabled) "1" else "0")
        }

        val tokenCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(cardBg())
            setPadding(dp(16), dp(14), dp(16), dp(14))
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(6)
            layoutParams = lp
        }
        val hasToken = loadToken().isNotEmpty()
        tokenCard.addView(TextView(this).apply {
            text = "GitHub Personal Access Token"
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(txtColor())
        })
        tokenCard.addView(TextView(this).apply {
            text = if (hasToken) "Signed in as ${db.getSetting("git_username", "")}" else "Optional: boosts rate limits and enables starring repos"
            textSize = 12f
            setTextColor(mutedColor())
            setPadding(0, dp(4), 0, dp(8))
        })
        val tokenInput = EditText(this).apply {
            hint = "ghp_..."
            setBackgroundResource(inputBg())
            setTextColor(txtColor())
            setHintTextColor(mutedColor())
            setPadding(dp(14), dp(10), dp(14), dp(10))
            isSingleLine = true
            textSize = 14f
        }
        tokenCard.addView(tokenInput)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }

        lateinit var saveBtn: TextView
        saveBtn = makePillButton("Save Token", true) {
            val tok = tokenInput.text.toString().trim()
            if (tok.isEmpty()) return@makePillButton

            saveBtn.isEnabled = false
            executor.execute {
                try {
                    val login = api.validateToken(tok)
                    saveToken(tok)
                    db.setSetting("git_username", login)
                    
                    runOnUiThread {
                        saveBtn.isEnabled = true
                        Toast.makeText(this@MainActivity, "Signed in as $login", Toast.LENGTH_SHORT).show()
                        renderSettings()
                    }

                    val stars: List<AppEntry> = api.getStarred()

                    if (stars.isNotEmpty()) {
                        db.addGitStarred(stars)
                    }

                    for (app in stars) {
                        try {
                            val rels = api.releasesWithRaw(app.repoFullName)
                            db.saveReleasesCache(app.repoFullName, rels.second)
                        } catch (_: Exception) {
                        }
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        saveBtn.isEnabled = true
                        Toast.makeText(this@MainActivity, e.message ?: "Invalid token", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
        btnRow.addView(saveBtn)
        if (hasToken) {
            val rm = makePillButton("Remove", false) {
                saveToken("")
                renderSettings()
            }
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.marginStart = dp(8)
            rm.layoutParams = lp
            btnRow.addView(rm)
        }
        tokenCard.addView(btnRow)
        detailContainer.addView(tokenCard)
    }

    private fun installPackageFile(path: String, repoFullName: String) {
        val file = File(path)
        if (!file.exists()) {
            Toast.makeText(this, "APK file missing", Toast.LENGTH_SHORT).show()
            return
        }
        val pkg = extractPackageName(file)
        if (pkg.isNotEmpty() && repoFullName.isNotEmpty()) {
            repoToPackage[repoFullName] = pkg
            db.setPackageName(repoFullName, pkg)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            Toast.makeText(this, "Allow installs for GitLife and tap Install again", Toast.LENGTH_LONG).show()
            return
        }
        val lower = file.name.lowercase()
        if (lower.endsWith(".xapk") || lower.endsWith(".apks")) {
            installSplitArchive(file, repoFullName)
            return
        }
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(intent)
    }

    private fun installSplitArchive(archive: File, repoFullName: String) {
        val tempDir = File(cacheDir, "apks/${System.currentTimeMillis()}").apply { mkdirs() }
        val apks = mutableListOf<File>()
        ZipInputStream(FileInputStream(archive)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && entry.name.lowercase().endsWith(".apk")) {
                    val out = File(tempDir, File(entry.name).name)
                    FileOutputStream(out).use { zis.copyTo(it) }
                    apks.add(out)
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        if (apks.isEmpty()) {
            Toast.makeText(this, "No APK found in archive", Toast.LENGTH_SHORT).show()
            return
        }
        val installer = packageManager.packageInstaller
        val sessionId = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
        val session = installer.openSession(sessionId)
        for (apk in apks) {
            FileInputStream(apk).use { input ->
                session.openWrite(apk.name, 0, apk.length()).use { output ->
                    input.copyTo(output)
                    session.fsync(output)
                }
            }
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val broadcastIntent = Intent(this, InstallResultReceiver::class.java).apply {
            putExtra("apk_path", archive.absolutePath)
            putExtra("repo", repoFullName)
        }
        val pi = PendingIntent.getBroadcast(this, sessionId, broadcastIntent, flags)
        session.commit(pi.intentSender)
        session.close()
    }

    private fun showBanner(message: String) {
        statusBanner.text = message
        statusBanner.visibility = View.VISIBLE
    }

    private fun hasNetwork(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("gitlife", "GitLife", NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
    }

    private fun notifyUser(id: Int, title: String, body: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val n = NotificationCompat.Builder(this, "gitlife")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .build()
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(id, n)
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = ks.getKey("gitlife_token", null)
        if (existing is SecretKey) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder("gitlife_token", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun saveToken(token: String) {
        val prefs = getSharedPreferences("gitlife_secure", Context.MODE_PRIVATE)
        if (token.isEmpty()) {
            prefs.edit().clear().apply()
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val enc = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        prefs.edit()
            .putString("tok", Base64.encodeToString(enc, Base64.NO_WRAP))
            .putString("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .apply()
    }

    private fun loadToken(): String {
        return try {
            val prefs = getSharedPreferences("gitlife_secure", Context.MODE_PRIVATE)
            val enc = prefs.getString("tok", null) ?: return ""
            val iv = prefs.getString("iv", null) ?: return ""
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
            String(cipher.doFinal(Base64.decode(enc, Base64.NO_WRAP)), Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    private class AppAdapter(
        private val items: List<AppEntry>,
        private val oled: Boolean,
        private val installedLookup: (String) -> String?,
        private val onCardClick: (AppEntry) -> Unit,
        private val onActionClick: (AppEntry, String?) -> Unit
    ) : RecyclerView.Adapter<AppAdapter.Holder>() {
        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val card: LinearLayout = view.findViewById(R.id.cardRoot)
            val icon: ImageView = view.findViewById(R.id.itemIcon)
            val title: TextView = view.findViewById(R.id.itemTitle)
            val meta: TextView = view.findViewById(R.id.itemMeta)
            val desc: TextView = view.findViewById(R.id.itemDesc)
            val action: TextView = view.findViewById(R.id.itemAction)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            return Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_app, parent, false))
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val item = items[position]
            val ctx = holder.itemView.context
            holder.card.setBackgroundResource(if (oled) R.drawable.bg_card_oled else R.drawable.bg_card_light)
            holder.title.setTextColor(ContextCompat.getColor(ctx, if (oled) R.color.oled_text else R.color.light_text))
            holder.meta.setTextColor(ContextCompat.getColor(ctx, if (oled) R.color.oled_muted else R.color.light_muted))
            holder.desc.setTextColor(ContextCompat.getColor(ctx, if (oled) R.color.oled_text else R.color.light_text))
            holder.title.text = item.name
            holder.meta.text = "${item.owner} · ${item.stars} stars"
            holder.desc.text = item.description.ifBlank { item.repoFullName }
            IconLoader.load(item.iconUrl, holder.icon)
            val installedPkg = installedLookup(item.repoFullName)
            holder.action.text = if (installedPkg != null) "Open" else "Get"
            holder.action.setBackgroundResource(if (oled) R.drawable.bg_btn_primary_oled else R.drawable.bg_btn_primary_light)
            holder.action.setTextColor(if (oled) Color.BLACK else Color.WHITE)
            holder.card.setOnClickListener { onCardClick(item) }
            holder.action.setOnClickListener { onActionClick(item, installedPkg) }
        }

        override fun getItemCount(): Int = items.size
    }

    private class DownloadAdapter(
        private val items: MutableList<DownloadRecord>,
        private val oled: Boolean,
        private val installedLookup: (String) -> String?,
        private val onCardClick: (DownloadRecord) -> Unit,
        private val onActionClick: (DownloadRecord, String?) -> Unit
    ) : RecyclerView.Adapter<DownloadAdapter.Holder>() {
        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val card: LinearLayout = view.findViewById(R.id.cardRoot)
            val icon: ImageView = view.findViewById(R.id.itemIcon)
            val title: TextView = view.findViewById(R.id.itemTitle)
            val meta: TextView = view.findViewById(R.id.itemMeta)
            val desc: TextView = view.findViewById(R.id.itemDesc)
            val progress: ProgressBar = view.findViewById(R.id.itemProgress)
            val action: TextView = view.findViewById(R.id.itemAction)
        }

        fun updateItemProgress(id: Long, downloaded: Long, total: Long, status: String, error: String) {
            val idx = items.indexOfFirst { it.id == id }
            if (idx < 0) return
            val old = items[idx]
            items[idx] = old.copy(downloadedBytes = downloaded, totalBytes = total, status = status, error = error)
            notifyItemChanged(idx, PAYLOAD_PROGRESS)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            return Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_app, parent, false))
        }

        override fun onBindViewHolder(holder: Holder, position: Int, payloads: MutableList<Any>) {
            if (payloads.contains(PAYLOAD_PROGRESS)) {
                bindProgress(holder, items[position])
                return
            }
            super.onBindViewHolder(holder, position, payloads)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val item = items[position]
            val ctx = holder.itemView.context
            holder.card.setBackgroundResource(if (oled) R.drawable.bg_card_oled else R.drawable.bg_card_light)
            holder.title.setTextColor(ContextCompat.getColor(ctx, if (oled) R.color.oled_text else R.color.light_text))
            holder.meta.setTextColor(ContextCompat.getColor(ctx, if (oled) R.color.oled_muted else R.color.light_muted))
            holder.desc.setTextColor(ContextCompat.getColor(ctx, if (oled) R.color.oled_muted else R.color.light_muted))
            holder.title.text = item.appName
            IconLoader.load(item.iconUrl, holder.icon)
            holder.action.setBackgroundResource(if (oled) R.drawable.bg_btn_primary_oled else R.drawable.bg_btn_primary_light)
            holder.action.setTextColor(if (oled) Color.BLACK else Color.WHITE)
            bindProgress(holder, item)
            holder.card.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos in items.indices) onCardClick(items[pos])
            }
            holder.action.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos in items.indices) {
                    val rec = items[pos]
                    onActionClick(rec, installedLookup(rec.repoFullName))
                }
            }
        }

        private fun bindProgress(holder: Holder, item: DownloadRecord) {
            val installedPkg = installedLookup(item.repoFullName)
            holder.meta.text = if (installedPkg != null) "${item.version} · installed" else "${item.version} · ${item.status}"
            val pct = if (item.totalBytes > 0) ((item.downloadedBytes * 100) / item.totalBytes).toInt().coerceIn(0, 100) else 0
            holder.progress.visibility = if (item.status == "downloading") View.VISIBLE else View.GONE
            if (item.status == "downloading") {
                holder.progress.progress = pct
            }
            holder.desc.text = when {
                item.status == "failed" -> item.error.ifBlank { "Download failed" }
                installedPkg != null -> "Installed on device"
                item.status == "completed" -> "Ready to install"
                else -> String.format("%.1f / %.1f MB", item.downloadedBytes / 1048576.0, item.totalBytes / 1048576.0)
            }
            holder.action.text = when {
                installedPkg != null -> "Open"
                item.status == "completed" -> "Install"
                item.status == "downloading" -> "$pct%"
                item.status == "failed" -> "Retry"
                else -> "View"
            }
        }

        override fun getItemCount(): Int = items.size

        companion object {
            private const val PAYLOAD_PROGRESS = "progress"
        }
    }
}

class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(confirm)
            }
            return
        }
        if (status == PackageInstaller.STATUS_SUCCESS) {
            val apkPath = intent.getStringExtra("apk_path")
            if (!apkPath.isNullOrBlank()) {
                val f = File(apkPath)
                if (f.exists()) f.delete()
            }
            val repo = intent.getStringExtra("repo")
            if (!repo.isNullOrBlank()) {
                val db = StoreDb(context)
                val dl = db.findDownloadForRepo(repo)
                if (dl != null) db.updateDownload(dl.id, dl.downloadedBytes, dl.totalBytes, "installed", "", dl.packageName)
            }
            Toast.makeText(context, "Installed", Toast.LENGTH_LONG).show()
        } else {
            val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Install failed"
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        }
    }
}

class PackageInstalledReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pkg = intent.data?.schemeSpecificPart ?: return
        val db = StoreDb(context)
        val mappings = db.loadAllPackageMappings()
        for ((repo, mappedPkg) in mappings) {
            if (mappedPkg == pkg) {
                val dl = db.findDownloadForRepo(repo)
                if (dl != null) {
                    val f = File(dl.targetPath)
                    if (f.exists()) f.delete()
                    if (dl.status == "completed") {
                        db.updateDownload(dl.id, dl.downloadedBytes, dl.totalBytes, "installed", "", pkg)
                    }
                }
            }
        }
    }
}
