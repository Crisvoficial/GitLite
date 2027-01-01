package com.gitlite.app

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

class LogsActivity : Activity() {

    private val io = Executors.newSingleThreadExecutor()
    private lateinit var logsTv: TextView
    private var loadedLogs = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val owner = intent.getStringExtra("owner") ?: ""
        val repo = intent.getStringExtra("repo") ?: ""
        val jobId = intent.getLongExtra("jobId", 0L)
        val jobName = intent.getStringExtra("jobName") ?: "Job"

        val pad = dp(14)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.bg_canvas))
            setPadding(pad, pad, pad, pad)
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_glass_bar)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        val backBtn = Button(this).apply {
            text = "‹ Volver"
            isAllCaps = false
            textSize = 13f
            setTextColor(getColor(R.color.text_primary))
            setBackgroundResource(R.drawable.bg_btn_ghost)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            minHeight = 0
            minWidth = 0
            setOnClickListener { finish() }
        }
        val titleTv = TextView(this).apply {
            text = jobName
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(getColor(R.color.text_primary))
            setPadding(dp(10), 0, dp(10), 0)
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            isSingleLine = true
        }
        val copyBtn = Button(this).apply {
            text = "Copiar"
            isAllCaps = false
            textSize = 13f
            setTextColor(getColor(R.color.accent_text))
            setBackgroundResource(R.drawable.bg_btn_primary)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            minHeight = 0
            minWidth = 0
            setOnClickListener {
                if (loadedLogs.isBlank()) return@setOnClickListener
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("GitLite Logs", loadedLogs))
                Toast.makeText(this@LogsActivity, "Logs copiados", Toast.LENGTH_SHORT).show()
            }
        }
        topBar.addView(backBtn)
        topBar.addView(titleTv)
        topBar.addView(copyBtn)
        root.addView(topBar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            bottomMargin = dp(10)
        })

        logsTv = TextView(this).apply {
            text = "Descargando logs..."
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTextColor(getColor(R.color.text_primary))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setTextIsSelectable(true)
        }
        val hScroll = HorizontalScrollView(this).apply {
            addView(logsTv)
        }
        val vScroll = ScrollView(this).apply {
            setBackgroundResource(R.drawable.bg_glass_card)
            addView(hScroll)
        }
        root.addView(vScroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        setContentView(root)

        val api = GitHubApi(Prefs(this).token)
        io.execute {
            try {
                val text = api.downloadJobLogs(owner, repo, jobId)
                runOnUiThread {
                    loadedLogs = text
                    logsTv.text = if (text.isBlank()) "(Logs vacíos)" else text
                }
            } catch (e: Exception) {
                runOnUiThread {
                    logsTv.text = "Error al cargar logs:\n${e.message}"
                }
            }
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
