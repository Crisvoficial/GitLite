package com.gitlite.app

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private val io = Executors.newSingleThreadExecutor()
    private val REQ_PICK_FILE = 1001
    private val REQ_EDIT_FILE = 1002
    private val REQ_PICK_ASSET = 1003
    private val REQ_PICK_NEW_REL_ASSET = 1004
    private val REQ_PICK_MEDIA = 1010
    private var mediaBodyEt: EditText? = null
    private var mediaRepo: Repo? = null
    private var pendingReleaseId: Long = 0L
    private var pendingReleaseHost: LinearLayout? = null
    private var newRelAssetUri: Uri? = null
    private var newRelAssetName: String = ""
    private var newRelAssetInfoTv: TextView? = null
    private var pullStartY: Float = -1f
    private var pullStartX: Float = -1f
    private var pullReady: Boolean = false
    private var pullIndicator: FrameLayout? = null
    private var pullIconTv: TextView? = null
    private val lastRunStatuses = HashMap<Long, String>()
    private val pollHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var pollRunnable: Runnable? = null
    private val timingViews = mutableListOf<Pair<TextView, WorkflowRun>>()
    private var expectRunUntil = 0L
    private val progressNotifId = 7001
    private var actionsSignature: String = ""
    private var watchRepo: Repo? = null
    private var watchHost: LinearLayout? = null
    private var notifPermAsked = false

    private lateinit var prefs: Prefs
    private lateinit var api: GitHubApi

    private lateinit var rootFrame: FrameLayout
    private lateinit var contentHost: LinearLayout
    private lateinit var drawerScrim: View
    private lateinit var drawerPanel: LinearLayout
    private lateinit var drawerRepoList: LinearLayout
    private lateinit var drawerUserTv: TextView
    private lateinit var drawerThemeBtn: Button

    private var allRepos: List<Repo> = emptyList()
    private var starredRepos: List<Repo> = emptyList()
    private var exploreResults: List<Repo> = emptyList()
    private var exploreQuery: String = ""
    private var reposError: String? = null
    private var currentRepo: Repo? = null
    private var currentRepoStarred: Boolean = false
    private var currentPath: String = ""
    private var currentTab: Int = 0 // 0=Archivos, 1=Releases, 2=Actions, 3=Subir
    private var isTranslated: Boolean = false
    private var translatedDesc: String? = null
    private var translatedReadme: String? = null
    private var lastRawReadme: String = ""
    private var translateFab: Button? = null
    private var repoDescTv: TextView? = null
    private var readmeTitleTv: TextView? = null
    private var readmeBodyTv: TextView? = null
    private var filesExpanded: Boolean = false
    private var searchQuery: String = ""
    private var drawerOpen: Boolean = false
    private var edgeDragStartX: Float = -1f
    private var edgeDragStartY: Float = -1f

    // Upload state
    private var pickedUri: Uri? = null
    private var pickedName: String = ""
    private var pickedInfoTv: TextView? = null
    private var uploadPathEt: EditText? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        ThemeHelper.getOverrideConfig(prefs.themeMode)?.let {
            @Suppress("DEPRECATION")
            resources.updateConfiguration(
                android.content.res.Configuration(resources.configuration).apply {
                    uiMode = (uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK.inv()) or it.uiMode
                },
                resources.displayMetrics
            )
        }
        api = GitHubApi(prefs.token)

        try {
            createNotificationChannel()
            buildShell()
            ThemeHelper.applyStatusBar(this)

            if (prefs.token.isBlank()) {
                showLogin()
            } else {
                refreshUserAndRepos()
            }
        } catch (e: Throwable) {
            val tv = TextView(this).apply {
                text = "Error al iniciar GitLite:\n\n${android.util.Log.getStackTraceString(e)}"
                textSize = 12f
                setPadding(dp(16), dp(24), dp(16), dp(24))
                setTextIsSelectable(true)
            }
            setContentView(ScrollView(this).apply { addView(tv) })
        }
    }

    private val langCodes = arrayOf("es", "en", "pt", "fr", "it", "de")
    private val langNames = arrayOf("Español", "English", "Português", "Français", "Italiano", "Deutsch")
    private fun langLabel(): String {
        val i = langCodes.indexOf(prefs.targetLang).coerceAtLeast(0)
        return langNames[i]
    }

    private val accentNames = arrayOf("Azul vivo", "Rojo", "Cian", "Verde lima", "Rosa coral", "Naranja", "Violeta")
    private val accentColors = intArrayOf(
        0xFF3B82F6.toInt(),
        0xFFEF4444.toInt(),
        0xFF06B6D4.toInt(),
        0xFF22C55E.toInt(),
        0xFFF43F5E.toInt(),
        0xFFF97316.toInt(),
        0xFFA855F7.toInt()
    )
    private fun accentColor(): Int = accentColors[prefs.accentIndex.coerceIn(0, accentColors.lastIndex)]

    private fun isDark(): Boolean {
        return when (prefs.themeMode) {
            "light" -> false
            "dark" -> true
            else -> (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        }
    }
    private fun blend(base: Int, tint: Int, ratio: Float): Int {
        val inv = 1f - ratio
        val a = android.graphics.Color.alpha(base)
        val r = (android.graphics.Color.red(base) * inv + android.graphics.Color.red(tint) * ratio).toInt()
        val g = (android.graphics.Color.green(base) * inv + android.graphics.Color.green(tint) * ratio).toInt()
        val b = (android.graphics.Color.blue(base) * inv + android.graphics.Color.blue(tint) * ratio).toInt()
        return android.graphics.Color.argb(a, r, g, b)
    }
    private fun colCanvas() = blend(if (isDark()) 0xFF0D1117.toInt() else 0xFFF4F6FA.toInt(), accentColor(), if (isDark()) 0.05f else 0.03f)
    private fun colGlassBar() = blend(if (isDark()) 0xE6161B22.toInt() else 0xE6FFFFFF.toInt(), accentColor(), if (isDark()) 0.07f else 0.04f)
    private fun colGlassCard() = blend(if (isDark()) 0xD9161B22.toInt() else 0xE6FFFFFF.toInt(), accentColor(), if (isDark()) 0.06f else 0.03f)
    private fun colGlassDrawer() = blend(if (isDark()) 0xF511161D.toInt() else 0xF5F8FAFC.toInt(), accentColor(), if (isDark()) 0.06f else 0.03f)
    private fun colInput() = blend(if (isDark()) 0xE61C2128.toInt() else 0xFFFFFFFF.toInt(), accentColor(), 0.04f)
    private fun colBorder() = if (isDark()) ((accentColor() and 0x00FFFFFF) or 0x26000000) else ((accentColor() and 0x00FFFFFF) or 0x22000000)
    private fun colTextPrimary() = if (isDark()) 0xFFF0F6FC.toInt() else 0xFF0F172A.toInt()
    private fun colTextSecondary() = if (isDark()) 0xFFC9D1D9.toInt() else 0xFF475569.toInt()
    private fun colTextMuted() = if (isDark()) 0xFF8B949E.toInt() else 0xFF64748B.toInt()
    private fun colGhostBg() = blend(if (isDark()) 0xFF1F242C.toInt() else 0xFFF1F5F9.toInt(), accentColor(), if (isDark()) 0.14f else 0.09f)

    private fun makeGlassBg(fill: Int, radiusDp: Int, stroke: Int = colBorder()): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(1), stroke)
        }
    private fun makePrimaryBg(): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF3B82F6.toInt(), 0xFF6366F1.toInt())
        ).apply {
            cornerRadius = dp(14).toFloat()
        }
    private fun makePillBg(): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply {
            setColor((accentColor() and 0x00FFFFFF) or 0x26000000)
            cornerRadius = dp(999).toFloat()
        }

    private fun buildShell() {
        rootFrame = FrameLayout(this).apply {
            setBackgroundColor(getColor(R.color.bg_canvas))
        }

        contentHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = dp(14)
            setPadding(p, p, p, p)
        }
        rootFrame.addView(contentHost, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        // Scrim behind drawer
        drawerScrim = View(this).apply {
            setBackgroundColor(getColor(R.color.scrim))
            visibility = View.GONE
            alpha = 0f
            setOnClickListener { toggleDrawer(false) }
        }
        rootFrame.addView(drawerScrim, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        // Glass side drawer
        val drawerWidth = dp(280)
        drawerPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_glass_drawer)
            setPadding(dp(16), dp(22), dp(16), dp(18))
            translationX = -drawerWidth.toFloat()
            visibility = View.GONE
        }

        val brandRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(12))
        }
        val avatarIv = android.widget.ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply { rightMargin = dp(10) }
            scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            background = makePillBg()
        }
        if (prefs.userAvatar.isNotBlank()) {
            val url = prefs.userAvatar
            io.execute {
                try {
                    val bmp = android.graphics.BitmapFactory.decodeStream(java.net.URL(url).openStream())
                    if (bmp != null) {
                        runOnUiThread {
                            avatarIv.setImageBitmap(bmp)
                        }
                    }
                } catch (_: Exception) {}
            }
        }
        val userCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val brandTv = TextView(this).apply {
            text = prefs.userName.ifBlank { "GitLite" }
            textSize = 16.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(colTextPrimary())
        }
        drawerUserTv = TextView(this).apply {
            text = prefs.userLogin.ifBlank { "Sin sesión" }.let { if (prefs.userLogin.isBlank()) it else "@$it" }
            textSize = 12.5f
            setTextColor(colTextMuted())
        }
        userCol.addView(brandTv)
        userCol.addView(drawerUserTv)
        brandRow.addView(avatarIv)
        brandRow.addView(userCol)
        drawerPanel.addView(brandRow)

        val reposNavBtn = makeDrawerButton("Repositorios") {
            toggleDrawer(false)
            currentRepo = null
            showReposScreen()
        }
        val starredNavBtn = makeDrawerButton("★  Con estrella") {
            toggleDrawer(false)
            currentRepo = null
            showStarredScreen()
        }
        val exploreNavBtn = makeDrawerButton("⌕  Explorar GitHub") {
            toggleDrawer(false)
            currentRepo = null
            showExploreScreen()
        }
        drawerThemeBtn = makeDrawerButton("Tema: ${ThemeHelper.label(prefs.themeMode)}") {
            prefs.themeMode = ThemeHelper.nextMode(prefs.themeMode)
            recreate()
        }
        val accentBtn = makeDrawerButton("Acento: ${accentNames[prefs.accentIndex.coerceIn(0, accentNames.lastIndex)]}") {
            AlertDialog.Builder(this)
                .setTitle("Color de acento")
                .setItems(accentNames) { _, idx ->
                    prefs.accentIndex = idx
                    recreate()
                }
                .show()
        }
        val langBtn = makeDrawerButton("Idioma: ${langLabel()}") {
            AlertDialog.Builder(this)
                .setTitle("Idioma de traducción")
                .setItems(langNames) { _, idx ->
                    prefs.targetLang = langCodes[idx]
                    translatedDesc = null
                    translatedReadme = null
                    isTranslated = false
                    recreate()
                }
                .show()
        }
        val logoutBtn = makeDrawerButton("Cerrar sesión") {
            toggleDrawer(false)
            prefs.clearSession()
            api = GitHubApi("")
            allRepos = emptyList()
            starredRepos = emptyList()
            exploreResults = emptyList()
            currentRepo = null
            showLogin()
        }.apply {
            setTextColor(getColor(R.color.danger))
        }

        drawerPanel.addView(reposNavBtn)
        drawerPanel.addView(starredNavBtn)
        drawerPanel.addView(exploreNavBtn)
        drawerPanel.addView(drawerThemeBtn)
        drawerPanel.addView(accentBtn)
        drawerPanel.addView(langBtn)
        val fileAppBtn = makeDrawerButton("App para archivos: ${savedFileAppLabel() ?: "preguntar"}") {
            val label = savedFileAppLabel()
            if (label == null) {
                Toast.makeText(this, "Aún no hay app predeterminada", Toast.LENGTH_SHORT).show()
            } else {
                AlertDialog.Builder(this)
                    .setTitle("App para archivos")
                    .setMessage("Siempre se abre con: $label")
                    .setPositiveButton("Deshacer") { _, _ ->
                        prefs.filePickerPkg = ""
                        recreate()
                    }
                    .setNegativeButton("Cerrar", null)
                    .show()
            }
        }
        drawerPanel.addView(fileAppBtn)
        drawerPanel.addView(logoutBtn)

        val divider = View(this).apply {
            setBackgroundColor(getColor(R.color.border_subtle))
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(1)).apply {
                topMargin = dp(12)
                bottomMargin = dp(10)
            }
        }
        drawerPanel.addView(divider)

        val reposLabel = TextView(this).apply {
            text = "REPOSITORIOS"
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(getColor(R.color.text_muted))
            setPadding(dp(4), 0, 0, dp(6))
        }
        drawerPanel.addView(reposLabel)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)
        }
        drawerRepoList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(drawerRepoList)
        drawerPanel.addView(scroll)

        rootFrame.addView(drawerPanel, FrameLayout.LayoutParams(drawerWidth, MATCH_PARENT, Gravity.START))

        // Floating circular translate button (bottom-right, visible when viewing a repo)
        translateFab = Button(this).apply {
            text = "文"
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
            setTextColor(0xFFFFFFFF.toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(accentColor())
            }
            elevation = dp(8).toFloat()
            setPadding(0, 0, 0, 0)
            minimumWidth = 0
            minimumHeight = 0
            visibility = View.GONE
            setOnClickListener { toggleTranslateCurrentRepo() }
        }
        rootFrame.addView(translateFab, FrameLayout.LayoutParams(dp(52), dp(52), Gravity.BOTTOM or Gravity.END).apply {
            rightMargin = dp(20)
            bottomMargin = dp(24)
        })

        // Floating Chrome-style pull-to-refresh indicator
        pullIconTv = TextView(this).apply {
            text = "↻"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(colTextMuted())
            gravity = Gravity.CENTER
        }
        pullIndicator = FrameLayout(this).apply {
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(colGlassCard())
                setStroke(dp(1), colBorder())
            }
            elevation = dp(8).toFloat()
            translationY = -dp(64).toFloat()
            alpha = 0f
            visibility = View.GONE
            addView(pullIconTv, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        rootFrame.addView(pullIndicator, FrameLayout.LayoutParams(dp(42), dp(42), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = dp(18)
        })

        // Apply dynamic canvas & drawer colors
        rootFrame.setBackgroundColor(colCanvas())
        drawerPanel.background = android.graphics.drawable.GradientDrawable().apply {
            setColor(colGlassDrawer())
            cornerRadii = floatArrayOf(0f, 0f, dp(24).toFloat(), dp(24).toFloat(), dp(24).toFloat(), dp(24).toFloat(), 0f, 0f)
            setStroke(dp(1), colBorder())
        }
        setContentView(rootFrame)
    }

    private fun isScrolledToTop(v: View): Boolean {
        if (v is ScrollView && v.scrollY > 0) return false
        if (v is android.view.ViewGroup) {
            for (i in 0 until v.childCount) {
                if (!isScrolledToTop(v.getChildAt(i))) return false
            }
        }
        return true
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        val threshold = dp(130).toFloat()
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> {
                if (!drawerOpen && ev.rawX <= dp(24)) {
                    edgeDragStartX = ev.rawX
                    edgeDragStartY = ev.rawY
                } else if (drawerOpen) {
                    edgeDragStartX = ev.rawX
                    edgeDragStartY = ev.rawY
                } else {
                    edgeDragStartX = -1f
                }
                if (!drawerOpen && isScrolledToTop(contentHost)) {
                    pullStartY = ev.rawY
                    pullStartX = ev.rawX
                    pullReady = false
                } else {
                    pullStartY = -1f
                }
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                if (edgeDragStartX >= 0f) {
                    val dx = ev.rawX - edgeDragStartX
                    val dy = kotlin.math.abs(ev.rawY - edgeDragStartY)
                    if (!drawerOpen && dx > dp(56) && dx > dy * 1.8f) {
                        edgeDragStartX = -1f
                        pullStartY = -1f
                        hidePullIndicator()
                        toggleDrawer(true)
                        return true
                    } else if (drawerOpen && dx < -dp(56) && kotlin.math.abs(dx) > dy * 1.8f) {
                        edgeDragStartX = -1f
                        pullStartY = -1f
                        hidePullIndicator()
                        toggleDrawer(false)
                        return true
                    }
                }
                if (pullStartY >= 0f && !drawerOpen) {
                    val dy = ev.rawY - pullStartY
                    val dx = kotlin.math.abs(ev.rawX - pullStartX)
                    if (dy > dp(16) && dy > dx * 2.0f && isScrolledToTop(contentHost)) {
                        val progress = (dy / threshold).coerceIn(0f, 1.25f)
                        pullIndicator?.let { ind ->
                            ind.visibility = View.VISIBLE
                            ind.translationY = (-dp(56) + dp(96) * progress).coerceAtMost(dp(72).toFloat())
                            ind.alpha = (progress * 1.3f).coerceIn(0f, 1f)
                        }
                        pullIconTv?.let { ic ->
                            ic.rotation = progress * 300f
                            ic.setTextColor(if (dy >= threshold) accentColor() else colTextMuted())
                        }
                        pullReady = dy >= threshold
                    } else if (dy < 0f) {
                        pullStartY = -1f
                        pullReady = false
                        hidePullIndicator()
                    }
                }
            }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                edgeDragStartX = -1f
                if (pullStartY >= 0f && pullReady && ev.actionMasked == android.view.MotionEvent.ACTION_UP) {
                    pullIconTv?.animate()?.rotationBy(360f)?.setDuration(350)?.start()
                    pullIndicator?.animate()?.translationY(dp(24).toFloat())?.alpha(0f)?.setStartDelay(220)?.setDuration(200)?.withEndAction {
                        pullIndicator?.visibility = View.GONE
                    }?.start()
                    refreshCurrentScreen()
                } else {
                    hidePullIndicator()
                }
                pullStartY = -1f
                pullReady = false
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun hidePullIndicator() {
        val ind = pullIndicator ?: return
        if (ind.visibility != View.VISIBLE) return
        ind.animate().translationY(-dp(64).toFloat()).alpha(0f).setDuration(180).withEndAction {
            ind.visibility = View.GONE
        }.start()
    }

    private fun refreshCurrentScreen() {
        if (prefs.token.isBlank()) return
        Toast.makeText(this, "Actualizando...", Toast.LENGTH_SHORT).show()
        if (currentRepo != null) {
            showRepoDetail()
        } else {
            refreshUserAndRepos()
        }
    }

    private fun toggleDrawer(open: Boolean) {
        drawerOpen = open
        val w = dp(280).toFloat()
        if (open) {
            updateDrawerRepoList()
            drawerScrim.visibility = View.VISIBLE
            drawerPanel.visibility = View.VISIBLE
            drawerScrim.animate().alpha(1f).setDuration(180).start()
            drawerPanel.animate().translationX(0f).setDuration(200).start()
        } else {
            drawerScrim.animate().alpha(0f).setDuration(160).withEndAction {
                drawerScrim.visibility = View.GONE
            }.start()
            drawerPanel.animate().translationX(-w).setDuration(180).withEndAction {
                drawerPanel.visibility = View.GONE
            }.start()
        }
    }

    private fun updateDrawerRepoList() {
        drawerUserTv.text = if (prefs.userLogin.isBlank()) "Sin sesión" else "@${prefs.userLogin}"
        drawerRepoList.removeAllViews()
        if (allRepos.isEmpty()) {
            drawerRepoList.addView(TextView(this).apply {
                text = "No hay repositorios cargados"
                textSize = 12f
                setTextColor(getColor(R.color.text_muted))
                setPadding(dp(4), dp(6), dp(4), dp(6))
            })
            return
        }
        for (repo in allRepos) {
            val tv = TextView(this).apply {
                text = repo.name
                textSize = 13.5f
                val selected = currentRepo?.fullName == repo.fullName
                setTextColor(getColor(if (selected) R.color.accent else R.color.text_primary))
                setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
                setPadding(dp(10), dp(9), dp(10), dp(9))
                if (selected) setBackgroundResource(R.drawable.bg_btn_ghost)
                isSingleLine = true
                setOnClickListener {
                    toggleDrawer(false)
                    openRepo(repo)
                }
            }
            drawerRepoList.addView(tv, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                bottomMargin = dp(2)
            })
        }
    }

    private fun makeTopBar(title: String, rightLabel: String? = null, onRight: (() -> Unit)? = null): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = makeGlassBg(colGlassBar(), 18)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                bottomMargin = dp(12)
            }

            val menuBtn = Button(this@MainActivity).apply {
                text = "☰"
                textSize = 17f
                setTextColor(colTextPrimary())
                background = makeGlassBg(colGhostBg(), 12)
                setPadding(0, 0, 0, 0)
                minHeight = 0
                minWidth = 0
                minimumWidth = 0
                minimumHeight = 0
                setOnClickListener { toggleDrawer(!drawerOpen) }
            }
            addView(menuBtn, LinearLayout.LayoutParams(dp(42), dp(38)))

            val titleTv = TextView(this@MainActivity).apply {
                text = title
                textSize = 16f
                setTypeface(null, Typeface.BOLD)
                setTextColor(getColor(R.color.text_primary))
                setPadding(dp(12), 0, dp(8), 0)
                isSingleLine = true
                layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            }
            addView(titleTv)

            if (rightLabel != null && onRight != null) {
                val rb = makeGhostButton(rightLabel, onRight)
                if (rightLabel.length <= 2) {
                    rb.setPadding(0, 0, 0, 0)
                    addView(rb, LinearLayout.LayoutParams(dp(42), dp(38)))
                } else {
                    addView(rb)
                }
            }
        }
    }

    private fun showLogin() {
        translateFab?.visibility = View.GONE
        contentHost.removeAllViews()
        contentHost.addView(makeTopBar("GitLite", "Tema") {
            prefs.themeMode = ThemeHelper.nextMode(prefs.themeMode)
            recreate()
        })

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_glass_card)
            setPadding(dp(20), dp(22), dp(20), dp(22))
        }

        card.addView(TextView(this).apply {
            text = "Conectar con GitHub"
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
            setTextColor(getColor(R.color.text_primary))
        })
        card.addView(TextView(this).apply {
            text = "Introduce tu Personal Access Token (permisos: repo, workflow). Se guarda solo en este dispositivo."
            textSize = 13f
            setTextColor(getColor(R.color.text_secondary))
            setPadding(0, dp(6), 0, dp(14))
        })

        val openBrowserBtn = makeGhostButton("↗ Generar token en GitHub (navegador)") {
            val url = "https://github.com/settings/tokens/new?scopes=repo,workflow&description=GitLite"
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (_: Exception) {
                Toast.makeText(this, "No se pudo abrir el navegador", Toast.LENGTH_SHORT).show()
            }
        }
        card.addView(openBrowserBtn, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            bottomMargin = dp(12)
        })

        val tokenEt = EditText(this).apply {
            hint = "ghp_xxxxxxxxxxxxxxxxxxxx"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setBackgroundResource(R.drawable.bg_input)
            setTextColor(getColor(R.color.text_primary))
            setHintTextColor(getColor(R.color.text_muted))
            setPadding(dp(14), dp(12), dp(14), dp(12))
            textSize = 14f
        }
        card.addView(tokenEt, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            bottomMargin = dp(14)
        })

        val statusTv = TextView(this).apply {
            textSize = 12.5f
            setTextColor(getColor(R.color.text_muted))
            setPadding(0, dp(8), 0, 0)
        }

        val loginBtn = makePrimaryButton("Validar e iniciar sesión") {
            val tok = tokenEt.text.toString().trim()
            if (tok.isEmpty()) {
                statusTv.text = "Ingresa un token válido."
                return@makePrimaryButton
            }
            statusTv.text = "Validando token..."
            val tempApi = GitHubApi(tok)
            io.execute {
                try {
                    val user = tempApi.getUser()
                    prefs.token = tok
                    prefs.userLogin = user.login
                    prefs.userName = user.name
                    prefs.userAvatar = user.avatarUrl
                    api = tempApi
                    val repos = api.getRepos()
                    runOnUiThread {
                        allRepos = repos
                        updateDrawerRepoList()
                        showReposScreen()
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        statusTv.text = "Error: ${e.message}"
                    }
                }
            }
        }
        card.addView(loginBtn, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        card.addView(statusTv)

        val spacer = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(40)) }
        contentHost.addView(spacer)
        contentHost.addView(card)
    }

    private fun refreshUserAndRepos() {
        contentHost.removeAllViews()
        contentHost.addView(makeTopBar("GitLite", "↻") { refreshUserAndRepos() })
        contentHost.addView(TextView(this).apply {
            text = "Cargando repositorios..."
            textSize = 14f
            setTextColor(getColor(R.color.text_muted))
            setPadding(dp(6), dp(20), dp(6), dp(6))
        })
        io.execute {
            try {
                val user = api.getUser()
                prefs.userLogin = user.login
                prefs.userName = user.name
                prefs.userAvatar = user.avatarUrl
                val repos = api.getRepos()
                runOnUiThread {
                    allRepos = repos
                    reposError = null
                    updateDrawerRepoList()
                    if (currentRepo == null) showReposScreen() else showRepoDetail()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    reposError = e.message ?: e.toString()
                    showReposScreen()
                }
            }
        }
    }

    private fun showReposScreen() {
        translateFab?.visibility = View.GONE
        contentHost.removeAllViews()
        contentHost.addView(makeTopBar("Repositorios", "+") { promptCreateRepo() })

        val searchEt = EditText(this).apply {
            hint = "Buscar repositorio..."
            setText(searchQuery)
            setBackgroundResource(R.drawable.bg_input)
            setTextColor(getColor(R.color.text_primary))
            setHintTextColor(getColor(R.color.text_muted))
            setPadding(dp(14), dp(10), dp(14), dp(10))
            textSize = 14f
            isSingleLine = true
        }
        contentHost.addView(searchEt, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            bottomMargin = dp(10)
        })

        val listContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)
            addView(listContainer)
        }
        contentHost.addView(scroll)

        fun renderList() {
            listContainer.removeAllViews()
            val q = searchQuery.trim().lowercase()
            val filtered = if (q.isEmpty()) allRepos else allRepos.filter {
                it.name.lowercase().contains(q) || it.description.lowercase().contains(q)
            }
            if (filtered.isEmpty()) {
                listContainer.addView(TextView(this).apply {
                    text = if (!reposError.isNullOrBlank()) {
                        "Error al cargar repositorios:\n$reposError"
                    } else if (allRepos.isEmpty()) {
                        "Tu cuenta @${prefs.userLogin} no devolvió repositorios con este token."
                    } else {
                        "Sin resultados."
                    }
                    textSize = 14f
                    setTextColor(getColor(if (!reposError.isNullOrBlank()) R.color.danger else R.color.text_muted))
                    setPadding(dp(8), dp(20), dp(8), dp(8))
                })
                return
            }
            for (repo in filtered) {
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundResource(R.drawable.bg_glass_card)
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    setOnClickListener { openRepo(repo) }
                }

                val headerRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                headerRow.addView(TextView(this).apply {
                    text = repo.name
                    textSize = 15.5f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(getColor(R.color.text_primary))
                    layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
                })
                headerRow.addView(makePill(if (repo.isPrivate) "Privado" else "Público"))
                card.addView(headerRow)

                if (repo.description.isNotBlank()) {
                    card.addView(TextView(this).apply {
                        text = repo.description
                        textSize = 13f
                        setTextColor(getColor(R.color.text_secondary))
                        setPadding(0, dp(4), 0, 0)
                        maxLines = 2
                    })
                }
                card.addView(TextView(this).apply {
                    text = "${repo.defaultBranch} · actualizado ${repo.updatedAt}"
                    textSize = 11.5f
                    setTextColor(getColor(R.color.text_muted))
                    setPadding(0, dp(6), 0, 0)
                })

                listContainer.addView(card, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                    bottomMargin = dp(8)
                })
            }
        }

        searchEt.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString() ?: ""
                renderList()
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        renderList()
    }

    private fun openRepo(repo: Repo) {
        currentRepo = repo
        currentRepoStarred = false
        isTranslated = false
        translatedDesc = null
        translatedReadme = null
        lastRawReadme = ""
        filesExpanded = false
        currentPath = ""
        currentTab = 0
        pickedUri = null
        pickedName = ""
        translateFab?.visibility = View.VISIBLE
        showRepoDetail()
        io.execute {
            try {
                val starred = api.isStarred(repo.owner, repo.name)
                runOnUiThread {
                    if (currentRepo?.fullName == repo.fullName) {
                        currentRepoStarred = starred
                        showRepoDetail()
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun renderRepoCard(repo: Repo): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_glass_card)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setOnClickListener { openRepo(repo) }
        }
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        headerRow.addView(TextView(this).apply {
            text = if (repo.owner == prefs.userLogin) repo.name else repo.fullName
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(getColor(R.color.text_primary))
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            isSingleLine = true
        })
        headerRow.addView(makePill(if (repo.isPrivate) "Privado" else "Público"))
        card.addView(headerRow)

        if (repo.description.isNotBlank()) {
            card.addView(TextView(this).apply {
                text = repo.description
                textSize = 13f
                setTextColor(getColor(R.color.text_secondary))
                setPadding(0, dp(4), 0, 0)
                maxLines = 2
            })
        }
        val starStr = if (repo.stars > 0) "★ ${repo.stars} · " else ""
        card.addView(TextView(this).apply {
            text = "$starStr${repo.defaultBranch} · actualizado ${repo.updatedAt}"
            textSize = 11.5f
            setTextColor(getColor(R.color.text_muted))
            setPadding(0, dp(6), 0, 0)
        })
        return card
    }

    private fun showStarredScreen() {
        translateFab?.visibility = View.GONE
        contentHost.removeAllViews()
        contentHost.addView(makeTopBar("Con estrella", "↻") { showStarredScreen() })
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)
            addView(list)
        }
        list.addView(TextView(this).apply {
            text = "Cargando favoritos..."
            textSize = 13f
            setTextColor(getColor(R.color.text_muted))
            setPadding(dp(6), dp(12), dp(6), dp(12))
        })
        contentHost.addView(scroll)

        io.execute {
            try {
                val repos = api.getStarredRepos()
                starredRepos = repos
                runOnUiThread {
                    list.removeAllViews()
                    if (repos.isEmpty()) {
                        list.addView(TextView(this).apply {
                            text = "No tienes repositorios con estrella todavía."
                            textSize = 13.5f
                            setTextColor(getColor(R.color.text_muted))
                            setPadding(dp(8), dp(20), dp(8), dp(8))
                        })
                        return@runOnUiThread
                    }
                    for (r in repos) {
                        list.addView(renderRepoCard(r), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                            bottomMargin = dp(8)
                        })
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    list.removeAllViews()
                    list.addView(TextView(this).apply {
                        text = "Error: ${e.message}"
                        textSize = 13f
                        setTextColor(getColor(R.color.danger))
                        setPadding(dp(8), dp(16), dp(8), dp(8))
                    })
                }
            }
        }
    }

    private fun showExploreScreen() {
        translateFab?.visibility = View.GONE
        contentHost.removeAllViews()
        contentHost.addView(makeTopBar("Explorar GitHub"))

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                bottomMargin = dp(10)
            }
        }
        val queryEt = EditText(this).apply {
            hint = "Ej: KillMyApps, kotlin, tools..."
            setText(exploreQuery)
            setBackgroundResource(R.drawable.bg_input)
            setTextColor(getColor(R.color.text_primary))
            setHintTextColor(getColor(R.color.text_muted))
            setPadding(dp(14), dp(10), dp(14), dp(10))
            textSize = 14f
            isSingleLine = true
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        fun runSearch() {
            val q = queryEt.text.toString().trim()
            if (q.isEmpty()) return
            exploreQuery = q
            list.removeAllViews()
            list.addView(TextView(this).apply {
                text = "Buscando \"$q\"..."
                textSize = 13f
                setTextColor(getColor(R.color.text_muted))
                setPadding(dp(6), dp(12), dp(6), dp(12))
            })
            io.execute {
                try {
                    val found = api.searchRepos(q)
                    exploreResults = found
                    runOnUiThread {
                        list.removeAllViews()
                        if (found.isEmpty()) {
                            list.addView(TextView(this).apply {
                                text = "Sin resultados para \"$q\"."
                                textSize = 13.5f
                                setTextColor(getColor(R.color.text_muted))
                                setPadding(dp(8), dp(20), dp(8), dp(8))
                            })
                            return@runOnUiThread
                        }
                        for (r in found) {
                            list.addView(renderRepoCard(r), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                                bottomMargin = dp(8)
                            })
                        }
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        list.removeAllViews()
                        list.addView(TextView(this).apply {
                            text = "Error: ${e.message}"
                            textSize = 13f
                            setTextColor(getColor(R.color.danger))
                            setPadding(dp(8), dp(16), dp(8), dp(8))
                        })
                    }
                }
            }
        }

        val searchBtn = makePrimaryButton("Buscar") { runSearch() }
        row.addView(queryEt)
        row.addView(makeSpacer(dp(8)))
        row.addView(searchBtn)
        contentHost.addView(row)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)
            addView(list)
        }
        contentHost.addView(scroll)

        if (exploreResults.isNotEmpty()) {
            for (r in exploreResults) {
                list.addView(renderRepoCard(r), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                    bottomMargin = dp(8)
                })
            }
        } else {
            list.addView(TextView(this).apply {
                text = "Busca cualquier repositorio público en GitHub por nombre o descripción, ordenado por estrellas."
                textSize = 13f
                setTextColor(getColor(R.color.text_muted))
                setPadding(dp(6), dp(12), dp(6), dp(12))
            })
        }
    }

    private fun applyTranslationInPlace() {
        val repo = currentRepo ?: return
        repoDescTv?.text = if (isTranslated && !translatedDesc.isNullOrBlank()) translatedDesc else repo.description.ifBlank { "Sin descripción" }
        readmeTitleTv?.text = if (isTranslated && !translatedReadme.isNullOrBlank()) "README (${langLabel()})" else "README"
        if (lastRawReadme.isNotBlank()) {
            readmeBodyTv?.text = (if (isTranslated && !translatedReadme.isNullOrBlank()) translatedReadme!! else simplifyMarkdown(lastRawReadme)).take(1800)
        }
    }

    private fun toggleTranslateCurrentRepo() {
        val repo = currentRepo ?: return
        if (isTranslated) {
            isTranslated = false
            Toast.makeText(this, "Idioma original", Toast.LENGTH_SHORT).show()
            applyTranslationInPlace()
            return
        }
        val lang = prefs.targetLang
        if (translatedDesc != null || translatedReadme != null) {
            isTranslated = true
            applyTranslationInPlace()
            return
        }
        Toast.makeText(this, "Traduciendo a ${langLabel()}...", Toast.LENGTH_SHORT).show()
        io.execute {
            try {
                val td = if (repo.description.isNotBlank()) api.translateText(repo.description, lang) else ""
                val tr = if (lastRawReadme.isNotBlank()) api.translateText(simplifyMarkdown(lastRawReadme), lang) else null
                runOnUiThread {
                    translatedDesc = td
                    translatedReadme = tr
                    isTranslated = true
                    applyTranslationInPlace()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Error al traducir: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private var showingForks = false

    override fun onBackPressed() {
        if (showingForks) {
            showingForks = false
            showRepoDetail()
            return
        }
        if (currentRepo != null) {
            currentRepo = null
            translateFab?.visibility = View.GONE
            showReposScreen()
        } else {
            super.onBackPressed()
        }
    }

    // Lista de forks del repo; al tocar uno se abre ese repositorio
    private fun showForksScreen(repo: Repo) {
        showingForks = true
        translateFab?.visibility = View.GONE
        contentHost.removeAllViews()
        contentHost.addView(makeTopBar("Forks de ${repo.name}", "‹ Atrás") {
            showingForks = false
            showRepoDetail()
        })
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)
            addView(list)
        }
        contentHost.addView(scroll)
        list.addView(TextView(this).apply {
            text = "Cargando forks..."
            textSize = 13f
            setTextColor(colTextMuted())
            setPadding(dp(4), dp(8), dp(4), dp(8))
        })
        io.execute {
            try {
                val arr = org.json.JSONArray(api.listForksRaw(repo.owner, repo.name))
                val forks = (0 until arr.length()).map { arr.getJSONObject(it) }
                runOnUiThread {
                    list.removeAllViews()
                    if (forks.isEmpty()) {
                        list.addView(TextView(this).apply {
                            text = "Nadie ha hecho fork todavía."
                            textSize = 13f
                            setTextColor(colTextMuted())
                            setPadding(dp(4), dp(8), dp(4), dp(8))
                        })
                    }
                    for (f in forks) {
                        val forkOwner = f.optJSONObject("owner")?.optString("login") ?: continue
                        val forkName = f.optString("name")
                        val card = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL
                            background = makeGlassBg(colGlassCard(), 14)
                            setPadding(dp(14), dp(12), dp(14), dp(12))
                            setOnClickListener {
                                showingForks = false
                                currentRepo = Repo(
                                    forkOwner, forkName, f.optString("full_name"),
                                    f.optString("description"), f.optString("default_branch", "main"),
                                    f.optBoolean("private"), f.optString("updated_at"), f.optInt("stargazers_count")
                                )
                                currentTab = 0
                                showRepoDetail()
                            }
                        }
                        card.addView(TextView(this).apply {
                            text = f.optString("full_name")
                            textSize = 15f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(colTextPrimary())
                        })
                        val desc = f.optString("description")
                        if (desc.isNotBlank() && desc != "null") card.addView(TextView(this).apply {
                            text = desc
                            textSize = 12.5f
                            setTextColor(colTextSecondary())
                            setPadding(0, dp(4), 0, 0)
                        })
                        card.addView(TextView(this).apply {
                            text = "★ ${f.optInt("stargazers_count")}   ⑂ ${f.optInt("forks_count")}"
                            textSize = 12f
                            setTextColor(colTextMuted())
                            setPadding(0, dp(6), 0, 0)
                        })
                        list.addView(card, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(8) })
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun toggleStar(repo: Repo) {
        val next = !currentRepoStarred
        io.execute {
            try {
                api.setStarred(repo.owner, repo.name, next)
                runOnUiThread {
                    currentRepoStarred = next
                    showRepoDetail()
                }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun makeChip(label: String, onClick: () -> Unit) = makeGhostButton(label, onClick).apply {
        textSize = 12f
        minHeight = 0
        minimumHeight = 0
        setPadding(dp(10), 0, dp(10), 0)
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, dp(34)).apply { rightMargin = dp(6) }
    }

    // Barra superior del repo: ‹, avatar, owner / nombre, url, rama, ⋮ y compartir
    private fun buildRepoTopBar(repo: Repo): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(10) }

            addView(makeGhostButton("‹") {
                currentRepo = null
                translateFab?.visibility = View.GONE
                showReposScreen()
            }.apply { textSize = 22f; minHeight = 0; minimumHeight = 0; setPadding(0, 0, 0, 0) },
                LinearLayout.LayoutParams(dp(42), dp(42)))

            addView(android.widget.ImageView(this@MainActivity).apply {
                scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
                outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                clipToOutline = true
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(accentColor())
                }
                io.execute {
                    try {
                        val conn = java.net.URL("https://github.com/${repo.owner}.png").openConnection() as java.net.HttpURLConnection
                        conn.instanceFollowRedirects = true
                        conn.connectTimeout = 8000
                        conn.readTimeout = 10000
                        val bytes = conn.inputStream.use { it.readBytes() }
                        val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        if (bmp != null) runOnUiThread { setImageBitmap(bmp) }
                    } catch (e: Exception) { }
                }
            }, LinearLayout.LayoutParams(dp(38), dp(38)).apply { leftMargin = dp(6) })

            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), 0, dp(6), 0)
                addView(TextView(this@MainActivity).apply {
                    text = "${repo.owner} / ${repo.name}"
                    textSize = 15f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(colTextPrimary())
                    isSingleLine = true
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
                addView(TextView(this@MainActivity).apply {
                    text = "github.com/${repo.owner}/${repo.name}"
                    textSize = 11f
                    setTextColor(colTextMuted())
                    isSingleLine = true
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))

            addView(makeGhostButton("⋮") { openRepoSettings(repo) }.apply {
                minHeight = 0; minimumHeight = 0; setPadding(0, 0, 0, 0)
            }, LinearLayout.LayoutParams(dp(38), dp(42)))

            addView(android.widget.ImageButton(this@MainActivity).apply {
                setImageResource(R.drawable.ic_share)
                setColorFilter(colTextPrimary())
                background = makeGlassBg(colGhostBg(), 12)
                scaleType = android.widget.ImageView.ScaleType.CENTER
                setOnClickListener {
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, "https://github.com/${repo.fullName}")
                    }, "Compartir"))
                }
            }, LinearLayout.LayoutParams(dp(38), dp(42)))
        }
    }

    private fun showRepoDetail() {
        val repo = currentRepo ?: return showReposScreen()
        translateFab?.visibility = View.VISIBLE
        contentHost.removeAllViews()
        contentHost.addView(buildRepoTopBar(repo))

        // Scrollable body: description card + tabs + content scroll together like GitHub web
        val pageScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)
        }
        val pageCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(24))
        }
        pageScroll.addView(pageCol)
        contentHost.addView(pageScroll)

        // Cabecera del repo (estilo Gemini): título, pills, descripción, chips
        val infoCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = makeGlassBg(colGlassCard(), 18)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(10) }
        }
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(TextView(this).apply {
            text = "${repo.owner} / ${repo.name}"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(colTextPrimary())
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        })
        titleRow.addView(makePill(if (repo.isPrivate) "Privado" else "Público"))
        titleRow.addView(makeSpacer(dp(6)))
        titleRow.addView(makePill(repo.defaultBranch))
        infoCard.addView(titleRow)

        repoDescTv = TextView(this).apply {
            text = if (isTranslated && !translatedDesc.isNullOrBlank()) translatedDesc else repo.description.ifBlank { "Sin descripción" }
            textSize = 14f
            setLineSpacing(dp(3).toFloat(), 1f)
            setTextColor(colTextSecondary())
            maxLines = 3
            ellipsize = android.text.TextUtils.TruncateAt.END
            setOnClickListener {
                maxLines = if (maxLines == 3) Int.MAX_VALUE else 3
                ellipsize = if (maxLines == 3) android.text.TextUtils.TruncateAt.END else null
            }
        }
        infoCard.addView(repoDescTv, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })

        val aboutBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        infoCard.addView(aboutBox)
        loadAbout(repo, aboutBox)

        val chips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, 0)
        }
        val info = repoInfo[repo.fullName]
        chips.addView(makeChip((if (currentRepoStarred) "★ " else "☆ ") + "${repo.stars} Star") { toggleStar(repo) })
        chips.addView(makeChip("👁 ${info?.optInt("subscribers_count") ?: 0} Watching") {})
        chips.addView(makeChip("⑂ ${info?.optInt("forks_count") ?: 0} Forks") { showForksScreen(repo) })
        if (repo.owner == prefs.userLogin) {
            chips.addView(makeSpacer(dp(6)))
            chips.addView(makeChip("✎ Editar") { promptEditDescription(repo) })
        }
        infoCard.addView(chips)
        pageCol.addView(infoCard)

        // Tabs: Archivos | Releases | Actions (| Subir solo si es propio)
        val isOwner = repo.owner == prefs.userLogin
        val labels = if (isOwner) listOf("Archivos", "Releases", "Actions", "Subir") else listOf("Archivos", "Releases", "Actions")
        if (!isOwner && currentTab == 3) currentTab = 0
        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                bottomMargin = dp(10)
            }
        }
        labels.forEachIndexed { idx, label ->
            val btn = makeGhostButton(label) {
                currentTab = idx
                showRepoDetail()
            }
            if (currentTab == idx) {
                btn.background = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor((accentColor() and 0x00FFFFFF) or 0x2E000000)
                }
                btn.setTextColor(accentColor())
            }
            btn.textSize = 12f
            val iconRes = when (label) {
                "Archivos" -> R.drawable.ic_tab_folder
                "Releases" -> R.drawable.ic_tab_tag
                "Actions" -> R.drawable.ic_tab_bolt
                else -> R.drawable.ic_tab_upload
            }
            val icon = getDrawable(iconRes)!!.mutate()
            icon.setTint(if (currentTab == idx) accentColor() else colTextSecondary())
            btn.setCompoundDrawablesWithIntrinsicBounds(null, icon, null, null)
            btn.compoundDrawablePadding = dp(2)
            btn.gravity = Gravity.CENTER
            tabRow.addView(btn, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply {
                if (idx < labels.lastIndex) rightMargin = dp(5)
            })
        }
        pageCol.addView(tabRow)

        val tabHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        }
        pageCol.addView(tabHost)

        when (currentTab) {
            0 -> loadFilesTab(repo, tabHost)
            1 -> loadReleasesTab(repo, tabHost)
            2 -> loadActionsTab(repo, tabHost)
            else -> loadUploadTab(repo, tabHost)
        }
    }

    private fun openRepoSettings(repo: Repo) {
        val options = mutableListOf<Pair<String, () -> Unit>>()
        options += "Abrir en GitHub" to {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/${repo.fullName}")))
        }
        if (repo.owner == prefs.userLogin) {
            options += (if (repo.isPrivate) "Hacer público" else "Hacer privado") to { changeVisibility(repo, !repo.isPrivate) }
            options += "Renombrar" to { promptRenameRepo(repo) }
            options += "Cambiar rama por defecto" to { promptDefaultBranch(repo) }
            options += "Eliminar repositorio" to { confirmDeleteRepo(repo) }
        }
        AlertDialog.Builder(this)
            .setTitle(repo.name)
            .setItems(options.map { it.first }.toTypedArray()) { _, which -> options[which].second() }
            .show()
    }

    private fun changeVisibility(repo: Repo, makePrivate: Boolean) {
        io.execute {
            try {
                api.updateRepo(repo.owner, repo.name, repo.description, makePrivate)
                runOnUiThread {
                    currentRepo = repo.copy(isPrivate = makePrivate)
                    Toast.makeText(this, if (makePrivate) "Ahora es privado" else "Ahora es público", Toast.LENGTH_SHORT).show()
                    showRepoDetail()
                }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun promptRenameRepo(repo: Repo) {
        val input = EditText(this).apply {
            setText(repo.name)
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle("Renombrar repositorio")
            .setView(input)
            .setPositiveButton("Guardar") { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isBlank() || newName == repo.name) return@setPositiveButton
                io.execute {
                    try {
                        api.renameRepo(repo.owner, repo.name, newName)
                        runOnUiThread {
                            stopWatch()
                            currentRepo = repo.copy(name = newName, fullName = "${repo.owner}/$newName")
                            Toast.makeText(this, "Renombrado a $newName", Toast.LENGTH_SHORT).show()
                            showRepoDetail()
                        }
                    } catch (e: Exception) {
                        runOnUiThread { Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show() }
                    }
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun promptDefaultBranch(repo: Repo) {
        val input = EditText(this).apply {
            setText(repo.defaultBranch)
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle("Rama por defecto")
            .setView(input)
            .setPositiveButton("Guardar") { _, _ ->
                val branch = input.text.toString().trim()
                if (branch.isBlank() || branch == repo.defaultBranch) return@setPositiveButton
                io.execute {
                    try {
                        api.setDefaultBranch(repo.owner, repo.name, branch)
                        runOnUiThread {
                            currentRepo = repo.copy(defaultBranch = branch)
                            Toast.makeText(this, "Rama por defecto: $branch", Toast.LENGTH_SHORT).show()
                            showRepoDetail()
                        }
                    } catch (e: Exception) {
                        runOnUiThread { Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show() }
                    }
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun promptCreateRepo() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(4))
        }
        val nameEt = EditText(this).apply {
            hint = "Nombre del repositorio"
            isSingleLine = true
        }
        val descEt = EditText(this).apply {
            hint = "Descripción (opcional)"
        }
        val privateCb = android.widget.CheckBox(this).apply {
            text = "Repositorio privado"
            isChecked = true
        }
        val readmeCb = android.widget.CheckBox(this).apply {
            text = "Crear README.md inicial"
            isChecked = true
        }
        box.addView(nameEt)
        box.addView(descEt)
        box.addView(privateCb)
        box.addView(readmeCb)

        AlertDialog.Builder(this)
            .setTitle("Nuevo repositorio")
            .setView(box)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Crear") { _, _ ->
                val name = nameEt.text.toString().trim()
                if (name.isEmpty()) {
                    Toast.makeText(this, "Ingresa un nombre", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                Toast.makeText(this, "Creando $name...", Toast.LENGTH_SHORT).show()
                io.execute {
                    try {
                        val created = api.createRepo(name, descEt.text.toString(), privateCb.isChecked, readmeCb.isChecked)
                        allRepos = listOf(created) + allRepos
                        runOnUiThread {
                            updateDrawerRepoList()
                            Toast.makeText(this, "Creado: ${created.name}", Toast.LENGTH_SHORT).show()
                            openRepo(created)
                        }
                    } catch (e: Exception) {
                        runOnUiThread {
                            Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            .show()
    }

    private fun promptEditDescription(repo: Repo) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(4))
        }
        val input = EditText(this).apply {
            setText(repo.description)
            hint = "Descripción del repositorio"
        }
        val privateCb = android.widget.CheckBox(this).apply {
            text = "Repositorio privado"
            isChecked = repo.isPrivate
        }
        box.addView(input)
        box.addView(privateCb)

        AlertDialog.Builder(this)
            .setTitle("Configurar ${repo.name}")
            .setView(box)
            .setNeutralButton("Eliminar repo") { _, _ -> confirmDeleteRepo(repo) }
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Guardar") { _, _ ->
                val newDesc = input.text.toString().trim()
                val newPriv = privateCb.isChecked
                io.execute {
                    try {
                        api.updateRepo(repo.owner, repo.name, newDesc, newPriv)
                        val updated = repo.copy(description = newDesc, isPrivate = newPriv)
                        allRepos = allRepos.map { if (it.fullName == repo.fullName) updated else it }
                        currentRepo = updated
                        runOnUiThread {
                            Toast.makeText(this, "Repositorio actualizado", Toast.LENGTH_SHORT).show()
                            showRepoDetail()
                        }
                    } catch (e: Exception) {
                        runOnUiThread {
                            Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            .show()
    }

    private fun confirmDeleteRepo(repo: Repo) {
        AlertDialog.Builder(this)
            .setTitle("Eliminar ${repo.name}")
            .setMessage("Esta acción no se puede deshacer.\n(Requiere permiso 'delete_repo' en tu token de GitHub).")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Eliminar") { _, _ ->
                io.execute {
                    try {
                        api.deleteRepo(repo.owner, repo.name)
                        allRepos = allRepos.filter { it.fullName != repo.fullName }
                        runOnUiThread {
                            currentRepo = null
                            translateFab?.visibility = View.GONE
                            updateDrawerRepoList()
                            Toast.makeText(this, "Repositorio eliminado", Toast.LENGTH_SHORT).show()
                            showReposScreen()
                        }
                    } catch (e: Exception) {
                        runOnUiThread {
                            Toast.makeText(this, "Error al eliminar: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            .show()
    }

    private fun loadFilesTab(repo: Repo, host: LinearLayout) {
        val navRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), 0, dp(2), dp(8))
        }
        if (currentPath.isNotEmpty()) {
            navRow.addView(makeGhostButton("‹ Subir") {
                currentPath = if (currentPath.contains('/')) currentPath.substringBeforeLast('/') else ""
                loadFilesTab(repo, host)
            })
            navRow.addView(makeSpacer(dp(8)))
        }
        navRow.addView(TextView(this).apply {
            text = "/$currentPath"
            textSize = 12.5f
            setTextColor(getColor(R.color.text_muted))
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            isSingleLine = true
        })
        host.removeAllViews()
        host.addView(navRow)

        val statusTv = TextView(this).apply {
            text = "Cargando archivos..."
            textSize = 13f
            setTextColor(getColor(R.color.text_muted))
            setPadding(dp(4), dp(8), dp(4), dp(8))
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)
            addView(list)
        }
        list.addView(statusTv)
        host.addView(scroll)

        io.execute {
            try {
                val items = api.listContents(repo.owner, repo.name, currentPath, repo.defaultBranch)
                runOnUiThread {
                    list.removeAllViews()
                    if (items.isEmpty()) {
                        list.addView(TextView(this).apply {
                            text = "Carpeta vacía."
                            textSize = 13f
                            setTextColor(getColor(R.color.text_muted))
                            setPadding(dp(6), dp(12), dp(6), dp(12))
                        })
                        return@runOnUiThread
                    }
                    val rowsContainer = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        visibility = if (currentPath.isNotEmpty() || filesExpanded) View.VISIBLE else View.GONE
                    }
                    if (currentPath.isEmpty()) {
                        lateinit var toggleBtn: Button
                        toggleBtn = makeGhostButton(
                            (if (filesExpanded) "▾  " else "▸  ") + "Archivos (${items.size})"
                        ) {
                            filesExpanded = !filesExpanded
                            rowsContainer.visibility = if (filesExpanded) View.VISIBLE else View.GONE
                            toggleBtn.text = (if (filesExpanded) "▾  " else "▸  ") + "Archivos (${items.size})"
                        }
                        toggleBtn.gravity = Gravity.START or Gravity.CENTER_VERTICAL
                        list.addView(toggleBtn, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                            bottomMargin = dp(6)
                        })
                    }
                    list.addView(rowsContainer)
                    for (item in items) {
                        val row = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            background = makeGlassBg(colGlassCard(), 14)
                            setPadding(dp(12), dp(11), dp(12), dp(11))
                            setOnClickListener {
                                if (item.type == "dir") {
                                    currentPath = item.path
                                    loadFilesTab(repo, host)
                                } else {
                                    val intent = Intent(this@MainActivity, EditorActivity::class.java).apply {
                                        putExtra("owner", repo.owner)
                                        putExtra("repo", repo.name)
                                        putExtra("path", item.path)
                                        putExtra("branch", repo.defaultBranch)
                                        putExtra("sha", item.sha)
                                    }
                                    startActivityForResult(intent, REQ_EDIT_FILE)
                                }
                            }
                        }
                        row.addView(TextView(this).apply {
                            text = if (item.type == "dir") "📁" else "📄"
                            textSize = 15f
                            setPadding(0, 0, dp(10), 0)
                        })
                        row.addView(TextView(this).apply {
                            text = item.name
                            textSize = 14f
                            setTextColor(colTextPrimary())
                            setTypeface(null, if (item.type == "dir") Typeface.BOLD else Typeface.NORMAL)
                            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
                            isSingleLine = true
                        })
                        if (item.type == "file") {
                            row.addView(TextView(this).apply {
                                text = formatSize(item.size)
                                textSize = 11.5f
                                setTextColor(colTextMuted())
                            })
                        }
                        if (item.type == "file") {
                            val more = makeGhostButton("⋯") {}
                            more.setOnClickListener { v ->
                                android.widget.PopupMenu(this, v).apply {
                                    menu.add("Borrar archivo")
                                    setOnMenuItemClickListener {
                                        AlertDialog.Builder(this@MainActivity)
                                            .setTitle("Borrar ${item.name}")
                                            .setMessage("Se eliminará del repositorio (rama ${repo.defaultBranch}). ¿Seguro?")
                                            .setPositiveButton("Borrar") { _, _ ->
                                                io.execute {
                                                    try {
                                                        api.deleteFile(repo.owner, repo.name, item.path, repo.defaultBranch, item.sha)
                                                        runOnUiThread {
                                                            Toast.makeText(this@MainActivity, "Archivo borrado", Toast.LENGTH_SHORT).show()
                                                            loadFilesTab(repo, host)
                                                        }
                                                    } catch (e: Exception) {
                                                        runOnUiThread { Toast.makeText(this@MainActivity, "Error: ${e.message}", Toast.LENGTH_LONG).show() }
                                                    }
                                                }
                                            }
                                            .setNegativeButton("Cancelar", null)
                                            .show()
                                        true
                                    }
                                }.show()
                            }
                            row.addView(makeSpacer(dp(6)))
                            row.addView(more)
                        }
                        rowsContainer.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                            bottomMargin = dp(6)
                        })
                    }

                    // GitHub web-style overview cards below root file list
                    if (currentPath.isEmpty()) {
                        val overviewContainer = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL
                            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                                topMargin = dp(8)
                            }
                        }
                        list.addView(overviewContainer)
                        loadRepoOverviewCards(repo, overviewContainer)
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    statusTv.text = "Error: ${e.message}"
                }
            }
        }
    }

    private fun loadRepoOverviewCards(repo: Repo, container: LinearLayout) {
        io.execute {
            val readme = try { api.getReadme(repo.owner, repo.name) } catch (_: Exception) { "" }
            lastRawReadme = readme
            val langs = try { api.getLanguages(repo.owner, repo.name) } catch (_: Exception) { emptyList() }
            val latestRel = try { api.listReleases(repo.owner, repo.name).firstOrNull() } catch (_: Exception) { null }
            runOnUiThread {
                if (currentRepo?.fullName != repo.fullName || currentPath.isNotEmpty()) return@runOnUiThread

                // README card
                if (readme.isNotBlank()) {
                    var readmeExpanded = true
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        background = makeGlassBg(colGlassCard(), 16)
                        setPadding(dp(14), dp(12), dp(14), dp(12))
                    }
                    readmeTitleTv = TextView(this).apply {
                        text = (if (isTranslated && !translatedReadme.isNullOrBlank()) "README (${langLabel()})" else "README").let { "▾ $it" }
                        textSize = 11.5f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(accentColor())
                    }
                    card.addView(readmeTitleTv)
                    readmeBodyTv = TextView(this).apply {
                        text = (if (isTranslated && !translatedReadme.isNullOrBlank()) translatedReadme!! else simplifyMarkdown(readme)).take(1800)
                        textSize = 13f
                        setLineSpacing(dp(2).toFloat(), 1f)
                        setTextColor(colTextSecondary())
                        setPadding(0, dp(8), 0, 0)
                        visibility = View.VISIBLE
                    }
                    card.addView(readmeBodyTv)
                    card.setOnClickListener {
                        readmeExpanded = !readmeExpanded
                        readmeBodyTv?.visibility = if (readmeExpanded) View.VISIBLE else View.GONE
                        val label = if (isTranslated && !translatedReadme.isNullOrBlank()) "README (${langLabel()})" else "README"
                        readmeTitleTv?.text = if (readmeExpanded) "▾ $label" else "▸ $label"
                    }
                    container.addView(card, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                        bottomMargin = dp(8)
                    })
                }

                // Latest Release card
                if (latestRel != null) {
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setBackgroundResource(R.drawable.bg_glass_card)
                        setPadding(dp(14), dp(12), dp(14), dp(12))
                        setOnClickListener {
                            currentTab = 1
                            showRepoDetail()
                        }
                    }
                    val head = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    head.addView(TextView(this).apply {
                        text = "Releases"
                        textSize = 14f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(getColor(R.color.text_primary))
                        layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
                    })
                    head.addView(makePill("Latest"))
                    card.addView(head)
                    card.addView(TextView(this).apply {
                        text = "${latestRel.name} · ${latestRel.publishedAt}"
                        textSize = 12.5f
                        setTextColor(getColor(R.color.text_secondary))
                        setPadding(0, dp(4), 0, 0)
                    })
                    container.addView(card, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                        bottomMargin = dp(8)
                    })
                }

                // Languages card with proportion bar
                if (langs.isNotEmpty()) {
                    val total = langs.sumOf { it.second }.coerceAtLeast(1L).toDouble()
                    val colors = listOf(0xFF3B82F6.toInt(), 0xFFF59E0B.toInt(), 0xFF22C55E.toInt(), 0xFFA855F7.toInt(), 0xFF94A3B8.toInt())
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setBackgroundResource(R.drawable.bg_glass_card)
                        setPadding(dp(14), dp(12), dp(14), dp(12))
                    }
                    card.addView(TextView(this).apply {
                        text = "Languages"
                        textSize = 14f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(getColor(R.color.text_primary))
                        setPadding(0, 0, 0, dp(8))
                    })
                    val bar = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(8)).apply {
                            bottomMargin = dp(8)
                        }
                    }
                    langs.take(5).forEachIndexed { idx, (_, bytes) ->
                        val seg = View(this).apply {
                            setBackgroundColor(colors[idx % colors.size])
                            layoutParams = LinearLayout.LayoutParams(0, MATCH_PARENT, (bytes / total).toFloat().coerceAtLeast(0.02f))
                        }
                        bar.addView(seg)
                    }
                    card.addView(bar)
                    val summary = langs.take(4).joinToString("  ·  ") { (name, bytes) ->
                        val pct = (bytes * 100.0) / total
                        String.format("%s %.1f%%", name, pct)
                    }
                    card.addView(TextView(this).apply {
                        text = summary
                        textSize = 12f
                        setTextColor(getColor(R.color.text_secondary))
                    })
                    container.addView(card, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                        bottomMargin = dp(12)
                    })
                }
            }
        }
    }

    private fun simplifyMarkdown(md: String): String {
        return md
            .replace(Regex("!\\[[^]]*]\\([^)]*\\)"), "")
            .replace(Regex("\\[([^]]+)]\\([^)]*\\)"), "$1")
            .replace(Regex("(?m)^#{1,6}\\s*"), "• ")
            .replace("**", "")
            .replace("__", "")
            .replace(Regex("(?m)^\\s*[-*]\\s+"), "· ")
            .replace(Regex("<[^>]+>"), "")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    private val mediaImgRx = Regex("\\.(png|jpe?g|gif|webp)(\\?|$)", RegexOption.IGNORE_CASE)
    private val mediaVidRx = Regex("\\.(mp4|webm|mov|3gp)(\\?|$)", RegexOption.IGNORE_CASE)
    private val mdLinkRx = Regex("(!?)\\[([^\\]]*)\\]\\((https?://[^)\\s]+)\\)")

    private fun isMediaLink(m: MatchResult): Boolean {
        val url = m.groupValues[3]
        return m.groupValues[1] == "!" || m.groupValues[2].startsWith("▶") ||
            mediaImgRx.containsMatchIn(url) || mediaVidRx.containsMatchIn(url)
    }

    // github.com/.../blob/rama/ruta?raw=true -> URL directa de imagen
    private fun toDirectImageUrl(url: String): String {
        if (url.startsWith("https://github.com/") && url.contains("/blob/")) {
            return url.replace("https://github.com/", "https://raw.githubusercontent.com/")
                .replace("/blob/", "/").replace("?raw=true", "")
        }
        return url
    }

    // Muestra el texto de la release y debajo sus imágenes y botones de video, como en GitHub
    private fun addReleaseBody(card: LinearLayout, body: String) {
        val media = mdLinkRx.findAll(body).filter { isMediaLink(it) }.toList()
        var text = body
        for (m in media) text = text.replace(m.value, "")
        text = text.replace(Regex("\\n{3,}"), "\n\n").trim()
        if (text.isNotEmpty()) card.addView(TextView(this).apply {
            this.text = text.take(600)
            textSize = 12.5f
            setTextColor(colTextSecondary())
            setPadding(0, dp(6), 0, dp(6))
        })
        for (m in media) {
            val url = m.groupValues[3]
            val isVideo = m.groupValues[2].startsWith("▶") || mediaVidRx.containsMatchIn(url)
            val lp = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) }
            if (isVideo) {
                card.addView(makeGhostButton("▶ Ver video") {
                    startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)))
                }, lp)
            } else {
                val iv = android.widget.ImageView(this).apply {
                    adjustViewBounds = true
                    scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                    setBackgroundColor(colGlassCard())
                }
                card.addView(iv, lp)
                io.execute {
                    try {
                        val conn = java.net.URL(toDirectImageUrl(url)).openConnection() as java.net.HttpURLConnection
                        conn.instanceFollowRedirects = true
                        conn.connectTimeout = 10000
                        conn.readTimeout = 15000
                        val bytes = conn.inputStream.use { it.readBytes() }
                        val bmp = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        runOnUiThread { if (bmp != null) iv.setImageBitmap(bmp) else iv.visibility = View.GONE }
                    } catch (e: Exception) {
                        runOnUiThread { iv.visibility = View.GONE }
                    }
                }
            }
        }
    }

    private fun loadReleasesTab(repo: Repo, host: LinearLayout) {
        host.removeAllViews()
        val isOwner = repo.owner == prefs.userLogin
        if (isOwner) {
            val newBtn = makePrimaryButton("+ Nueva release") { promptReleaseDialog(repo, null, host) }
            host.addView(newBtn, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                bottomMargin = dp(10)
            })
        }
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)
            addView(list)
        }
        list.addView(TextView(this).apply {
            text = "Cargando releases..."
            textSize = 13f
            setTextColor(colTextMuted())
            setPadding(dp(4), dp(8), dp(4), dp(8))
        })
        host.addView(scroll)

        io.execute {
            try {
                val releases = api.listReleases(repo.owner, repo.name)
                runOnUiThread {
                    list.removeAllViews()
                    if (releases.isEmpty()) {
                        list.addView(TextView(this).apply {
                            text = "Este repositorio no tiene releases publicados."
                            textSize = 13f
                            setTextColor(colTextMuted())
                            setPadding(dp(6), dp(12), dp(6), dp(12))
                        })
                        return@runOnUiThread
                    }
                    for (rel in releases) {
                        val card = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL
                            background = makeGlassBg(colGlassCard(), 16)
                            setPadding(dp(12), dp(11), dp(12), dp(11))
                        }
                        val head = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                        }
                        head.addView(TextView(this).apply {
                            text = rel.name
                            textSize = 14.5f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(colTextPrimary())
                            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
                            isSingleLine = true
                        })
                        head.addView(makePill(rel.tagName))
                        if (isOwner) {
                            head.addView(makeSpacer(dp(6)))
                            head.addView(makeEditIconButton { promptReleaseDialog(repo, rel, host) })
                        }
                        card.addView(head)

                        card.addView(TextView(this).apply {
                            text = "${if (rel.isPrerelease) "Pre-release · " else ""}${rel.publishedAt}"
                            textSize = 11.5f
                            setTextColor(colTextMuted())
                            setPadding(0, dp(3), 0, 0)
                        })

                        if (rel.body.isNotBlank()) addReleaseBody(card, rel.body)

                        if (rel.assets.isNotEmpty()) {
                            for (asset in rel.assets) {
                                val aRow = LinearLayout(this).apply {
                                    orientation = LinearLayout.HORIZONTAL
                                    gravity = Gravity.CENTER_VERTICAL
                                }
                                val btn = makePrimaryButton("↓ ${asset.name} (${formatSize(asset.size)})") {
                                    downloadReleaseAsset(repo, asset)
                                }
                                btn.textSize = 12f
                                aRow.addView(btn, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                                if (isOwner) {
                                    aRow.addView(makeSpacer(dp(6)))
                                    val delBtn = makeGhostButton("✕") {
                                        AlertDialog.Builder(this)
                                            .setTitle("Eliminar archivo")
                                            .setMessage("¿Eliminar ${asset.name}?")
                                            .setNegativeButton("Cancelar", null)
                                            .setPositiveButton("Eliminar") { _, _ ->
                                                io.execute {
                                                    try {
                                                        api.deleteReleaseAsset(repo.owner, repo.name, asset.id)
                                                        runOnUiThread {
                                                            Toast.makeText(this, "Archivo eliminado", Toast.LENGTH_SHORT).show()
                                                            loadReleasesTab(repo, host)
                                                        }
                                                    } catch (e: Exception) {
                                                        runOnUiThread {
                                                            Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                                                        }
                                                    }
                                                }
                                            }
                                            .show()
                                    }.apply {
                                        setTextColor(getColor(R.color.danger))
                                        setPadding(0, 0, 0, 0)
                                        minimumWidth = 0
                                        minimumHeight = 0
                                    }
                                    aRow.addView(delBtn, LinearLayout.LayoutParams(dp(38), dp(36)))
                                }
                                card.addView(aRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                                    topMargin = dp(6)
                                })
                            }
                        }

                        if (isOwner) {
                            val attachBtn = makeGhostButton("+ Subir archivo (APK, ZIP, imagen, video...)") {
                                pendingReleaseId = rel.id
                                pendingReleaseHost = host
                                val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                                    addCategory(Intent.CATEGORY_OPENABLE)
                                    type = "*/*"
                                }
                                startActivityForResult(Intent.createChooser(intent, "Elegir archivo"), REQ_PICK_ASSET)
                            }
                            attachBtn.textSize = 12f
                            card.addView(attachBtn, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                                topMargin = dp(8)
                            })
                        }
                        list.addView(card, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                            bottomMargin = dp(8)
                        })
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    list.removeAllViews()
                    list.addView(TextView(this).apply {
                        text = "Error: ${e.message}"
                        textSize = 13f
                        setTextColor(getColor(R.color.danger))
                    })
                }
            }
        }
    }

    private fun promptReleaseDialog(repo: Repo, existing: Release?, host: LinearLayout) {
        newRelAssetUri = null
        newRelAssetName = ""
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(4))
        }
        val tagEt = EditText(this).apply {
            hint = "Tag (ej: v1.0.0)"
            setText(existing?.tagName ?: "")
            isSingleLine = true
        }
        val nameEt = EditText(this).apply {
            hint = "Título de la release"
            setText(existing?.name ?: "")
            isSingleLine = true
        }
        val bodyEt = EditText(this).apply {
            hint = "Descripción / notas de la versión"
            setText(existing?.body ?: "")
            minLines = 3
            gravity = Gravity.TOP or Gravity.START
        }
        val preCb = android.widget.CheckBox(this).apply {
            text = "Pre-release"
            isChecked = existing?.isPrerelease ?: false
        }
        box.addView(tagEt)
        box.addView(nameEt)
        box.addView(bodyEt)
        box.addView(makeGhostButton("+ Imagen/video en la descripción") {
            mediaBodyEt = bodyEt
            mediaRepo = repo
            val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "video/*"))
            }
            startActivityForResult(Intent.createChooser(intent, "Elegir imagen o video"), REQ_PICK_MEDIA)
        })
        box.addView(preCb)

        if (existing == null) {
            val pickBtn = makeGhostButton("+ Adjuntar archivo (APK, ZIP, imagen...)") {
                val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }
                startActivityForResult(Intent.createChooser(intent, "Elegir archivo"), REQ_PICK_NEW_REL_ASSET)
            }
            newRelAssetInfoTv = TextView(this).apply {
                text = "Sin archivo adjunto"
                textSize = 12f
                setTextColor(colTextMuted())
                setPadding(dp(4), dp(4), dp(4), dp(2))
            }
            box.addView(pickBtn, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                topMargin = dp(8)
            })
            box.addView(newRelAssetInfoTv)
        }

        val builder = AlertDialog.Builder(this)
            .setTitle(if (existing == null) "Nueva release" else "Editar release")
            .setView(ScrollView(this).apply { addView(box) })
            .setNegativeButton("Cancelar", null)
            .setPositiveButton(if (existing == null) "Crear" else "Guardar") { _, _ ->
                val tag = tagEt.text.toString().trim()
                if (tag.isEmpty()) {
                    Toast.makeText(this, "Ingresa un tag", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val name = nameEt.text.toString().trim()
                val body = bodyEt.text.toString()
                val pre = preCb.isChecked
                val attachUri = newRelAssetUri
                val attachName = newRelAssetName
                Toast.makeText(this, if (existing == null) "Creando release..." else "Guardando...", Toast.LENGTH_SHORT).show()
                io.execute {
                    try {
                        if (existing == null) {
                            val created = api.createRelease(repo.owner, repo.name, tag, name, body, pre)
                            if (attachUri != null) {
                                val bytes = contentResolver.openInputStream(attachUri)?.use { it.readBytes() }
                                if (bytes != null) {
                                    val mime = contentResolver.getType(attachUri) ?: "application/octet-stream"
                                    api.uploadReleaseAsset(repo.owner, repo.name, created.id, attachName, mime, bytes)
                                }
                            }
                        } else {
                            api.updateRelease(repo.owner, repo.name, existing.id, tag, name, body, pre)
                        }
                        runOnUiThread {
                            Toast.makeText(this, if (existing == null) "Release creada" else "Release actualizada", Toast.LENGTH_SHORT).show()
                            loadReleasesTab(repo, host)
                        }
                    } catch (e: Exception) {
                        runOnUiThread {
                            Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        if (existing != null) {
            builder.setNeutralButton("Eliminar") { _, _ ->
                AlertDialog.Builder(this)
                    .setTitle("Eliminar ${existing.name}")
                    .setMessage("¿Seguro que quieres eliminar esta release?")
                    .setNegativeButton("Cancelar", null)
                    .setPositiveButton("Eliminar") { _, _ ->
                        io.execute {
                            try {
                                api.deleteRelease(repo.owner, repo.name, existing.id)
                                runOnUiThread {
                                    Toast.makeText(this, "Release eliminada", Toast.LENGTH_SHORT).show()
                                    loadReleasesTab(repo, host)
                                }
                            } catch (e: Exception) {
                                runOnUiThread {
                                    Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                    .show()
            }
        }
        builder.show()
    }

    private fun downloadReleaseAsset(repo: Repo, asset: ReleaseAsset) {
        val fileName = asset.name
        Toast.makeText(this, "Descargando $fileName...", Toast.LENGTH_SHORT).show()
        io.execute {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    }
                    val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: throw RuntimeException("No se pudo crear archivo en Descargas")
                    contentResolver.openOutputStream(uri)?.use { out ->
                        api.downloadReleaseAssetToStream(repo.owner, repo.name, asset.id, out)
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    dir.mkdirs()
                    FileOutputStream(File(dir, fileName)).use { out ->
                        api.downloadReleaseAssetToStream(repo.owner, repo.name, asset.id, out)
                    }
                }
                runOnUiThread {
                    Toast.makeText(this, "Guardado en Descargas/$fileName", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Error al descargar: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun downloadUrlToDownloads(fileName: String, urlStr: String) {
        Toast.makeText(this, "Descargando $fileName...", Toast.LENGTH_SHORT).show()
        io.execute {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    }
                    val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: throw RuntimeException("No se pudo crear archivo en Descargas")
                    contentResolver.openOutputStream(uri)?.use { out ->
                        api.downloadUrlToStream(urlStr, out)
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    dir.mkdirs()
                    FileOutputStream(File(dir, fileName)).use { out ->
                        api.downloadUrlToStream(urlStr, out)
                    }
                }
                runOnUiThread {
                    Toast.makeText(this, "Guardado en Descargas/$fileName", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Error al descargar: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(android.app.NotificationManager::class.java) ?: return
            val progress = android.app.NotificationChannel(
                "gitlite_progress",
                "Compilación en curso",
                android.app.NotificationManager.IMPORTANCE_LOW
            )
            progress.description = "Tiempo de compilación en curso"
            progress.setSound(null, null)
            nm.createNotificationChannel(progress)

            val done = android.app.NotificationChannel(
                "gitlite_done_v2",
                "Compilación terminada",
                android.app.NotificationManager.IMPORTANCE_HIGH
            )
            done.description = "Avisos cuando termina una compilación"
            done.setSound(
                android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION),
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            nm.createNotificationChannel(done)
        }
    }

    private fun updateProgressNotification(repoName: String, run: WorkflowRun?) {
        try {
            val nm = getSystemService(android.app.NotificationManager::class.java) ?: return
            if (run == null) {
                nm.cancel(progressNotifId)
                return
            }
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) return
            val startMs = parseIsoMillis(run.rawCreatedAt).let { if (it > 0L) it else System.currentTimeMillis() }
            val openIntent = android.app.PendingIntent.getActivity(
                this, 0,
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            )
            val notif = android.app.Notification.Builder(this, "gitlite_progress")
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("Compilando: $repoName")
                .setContentText(run.name)
                .setUsesChronometer(true)
                .setWhen(startMs)
                .setShowWhen(true)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openIntent)
                .build()
            nm.notify(progressNotifId, notif)
        } catch (_: Exception) {
        }
    }

    private fun notifyBuildDone(repoName: String, workflowName: String, conclusion: String) {
        try {
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) return
            val nm = getSystemService(android.app.NotificationManager::class.java) ?: return
            val ok = conclusion == "success"
            val title = if (ok) "Compilación exitosa: $repoName" else "Compilación fallida: $repoName"
            val text = "$workflowName ($conclusion)"
            val notif = android.app.Notification.Builder(this, "gitlite_done_v2")
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .build()
            nm.notify((System.currentTimeMillis() and 0xFFFF).toInt(), notif)
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        stopWatch()
    }

    private fun processRuns(repo: Repo, runs: List<WorkflowRun>): Boolean {
        var hasActive = false
        for (r in runs) {
            val prev = lastRunStatuses[r.id]
            if (prev != null && prev != "completed" && r.status == "completed") {
                notifyBuildDone(repo.name, r.name, r.conclusion.ifBlank { "completed" })
            }
            lastRunStatuses[r.id] = r.status
            if (r.status != "completed") hasActive = true
        }
        updateProgressNotification(repo.name, runs.firstOrNull { it.status != "completed" })
        return hasActive
    }

    private val clockRunnable = object : Runnable {
        override fun run() {
            if (watchRepo == null) return
            refreshTimingLabels()
            pollHandler.postDelayed(this, 1000L)
        }
    }

    private fun refreshTimingLabels() {
        for ((tv, run) in timingViews) {
            tv.text = formatRunTiming(run)
        }
    }

    private fun startWatch(repo: Repo, host: LinearLayout? = null) {
        stopWatch()
        watchRepo = repo
        watchHost = host
        pollHandler.post(clockRunnable)
        tickWatch()
    }

    private fun stopWatch() {
        pollRunnable?.let { pollHandler.removeCallbacks(it) }
        pollHandler.removeCallbacks(clockRunnable)
        pollRunnable = null
        watchRepo = null
        watchHost = null
    }

    // Tras subir: consulta cada 3 s (sin redibujar) y recarga una vez cuando GitHub ya registró la build
    private fun waitForNewRun(repo: Repo, known: Set<Long>, triesLeft: Int) {
        if (triesLeft <= 0) return
        pollHandler.postDelayed({
            io.execute {
                val found = try { api.listRuns(repo.owner, repo.name).any { it.id !in known } } catch (e: Exception) { false }
                runOnUiThread {
                    if (!found) {
                        waitForNewRun(repo, known, triesLeft - 1)
                    } else {
                        val h = watchHost
                        if (h != null && currentTab == 2 && currentRepo?.fullName == repo.fullName) loadActionsTab(repo, h)
                    }
                }
            }
        }, 3000L)
    }

    private fun tickWatch() {
        val repo = watchRepo ?: return
        val task = Runnable {
            val r = watchRepo ?: return@Runnable
            io.execute {
                try {
                    val runs = api.listRuns(r.owner, r.name)
                    val hasActive = processRuns(r, runs)
                    val sig = runs.joinToString("|") { "${it.id}:${it.status}:${it.conclusion}" }
                    runOnUiThread {
                        val h = watchHost
                        if (h != null && currentTab == 2 && currentRepo?.fullName == r.fullName) {
                            if (sig != actionsSignature) {
                                loadActionsTab(r, h)
                                return@runOnUiThread
                            }
                        }
                        if ((hasActive || System.currentTimeMillis() < expectRunUntil) && watchRepo?.fullName == r.fullName) {
                            tickWatch()
                        } else {
                            stopWatch()
                        }
                    }
                } catch (_: Exception) {
                    runOnUiThread {
                        if (watchRepo?.fullName == r.fullName) tickWatch()
                    }
                }
            }
        }
        pollRunnable = task
        pollHandler.postDelayed(task, 5000L)
    }

    private val repoInfo = HashMap<String, org.json.JSONObject>()

    private fun confirmDeleteRun(repo: Repo, run: WorkflowRun, host: LinearLayout) {
        AlertDialog.Builder(this)
            .setTitle("Borrar ejecución #${run.number}")
            .setMessage("Se borrará de GitHub junto con sus logs y artefactos.")
            .setPositiveButton("Borrar") { _, _ ->
                io.execute {
                    try {
                        api.deleteRun(repo.owner, repo.name, run.id)
                        runOnUiThread { loadActionsTab(repo, host) }
                    } catch (e: Exception) {
                        runOnUiThread { Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show() }
                    }
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun openRunDetail(repo: Repo, run: WorkflowRun) {
        io.execute {
            try {
                val jobs = api.getJobsJson(repo.owner, repo.name, run.id)
                runOnUiThread {
                    val col = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(18), dp(8), dp(18), dp(8))
                    }
                    fun line(t: String, size: Float, color: Int) = TextView(this).apply {
                        text = t
                        textSize = size
                        setTextColor(color)
                        setPadding(0, dp(3), 0, dp(3))
                        col.addView(this)
                    }
                    line(formatRunTiming(run), 12f, colTextMuted())
                    for (i in 0 until jobs.length()) {
                        val j = jobs.getJSONObject(i)
                        val name = j.optString("name")
                        line("${mark(j)} $name  ·  Ver logs ›", 15f, accentColor()).setOnClickListener {
                            startActivity(Intent(this, LogsActivity::class.java).apply {
                                putExtra("owner", repo.owner)
                                putExtra("repo", repo.name)
                                putExtra("jobId", j.optLong("id"))
                                putExtra("jobName", name)
                            })
                        }
                        val steps = j.optJSONArray("steps") ?: continue
                        for (k in 0 until steps.length()) {
                            val st = steps.getJSONObject(k)
                            val a = parseIsoMillis(st.optString("started_at"))
                            val b = parseIsoMillis(st.optString("completed_at"))
                            val took = if (a > 0 && b >= a) "  (" + formatDuration(b - a) + ")" else ""
                            line("    ${mark(st)} ${st.optString("name")}$took", 13f, colTextSecondary())
                        }
                    }
                    if (jobs.length() == 0) line("Todavía no hay jobs.", 13f, colTextMuted())
                    AlertDialog.Builder(this)
                        .setTitle("${run.title.ifBlank { run.name }} #${run.number}")
                        .setView(ScrollView(this).apply { addView(col) })
                        .setNegativeButton("Cerrar", null)
                        .show()
                }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun mark(o: org.json.JSONObject): String = when {
        o.optString("status") != "completed" -> "◌"
        o.optString("conclusion") == "success" -> "✓"
        o.optString("conclusion") == "skipped" -> "⊘"
        else -> "✗"
    }

    // Sección "About" al estilo de GitHub móvil
    private fun loadAbout(repo: Repo, box: LinearLayout) {
        fun render(o: org.json.JSONObject) {
            box.removeAllViews()
            fun line(t: String, color: Int) = TextView(this).apply {
                text = t
                textSize = 13f
                setTextColor(color)
                setPadding(0, dp(6), 0, 0)
                box.addView(this)
            }
            o.optJSONObject("parent")?.let { line("⑂ forked from ${it.optString("full_name")}", colTextMuted()) }
            val home = o.optString("homepage")
            if (home.isNotBlank() && home != "null") {
                line("🔗 $home", accentColor()).setOnClickListener {
                    val url = if (home.startsWith("http")) home else "https://$home"
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)))
                    } catch (e: Exception) {
                        Toast.makeText(this, "No se pudo abrir el enlace", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            val topics = o.optJSONArray("topics")
            var row: LinearLayout? = null
            var used = 0
            for (i in 0 until (topics?.length() ?: 0)) {
                val t = topics!!.optString(i)
                if (row == null || used + t.length > 30) {
                    row = LinearLayout(this).apply { setPadding(0, dp(6), 0, 0) }
                    box.addView(row)
                    used = 0
                }
                row!!.addView(makePill(t))
                row!!.addView(makeSpacer(dp(6)))
                used += t.length + 4
            }
        }
        repoInfo[repo.fullName]?.let { render(it) }
        io.execute {
            try {
                val o = api.getRepoInfo(repo.owner, repo.name)
                runOnUiThread { repoInfo[repo.fullName] = o; render(o) }
            } catch (e: Exception) {
            }
        }
    }

    private fun loadActionsTab(repo: Repo, host: LinearLayout) {
        if (Build.VERSION.SDK_INT >= 33 && !notifPermAsked &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            notifPermAsked = true
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 2001)
        }
        watchRepo = repo
        watchHost = host
        host.removeAllViews()
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), 0, dp(2), dp(8))
        }
        topRow.addView(TextView(this).apply {
            text = "Ejecuciones recientes"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(getColor(R.color.text_secondary))
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        })
        topRow.addView(makeGhostButton("↻ Refrescar") { loadActionsTab(repo, host) })
        host.addView(topRow)

        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)
            addView(list)
        }
        list.addView(TextView(this).apply {
            text = "Cargando Actions..."
            textSize = 13f
            setTextColor(getColor(R.color.text_muted))
            setPadding(dp(4), dp(8), dp(4), dp(8))
        })
        host.addView(scroll)

        io.execute {
            try {
                val runs = api.listRuns(repo.owner, repo.name)
                val hasActive = processRuns(repo, runs)
                if (hasActive || System.currentTimeMillis() < expectRunUntil) {
                    runOnUiThread { startWatch(repo, host) }
                } else if (watchRepo?.fullName == repo.fullName) {
                    runOnUiThread { stopWatch() }
                }
                runOnUiThread {
                    list.removeAllViews()
                    timingViews.clear()
                    actionsSignature = runs.joinToString("|") { "${it.id}:${it.status}:${it.conclusion}" }
                    if (runs.isEmpty()) {
                        list.addView(TextView(this).apply {
                            text = "No hay ejecuciones de Actions todavía."
                            textSize = 13f
                            setTextColor(getColor(R.color.text_muted))
                            setPadding(dp(6), dp(12), dp(6), dp(12))
                        })
                        return@runOnUiThread
                    }
                    for (run in runs) {
                        val card = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL
                            setBackgroundResource(R.drawable.bg_glass_card)
                            setPadding(dp(12), dp(11), dp(12), dp(11))
                        }
                        val statusColor = when {
                            run.status != "completed" -> getColor(R.color.warning)
                            run.conclusion == "success" -> getColor(R.color.success)
                            else -> getColor(R.color.danger)
                        }
                        val statusText = when {
                            run.status != "completed" -> run.status
                            run.conclusion.isNotBlank() -> run.conclusion
                            else -> "completed"
                        }

                        val titleRow = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                        }
                        titleRow.addView(TextView(this).apply {
                            text = "●"
                            textSize = 13f
                            setTextColor(statusColor)
                            setPadding(0, 0, dp(8), 0)
                        })
                        titleRow.addView(TextView(this).apply {
                            text = run.title.ifBlank { run.name }
                            textSize = 14f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(getColor(R.color.text_primary))
                            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
                            isSingleLine = true
                        })
                        titleRow.addView(makePill(statusText))
                        card.addView(titleRow)

                        card.addView(TextView(this).apply {
                            text = "${run.name} #${run.number}"
                            textSize = 12f
                            setTextColor(colTextSecondary())
                        })
                        val timingView = TextView(this).apply {
                            text = formatRunTiming(run)
                            textSize = 11.5f
                            setTextColor(colTextMuted())
                            setPadding(0, dp(4), 0, dp(8))
                        }
                        timingViews.add(timingView to run)
                        card.addView(timingView)

                        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                        btnRow.addView(makeGhostButton("Logs") { openJobsDialog(repo, run) })
                        if (run.status != "completed") {
                            btnRow.addView(makeSpacer(dp(6)))
                            btnRow.addView(makeGhostButton("Cancelar") {
                                AlertDialog.Builder(this)
                                    .setTitle("Cancelar compilación #${run.number}")
                                    .setMessage("¿Seguro que quieres cancelarla?")
                                    .setPositiveButton("Sí, cancelar") { _, _ ->
                                        io.execute {
                                            try {
                                                api.cancelRun(repo.owner, repo.name, run.id)
                                                runOnUiThread { Toast.makeText(this, "Cancelación solicitada", Toast.LENGTH_SHORT).show() }
                                            } catch (e: Exception) {
                                                runOnUiThread { Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show() }
                                            }
                                        }
                                    }
                                    .setNegativeButton("No", null)
                                    .show()
                            })
                        }
                        btnRow.addView(makeSpacer(dp(6)))
                        if (run.conclusion == "success") {
                            btnRow.addView(makePrimaryButton("Descargar APK") { openArtifactsDialog(repo, run) })
                        } else if (run.status == "completed") {
                            btnRow.addView(makeGhostButton("Re-ejecutar") {
                                io.execute {
                                    try {
                                        api.rerunWorkflow(repo.owner, repo.name, run.id)
                                        runOnUiThread {
                                            Toast.makeText(this, "Workflow re-ejecutado", Toast.LENGTH_SHORT).show()
                                            loadActionsTab(repo, host)
                                        }
                                    } catch (e: Exception) {
                                        runOnUiThread {
                                            Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                                        }
                                    }
                                }
                            })
                        }
                        if (run.status == "completed") {
                            btnRow.addView(makeSpacer(dp(6)))
                            val more = makeGhostButton("⋯") {}
                            more.setOnClickListener { v ->
                                android.widget.PopupMenu(this, v).apply {
                                    menu.add("Borrar ejecución")
                                    setOnMenuItemClickListener { confirmDeleteRun(repo, run, host); true }
                                }.show()
                            }
                            btnRow.addView(more)
                        }
                        card.addView(btnRow)
                        card.setOnClickListener { openRunDetail(repo, run) }

                        list.addView(card, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                            bottomMargin = dp(8)
                        })
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    list.removeAllViews()
                    list.addView(TextView(this).apply {
                        text = "Error: ${e.message}"
                        textSize = 13f
                        setTextColor(getColor(R.color.danger))
                    })
                }
            }
        }
    }

    private fun openJobsDialog(repo: Repo, run: WorkflowRun) {
        io.execute {
            try {
                val jobs = api.listJobs(repo.owner, repo.name, run.id)
                runOnUiThread {
                    if (jobs.isEmpty()) {
                        Toast.makeText(this, "No hay jobs en esta ejecución", Toast.LENGTH_SHORT).show()
                        return@runOnUiThread
                    }
                    val names = jobs.map { "${it.name} (${it.conclusion.ifBlank { it.status }})" }.toTypedArray()
                    AlertDialog.Builder(this)
                        .setTitle("Jobs de ${run.name}")
                        .setItems(names) { _, idx ->
                            val job = jobs[idx]
                            val intent = Intent(this, LogsActivity::class.java).apply {
                                putExtra("owner", repo.owner)
                                putExtra("repo", repo.name)
                                putExtra("jobId", job.id)
                                putExtra("jobName", job.name)
                            }
                            startActivity(intent)
                        }
                        .setNegativeButton("Cerrar", null)
                        .show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun openArtifactsDialog(repo: Repo, run: WorkflowRun) {
        io.execute {
            try {
                val artifacts = api.listArtifacts(repo.owner, repo.name, run.id)
                runOnUiThread {
                    if (artifacts.isEmpty()) {
                        Toast.makeText(this, "No hay artefactos disponibles", Toast.LENGTH_SHORT).show()
                        return@runOnUiThread
                    }
                    val names = artifacts.map { "${it.name} (${formatSize(it.sizeInBytes)})" }.toTypedArray()
                    AlertDialog.Builder(this)
                        .setTitle("Descargar artefacto")
                        .setItems(names) { _, idx ->
                            downloadArtifact(repo, artifacts[idx])
                        }
                        .setNegativeButton("Cerrar", null)
                        .show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun saveToDownloads(fileName: String, mime: String, input: java.io.InputStream) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw RuntimeException("No se pudo crear archivo en Descargas")
            contentResolver.openOutputStream(uri)?.use { out -> input.copyTo(out) }
        } else {
            @Suppress("DEPRECATION")
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            dir.mkdirs()
            FileOutputStream(File(dir, fileName)).use { out -> input.copyTo(out) }
        }
    }

    private fun downloadArtifact(repo: Repo, artifact: Artifact) {
        Toast.makeText(this, "Descargando ${artifact.name}...", Toast.LENGTH_SHORT).show()
        io.execute {
            val tmp = File(cacheDir, "artifact_${artifact.id}.zip")
            try {
                FileOutputStream(tmp).use { out ->
                    api.downloadArtifactToStream(repo.owner, repo.name, artifact.id, out)
                }
                val savedNames = mutableListOf<String>()
                java.util.zip.ZipFile(tmp).use { zf ->
                    for (entry in zf.entries()) {
                        if (entry.isDirectory || !entry.name.endsWith(".apk", ignoreCase = true)) continue
                        val apkName = File(entry.name).name
                        zf.getInputStream(entry).use { input ->
                            saveToDownloads(apkName, "application/vnd.android.package-archive", input)
                        }
                        savedNames += apkName
                    }
                }
                if (savedNames.isEmpty()) {
                    // Sin APK dentro: guardar el zip tal cual
                    val zipName = "${artifact.name}.zip"
                    tmp.inputStream().use { saveToDownloads(zipName, "application/zip", it) }
                    savedNames += zipName
                }
                val msg = "Guardado en Descargas: ${savedNames.joinToString(", ")}"
                runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_LONG).show() }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Error al descargar: ${e.message}", Toast.LENGTH_LONG).show()
                }
            } finally {
                tmp.delete()
            }
        }
    }

    private fun loadUploadTab(repo: Repo, host: LinearLayout) {
        host.removeAllViews()
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_glass_card)
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        card.addView(TextView(this).apply {
            text = "Subir o reemplazar archivo"
            textSize = 15.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(getColor(R.color.text_primary))
        })
        card.addView(TextView(this).apply {
            text = "Selecciona un archivo desde el teléfono (por ejemplo un .zip de Descargas) y se compilará en la rama build. Los archivos del repositorio no cambian."
            textSize = 12.5f
            setTextColor(getColor(R.color.text_secondary))
            setPadding(0, dp(4), 0, dp(12))
        })

        val pickBtn = makeGhostButton("Elegir archivo") {
            launchFilePicker(REQ_PICK_FILE)
        }
        card.addView(pickBtn, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            bottomMargin = dp(8)
        })

        pickedInfoTv = TextView(this).apply {
            text = if (pickedName.isBlank()) "Ningún archivo seleccionado" else "Seleccionado: $pickedName"
            textSize = 12.5f
            setTextColor(getColor(R.color.text_muted))
            setPadding(0, 0, 0, dp(10))
        }
        card.addView(pickedInfoTv)

        val commitEt = EditText(this).apply {
            hint = "Mensaje de commit"
            setText("Upload file from GitLite")
            setBackgroundResource(R.drawable.bg_input)
            setTextColor(getColor(R.color.text_primary))
            setHintTextColor(getColor(R.color.text_muted))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            textSize = 13.5f
            isSingleLine = true
        }
        card.addView(commitEt, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            bottomMargin = dp(14)
        })

        val uploadStatus = TextView(this).apply {
            textSize = 12.5f
            setTextColor(getColor(R.color.text_muted))
            setPadding(0, dp(8), 0, 0)
        }

        val uploadBtn = makePrimaryButton("Subir al repositorio") {
            val uri = pickedUri
            val targetPath = pickedName
            val buildBranch = repo.defaultBranch
            val msg = commitEt.text.toString().trim()
            if (uri == null) {
                uploadStatus.text = "Primero elige un archivo."
                return@makePrimaryButton
            }
            if (targetPath.isEmpty()) {
                uploadStatus.text = "Indica la ruta de destino."
                return@makePrimaryButton
            }
            uploadStatus.text = "Subiendo $targetPath..."
            io.execute {
                try {
                    val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw RuntimeException("No se pudo leer el archivo")
                    val existingSha = api.tryGetFileSha(repo.owner, repo.name, targetPath, buildBranch)
                    val knownRuns = try { api.listRuns(repo.owner, repo.name).map { it.id }.toSet() } catch (e: Exception) { emptySet<Long>() }
                    val localSha = gitBlobSha(bytes)
                    api.putFile(repo.owner, repo.name, targetPath, buildBranch, msg, bytes, existingSha)
                    val remoteSha = api.tryGetFileSha(repo.owner, repo.name, targetPath, buildBranch)
                    if (remoteSha != localSha) throw RuntimeException("GitHub no confirmó el archivo nuevo. Intenta de nuevo.")
                    runOnUiThread {
                        expectRunUntil = System.currentTimeMillis() + 120_000L
                        pickedUri = null
                        pickedName = ""
                        pickedInfoTv?.text = "Ningún archivo seleccionado"
                        Toast.makeText(this, "Archivo subido, compilando...", Toast.LENGTH_SHORT).show()
                        currentTab = 2
                        showRepoDetail()
                        waitForNewRun(repo, knownRuns, 30)
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        uploadStatus.text = "Error: ${e.message}"
                    }
                }
            }
        }
        card.addView(uploadBtn, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        card.addView(uploadStatus)

        val ymlBtn = makeGhostButton("+ Crear / editar workflow .yml") {
            promptWorkflowYml(repo)
        }
        card.addView(ymlBtn, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = dp(12)
        })
        host.addView(card)
    }

    private fun promptWorkflowYml(repo: Repo) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(4))
        }
        val pathEt = EditText(this).apply {
            hint = "Ruta del workflow"
            setText(".github/workflows/build.yml")
            isSingleLine = true
        }
        val contentEt = EditText(this).apply {
            hint = "Pega aquí el contenido del archivo .yml..."
            typeface = Typeface.MONOSPACE
            textSize = 11.5f
            minLines = 8
            gravity = Gravity.TOP or Gravity.START
        }
        box.addView(pathEt)
        box.addView(contentEt)

        AlertDialog.Builder(this)
            .setTitle("Crear / editar workflow YML")
            .setView(box)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Guardar") { _, _ ->
                val targetPath = pathEt.text.toString().trim().trimStart('/')
                val ymlText = contentEt.text.toString()
                if (targetPath.isEmpty() || ymlText.isBlank()) {
                    Toast.makeText(this, "Indica la ruta y el contenido", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                Toast.makeText(this, "Guardando $targetPath...", Toast.LENGTH_SHORT).show()
                io.execute {
                    try {
                        val sha = api.tryGetFileSha(repo.owner, repo.name, targetPath, repo.defaultBranch)
                        api.putFile(
                            repo.owner,
                            repo.name,
                            targetPath,
                            repo.defaultBranch,
                            "Add/update $targetPath",
                            ymlText.toByteArray(Charsets.UTF_8),
                            sha
                        )
                        runOnUiThread {
                            Toast.makeText(this, "Workflow guardado: $targetPath", Toast.LENGTH_LONG).show()
                        }
                    } catch (e: Exception) {
                        runOnUiThread {
                            Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            .show()
    }

    // SHA de Git (blob) de un contenido, para comparar con lo que GitHub guardó
    private fun gitBlobSha(bytes: ByteArray): String {
        val md = java.security.MessageDigest.getInstance("SHA-1")
        md.update("blob ${bytes.size}\u0000".toByteArray())
        md.update(bytes)
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    // ---- Selector de archivos propio: pregunta con qué app abrir, y opcionalmente la recuerda ----
    private fun fileIntent(): Intent = Intent(Intent.ACTION_GET_CONTENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = "*/*"
    }

    private fun fileApps(): List<android.content.pm.ResolveInfo> =
        packageManager.queryIntentActivities(fileIntent(), 0)
            .distinctBy { it.activityInfo.packageName }
            .sortedBy { it.loadLabel(packageManager).toString().lowercase() }

    private fun startWithFileApp(pkg: String, requestCode: Int) {
        startActivityForResult(fileIntent().setPackage(pkg), requestCode)
    }

    private fun launchFilePicker(requestCode: Int) {
        val apps = fileApps()
        if (apps.isEmpty()) {
            Toast.makeText(this, "No hay aplicaciones para abrir archivos", Toast.LENGTH_LONG).show()
            return
        }
        val saved = prefs.filePickerPkg
        if (saved.isNotEmpty() && apps.any { it.activityInfo.packageName == saved }) {
            startWithFileApp(saved, requestCode)
            return
        }
        val labels = apps.map { it.loadLabel(packageManager).toString() }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Abrir archivo con")
            .setItems(labels) { _, idx ->
                val pkg = apps[idx].activityInfo.packageName
                AlertDialog.Builder(this)
                    .setTitle("¿Recordar esta app?")
                    .setMessage(labels[idx])
                    .setPositiveButton("Siempre") { _, _ ->
                        prefs.filePickerPkg = pkg
                        startWithFileApp(pkg, requestCode)
                    }
                    .setNegativeButton("Solo esta vez") { _, _ -> startWithFileApp(pkg, requestCode) }
                    .show()
            }
            .show()
    }

    private fun savedFileAppLabel(): String? {
        val pkg = prefs.filePickerPkg
        if (pkg.isEmpty()) return null
        return try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) { pkg }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_FILE && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            val name = queryFileName(uri)
            if (name == null || !name.endsWith(".zip", ignoreCase = true)) {
                Toast.makeText(this, "Elige un archivo .zip", Toast.LENGTH_LONG).show()
            } else {
                // Copia el archivo a la carpeta privada de la app al instante (evita caché y archivos viejos)
                val dst = File(cacheDir, "pending_upload.zip")
                try {
                    contentResolver.openInputStream(uri)?.use { i -> dst.outputStream().use { o -> i.copyTo(o) } }
                    pickedUri = Uri.fromFile(dst)
                    pickedName = name
                    pickedInfoTv?.text = "Seleccionado: $pickedName (${dst.length() / 1024} KB)"
                } catch (e: Exception) {
                    Toast.makeText(this, "No se pudo leer el archivo: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }

        } else if (requestCode == REQ_EDIT_FILE && resultCode == RESULT_OK) {
            if (currentTab == 0 && currentRepo != null) {
                showRepoDetail()
            }
        } else if (requestCode == REQ_PICK_MEDIA && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            val repo = mediaRepo ?: return
            val field = mediaBodyEt ?: return
            val fileName = queryFileName(uri).replace(Regex("[^A-Za-z0-9._-]"), "_")
            val isImage = contentResolver.getType(uri)?.startsWith("image/") == true
            Toast.makeText(this, "Subiendo $fileName... espera antes de guardar", Toast.LENGTH_LONG).show()
            io.execute {
                try {
                    val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw RuntimeException("No se pudo leer el archivo")
                    val path = "media/${System.currentTimeMillis()}_$fileName"
                    api.uploadReleaseMedia(repo.owner, repo.name, repo.defaultBranch, path, bytes)
                    val url = "https://github.com/${repo.owner}/${repo.name}/blob/release-media/$path?raw=true"
                    val md = if (isImage) "![$fileName]($url)" else "[▶ Ver video: $fileName]($url)"
                    runOnUiThread {
                        field.append("\n\n$md\n")
                        Toast.makeText(this, "Añadido a la descripción", Toast.LENGTH_SHORT).show()
                    }
                } catch (e: Exception) {
                    runOnUiThread { Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show() }
                }
            }
        } else if (requestCode == REQ_PICK_NEW_REL_ASSET && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            newRelAssetUri = uri
            newRelAssetName = queryFileName(uri)
            newRelAssetInfoTv?.text = "Adjunto: $newRelAssetName"
        } else if (requestCode == REQ_PICK_ASSET && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            val repo = currentRepo ?: return
            val relId = pendingReleaseId
            val host = pendingReleaseHost
            if (relId == 0L) return
            val fileName = queryFileName(uri)
            val mime = contentResolver.getType(uri) ?: "application/octet-stream"
            Toast.makeText(this, "Subiendo $fileName...", Toast.LENGTH_SHORT).show()
            io.execute {
                try {
                    val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw RuntimeException("No se pudo leer el archivo")
                    api.uploadReleaseAsset(repo.owner, repo.name, relId, fileName, mime, bytes)
                    runOnUiThread {
                        Toast.makeText(this, "Subido: $fileName", Toast.LENGTH_SHORT).show()
                        if (host != null && currentTab == 1 && currentRepo?.fullName == repo.fullName) {
                            loadReleasesTab(repo, host)
                        }
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        Toast.makeText(this, "Error al subir: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    private fun queryFileName(uri: Uri): String {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return c.getString(idx) ?: "archivo"
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "archivo"
    }

    private fun makePrimaryButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 13.5f
        setTextColor(0xFFFFFFFF.toInt())
        background = makePrimaryBg()
        setPadding(dp(12), dp(8), dp(12), dp(8))
        minHeight = 0
        minWidth = 0
        setOnClickListener { onClick() }
    }

    private fun makeGhostButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 13f
        setTextColor(colTextPrimary())
        background = makeGlassBg(colGhostBg(), 12)
        setPadding(dp(10), dp(7), dp(10), dp(7))
        minHeight = 0
        minWidth = 0
        setOnClickListener { onClick() }
    }

    private fun makeDrawerButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 14f
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        setTextColor(colTextPrimary())
        background = makeGlassBg(colGhostBg(), 12)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        minHeight = 0
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            bottomMargin = dp(6)
        }
        setOnClickListener { onClick() }
    }

    private fun makeEditIconButton(onClick: () -> Unit) = android.widget.ImageButton(this).apply {
        setImageResource(R.drawable.ic_edit)
        setColorFilter(colTextPrimary())
        background = makeGlassBg(colGhostBg(), 12)
        scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
        val p = dp(9)
        setPadding(p, p, p, p)
        layoutParams = LinearLayout.LayoutParams(dp(38), dp(38))
        setOnClickListener { onClick() }
    }

    private fun makePill(text: String) = TextView(this).apply {
        this.text = text
        textSize = 11f
        setTextColor(accentColor())
        background = makePillBg()
        setPadding(dp(9), dp(3), dp(9), dp(3))
    }

    private fun makeSpacer(w: Int) = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(w, 1)
    }

    private fun parseIsoMillis(iso: String): Long {
        if (iso.isBlank()) return 0L
        return try {
            java.time.Instant.parse(iso).toEpochMilli()
        } catch (_: Exception) {
            0L
        }
    }

    private fun formatDuration(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return when {
            h > 0 -> "${h}h ${m}m"
            m > 0 -> "${m}m ${s}s"
            else -> "${s}s"
        }
    }

    private fun formatRunTiming(run: WorkflowRun): String {
        val startMs = parseIsoMillis(run.rawCreatedAt)
        val nowMs = System.currentTimeMillis()
        if (startMs <= 0L) return "${run.branch} · ${run.createdAt}"
        val timeFmt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
        val uploadedAt = timeFmt.format(java.util.Date(startMs))
        return if (run.status == "completed") {
            val endMs = parseIsoMillis(run.updatedAt).let { if (it > startMs) it else nowMs }
            val finishedAt = timeFmt.format(java.util.Date(endMs))
            val took = formatDuration(endMs - startMs)
            "${run.branch} · subido $uploadedAt · fin $finishedAt · tardó $took"
        } else {
            val elapsed = formatDuration(nowMs - startMs)
            "${run.branch} · subido $uploadedAt · compilando $elapsed"
        }
    }

    private fun formatSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format("%.1f KB", kb)
        return String.format("%.1f MB", kb / 1024.0)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
