package com.gitlite.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

class EditorActivity : Activity() {

    private val io = Executors.newSingleThreadExecutor()
    private lateinit var api: GitHubApi
    private lateinit var editor: EditText
    private lateinit var statusTv: TextView

    private var owner = ""
    private var repo = ""
    private var path = ""
    private var branch = "main"
    private var sha = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        owner = intent.getStringExtra("owner") ?: ""
        repo = intent.getStringExtra("repo") ?: ""
        path = intent.getStringExtra("path") ?: ""
        branch = intent.getStringExtra("branch") ?: "main"
        sha = intent.getStringExtra("sha") ?: ""
        api = GitHubApi(Prefs(this).token)

        val pad = dp(14)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.bg_canvas))
            setPadding(pad, pad, pad, pad)
        }

        // Top glass bar
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_glass_bar)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        val backBtn = makeGhostButton("‹ Volver") { finish() }
        val titleTv = TextView(this).apply {
            text = path.substringAfterLast('/')
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(getColor(R.color.text_primary))
            setPadding(dp(10), 0, dp(10), 0)
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
            isSingleLine = true
        }
        val delBtn = makeGhostButton("Eliminar") { confirmDelete() }.apply {
            setTextColor(getColor(R.color.danger))
        }
        val saveBtn = makePrimaryButton("Guardar") { promptSave() }
        topBar.addView(backBtn)
        topBar.addView(titleTv)
        topBar.addView(delBtn)
        topBar.addView(makeSpacer(dp(6)))
        topBar.addView(saveBtn)
        root.addView(topBar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            bottomMargin = dp(10)
        })

        statusTv = TextView(this).apply {
            text = "Cargando $path..."
            textSize = 12f
            setTextColor(getColor(R.color.text_muted))
            setPadding(dp(4), 0, dp(4), dp(8))
        }
        root.addView(statusTv)

        editor = EditText(this).apply {
            setBackgroundResource(R.drawable.bg_glass_card)
            setTextColor(getColor(R.color.text_primary))
            setHintTextColor(getColor(R.color.text_muted))
            textSize = 13f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.TOP or Gravity.START
            setPadding(dp(12), dp(12), dp(12), dp(12))
            isEnabled = false
        }
        root.addView(editor, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        setContentView(root)
        loadFile()
    }

    private fun loadFile() {
        io.execute {
            try {
                val fc = api.getFileContent(owner, repo, path, branch)
                runOnUiThread {
                    sha = fc.sha
                    editor.setText(fc.text)
                    editor.isEnabled = true
                    statusTv.text = "$owner/$repo · $branch · $path"
                }
            } catch (e: Exception) {
                runOnUiThread {
                    statusTv.text = "Error: ${e.message}"
                    Toast.makeText(this, "No se pudo abrir: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun promptSave() {
        if (!editor.isEnabled) return
        val input = EditText(this).apply {
            hint = "Mensaje de commit"
            setText("Update ${path.substringAfterLast('/')}")
            setTextColor(getColor(R.color.text_primary))
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        AlertDialog.Builder(this)
            .setTitle("Guardar cambios")
            .setView(input)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Commit") { _, _ ->
                val msg = input.text.toString().trim()
                val content = editor.text.toString().toByteArray(StandardCharsets.UTF_8)
                statusTv.text = "Guardando..."
                io.execute {
                    try {
                        api.putFile(owner, repo, path, branch, msg, content, sha)
                        val refreshed = api.getFileContent(owner, repo, path, branch)
                        runOnUiThread {
                            sha = refreshed.sha
                            statusTv.text = "Guardado · $path"
                            Toast.makeText(this, "Cambios guardados", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Exception) {
                        runOnUiThread {
                            statusTv.text = "Error al guardar: ${e.message}"
                            Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            .show()
    }

    private fun confirmDelete() {
        if (sha.isBlank()) return
        AlertDialog.Builder(this)
            .setTitle("Eliminar archivo")
            .setMessage("¿Seguro que quieres eliminar $path?")
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Eliminar") { _, _ ->
                statusTv.text = "Eliminando..."
                io.execute {
                    try {
                        api.deleteFile(owner, repo, path, branch, sha, "Delete $path")
                        runOnUiThread {
                            Toast.makeText(this, "Archivo eliminado", Toast.LENGTH_SHORT).show()
                            setResult(RESULT_OK)
                            finish()
                        }
                    } catch (e: Exception) {
                        runOnUiThread {
                            statusTv.text = "Error: ${e.message}"
                            Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            .show()
    }

    private fun makePrimaryButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 13f
        setTextColor(getColor(R.color.accent_text))
        setBackgroundResource(R.drawable.bg_btn_primary)
        setPadding(dp(12), dp(6), dp(12), dp(6))
        minHeight = 0
        minWidth = 0
        setOnClickListener { onClick() }
    }

    private fun makeGhostButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 13f
        setTextColor(getColor(R.color.text_primary))
        setBackgroundResource(R.drawable.bg_btn_ghost)
        setPadding(dp(10), dp(6), dp(10), dp(6))
        minHeight = 0
        minWidth = 0
        setOnClickListener { onClick() }
    }

    private fun makeSpacer(w: Int) = android.view.View(this).apply {
        layoutParams = LinearLayout.LayoutParams(w, 1)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
