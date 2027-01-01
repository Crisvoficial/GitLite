package com.gitlite.app

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

// Workflow que se crea/actualiza en la rama "build". Compila el zip subido (source.zip).
val BUILD_WORKFLOW_YAML = """name: Build GitLite APK
on:
  push:
    branches: [ build ]
  workflow_dispatch:
jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - name: Checkout build branch
        uses: actions/checkout@v4
      - name: Extraer source.zip
        run: |
          unzip -o source.zip
          rm -f settings.gradle build.gradle app/build.gradle
      - name: Set up JDK 17
        uses: actions/setup-java@v4
        with:
          java-version: '17'
          distribution: 'temurin'
      - name: Setup Gradle
        uses: gradle/actions/setup-gradle@v4
        with:
          gradle-version: '8.10.2'
      - name: Build Debug APK
        run: gradle assembleDebug --no-daemon
      - name: Upload APK artifact
        uses: actions/upload-artifact@v4
        with:
          name: GitLite-debug-apk
          path: app/build/outputs/apk/debug/*.apk
"""

class GitHubApi(private val token: String) {

    private val baseUrl = "https://api.github.com"

    private fun openConnection(urlStr: String, method: String = "GET", accept: String = "application/vnd.github+json"): HttpURLConnection {
        val conn = URL(urlStr).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 15000
        conn.readTimeout = 25000
        conn.instanceFollowRedirects = false
        conn.setRequestProperty("Accept", accept)
        conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        conn.setRequestProperty("User-Agent", "GitLite-Android/1.0")
        if (token.isNotBlank()) {
            conn.setRequestProperty("Authorization", "Bearer $token")
        }
        return conn
    }

    private fun readText(conn: HttpURLConnection): String {
        val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
        if (stream == null) return ""
        return stream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
    }

    private fun request(method: String, path: String, body: JSONObject? = null): String {
        val conn = openConnection("$baseUrl$path", method)
        if (body != null) {
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            conn.outputStream.use { it.write(body.toString().toByteArray(StandardCharsets.UTF_8)) }
        }
        val code = conn.responseCode
        val text = readText(conn)
        conn.disconnect()
        if (code !in 200..299) {
            val msg = try { JSONObject(text).optString("message", text) } catch (_: Exception) { text }
            throw RuntimeException("HTTP $code: ${msg.ifBlank { "Error desconocido" }}")
        }
        return text
    }

    private fun encodePath(path: String): String {
        if (path.isBlank()) return ""
        return path.split("/").filter { it.isNotEmpty() }.joinToString("/") {
            URLEncoder.encode(it, "UTF-8").replace("+", "%20")
        }
    }

    fun getUser(): UserInfo {
        val obj = JSONObject(request("GET", "/user"))
        return UserInfo(
            login = obj.optString("login", ""),
            name = obj.optString("name", "").ifBlank { obj.optString("login", "") },
            avatarUrl = obj.optString("avatar_url", "")
        )
    }

    private fun parseRepo(o: JSONObject): Repo {
        val ownerObj = o.getJSONObject("owner")
        return Repo(
            owner = ownerObj.optString("login", ""),
            name = o.optString("name", ""),
            fullName = o.optString("full_name", ""),
            description = o.optString("description", "").let { if (it == "null") "" else it },
            defaultBranch = o.optString("default_branch", "main"),
            isPrivate = o.optBoolean("private", false),
            updatedAt = o.optString("updated_at", "").take(10),
            stars = o.optInt("stargazers_count", 0)
        )
    }

    fun getRepos(): List<Repo> {
        val raw = request("GET", "/user/repos?sort=updated&per_page=100&visibility=all")
        val arr = JSONArray(raw)
        val out = ArrayList<Repo>(arr.length())
        for (i in 0 until arr.length()) {
            out.add(parseRepo(arr.getJSONObject(i)))
        }
        return out
    }

    fun getStarredRepos(): List<Repo> {
        val raw = request("GET", "/user/starred?per_page=100")
        val arr = JSONArray(raw)
        val out = ArrayList<Repo>(arr.length())
        for (i in 0 until arr.length()) {
            out.add(parseRepo(arr.getJSONObject(i)))
        }
        return out
    }

    fun searchRepos(query: String): List<Repo> {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val o = JSONObject(request("GET", "/search/repositories?q=$q&sort=stars&order=desc&per_page=30"))
        val arr = o.optJSONArray("items") ?: JSONArray()
        val out = ArrayList<Repo>(arr.length())
        for (i in 0 until arr.length()) {
            out.add(parseRepo(arr.getJSONObject(i)))
        }
        return out
    }

    fun isStarred(owner: String, repo: String): Boolean {
        val conn = openConnection("$baseUrl/user/starred/$owner/$repo", "GET")
        val code = conn.responseCode
        conn.disconnect()
        return code == 204
    }

    fun setStarred(owner: String, repo: String, starred: Boolean) {
        val conn = openConnection("$baseUrl/user/starred/$owner/$repo", if (starred) "PUT" else "DELETE")
        if (starred) {
            conn.setRequestProperty("Content-Length", "0")
        }
        val code = conn.responseCode
        conn.disconnect()
        if (code !in 200..299) {
            throw RuntimeException("HTTP $code al actualizar estrella")
        }
    }

    fun createRelease(owner: String, repo: String, tag: String, name: String, body: String, prerelease: Boolean): Release {
        val json = JSONObject()
            .put("tag_name", tag.trim())
            .put("name", name.trim().ifBlank { tag.trim() })
            .put("body", body)
            .put("prerelease", prerelease)
        val r = JSONObject(request("POST", "/repos/$owner/$repo/releases", json))
        return Release(
            id = r.optLong("id", 0L),
            tagName = r.optString("tag_name", tag),
            name = r.optString("name", name),
            body = r.optString("body", ""),
            publishedAt = r.optString("published_at", "").take(10),
            isPrerelease = r.optBoolean("prerelease", prerelease),
            assets = emptyList()
        )
    }

    fun updateRelease(owner: String, repo: String, releaseId: Long, tag: String, name: String, body: String, prerelease: Boolean) {
        val json = JSONObject()
            .put("tag_name", tag.trim())
            .put("name", name.trim().ifBlank { tag.trim() })
            .put("body", body)
            .put("prerelease", prerelease)
        request("PATCH", "/repos/$owner/$repo/releases/$releaseId", json)
    }

    fun deleteRelease(owner: String, repo: String, releaseId: Long) {
        request("DELETE", "/repos/$owner/$repo/releases/$releaseId")
    }

    fun deleteReleaseAsset(owner: String, repo: String, assetId: Long) {
        request("DELETE", "/repos/$owner/$repo/releases/assets/$assetId")
    }

    fun uploadReleaseAsset(owner: String, repo: String, releaseId: Long, fileName: String, contentType: String, bytes: ByteArray) {
        val encName = URLEncoder.encode(fileName, "UTF-8").replace("+", "%20")
        val url = "https://uploads.github.com/repos/$owner/$repo/releases/$releaseId/assets?name=$encName"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 20000
            readTimeout = 120000
            setFixedLengthStreamingMode(bytes.size)
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("User-Agent", "GitLite-Android/1.0")
            setRequestProperty("Content-Type", contentType.ifBlank { "application/octet-stream" })
            if (token.isNotBlank()) {
                setRequestProperty("Authorization", "Bearer $token")
            }
        }
        conn.outputStream.use { it.write(bytes) }
        val code = conn.responseCode
        val text = readText(conn)
        conn.disconnect()
        if (code !in 200..299) {
            val msg = try { JSONObject(text).optString("message", text) } catch (_: Exception) { text }
            throw RuntimeException("HTTP $code: ${msg.ifBlank { "Error al subir asset" }}")
        }
    }

    fun listReleases(owner: String, repo: String): List<Release> {
        val arr = JSONArray(request("GET", "/repos/$owner/$repo/releases?per_page=20"))
        val out = ArrayList<Release>(arr.length())
        for (i in 0 until arr.length()) {
            val r = arr.getJSONObject(i)
            val assetsArr = r.optJSONArray("assets") ?: JSONArray()
            val assets = ArrayList<ReleaseAsset>(assetsArr.length())
            for (j in 0 until assetsArr.length()) {
                val a = assetsArr.getJSONObject(j)
                assets.add(
                    ReleaseAsset(
                        id = a.optLong("id", 0L),
                        name = a.optString("name", "asset"),
                        size = a.optLong("size", 0L),
                        downloadUrl = a.optString("browser_download_url", "")
                    )
                )
            }
            out.add(
                Release(
                    id = r.optLong("id", 0L),
                    tagName = r.optString("tag_name", ""),
                    name = r.optString("name", "").ifBlank { r.optString("tag_name", "Release") },
                    body = r.optString("body", "").let { if (it == "null") "" else it },
                    publishedAt = r.optString("published_at", "").take(10),
                    isPrerelease = r.optBoolean("prerelease", false),
                    assets = assets
                )
            )
        }
        return out
    }

    fun downloadReleaseAssetToStream(owner: String, repo: String, assetId: Long, outStream: OutputStream) {
        var currentUrl = "$baseUrl/repos/$owner/$repo/releases/assets/$assetId"
        var sendAuth = true
        for (hop in 0 until 5) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 20000
                readTimeout = 60000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "GitLite-Android/1.0")
                if (sendAuth) {
                    setRequestProperty("Accept", "application/octet-stream")
                    if (token.isNotBlank()) {
                        setRequestProperty("Authorization", "Bearer $token")
                    }
                }
            }
            val code = conn.responseCode
            if (code in 301..308) {
                val loc = conn.getHeaderField("Location") ?: throw RuntimeException("Redirección sin URL")
                conn.disconnect()
                currentUrl = loc
                sendAuth = false
                continue
            }
            if (code !in 200..299) {
                val msg = readText(conn)
                conn.disconnect()
                throw RuntimeException("HTTP $code: $msg")
            }
            BufferedInputStream(conn.inputStream).use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    outStream.write(buf, 0, n)
                }
            }
            conn.disconnect()
            return
        }
        throw RuntimeException("Demasiadas redirecciones al descargar")
    }

    fun downloadUrlToStream(urlStr: String, outStream: OutputStream) {
        var currentUrl = urlStr
        var sendAuth = currentUrl.contains("api.github.com")
        for (hop in 0 until 5) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 20000
                readTimeout = 60000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "GitLite-Android/1.0")
                if (sendAuth && token.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer $token")
                }
            }
            val code = conn.responseCode
            if (code in 301..308) {
                val loc = conn.getHeaderField("Location") ?: throw RuntimeException("Redirección sin URL")
                conn.disconnect()
                currentUrl = loc
                sendAuth = false
                continue
            }
            if (code !in 200..299) {
                val msg = readText(conn)
                conn.disconnect()
                throw RuntimeException("HTTP $code: $msg")
            }
            BufferedInputStream(conn.inputStream).use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    outStream.write(buf, 0, n)
                }
            }
            conn.disconnect()
            return
        }
        throw RuntimeException("Demasiadas redirecciones al descargar")
    }

    fun createRepo(name: String, description: String, isPrivate: Boolean, autoInit: Boolean): Repo {
        val body = JSONObject()
            .put("name", name.trim())
            .put("description", description.trim())
            .put("private", isPrivate)
            .put("auto_init", autoInit)
        return parseRepo(JSONObject(request("POST", "/user/repos", body)))
    }

    fun updateRepo(owner: String, repo: String, description: String, isPrivate: Boolean) {
        val body = JSONObject()
            .put("description", description)
            .put("private", isPrivate)
        request("PATCH", "/repos/$owner/$repo", body)
    }

    fun deleteRepo(owner: String, repo: String) {
        request("DELETE", "/repos/$owner/$repo")
    }

    fun updateRepoDescription(owner: String, repo: String, description: String) {
        val body = JSONObject().put("description", description)
        request("PATCH", "/repos/$owner/$repo", body)
    }

    fun renameRepo(owner: String, repo: String, newName: String) {
        request("PATCH", "/repos/$owner/$repo", JSONObject().put("name", newName.trim()))
    }

    fun setDefaultBranch(owner: String, repo: String, branch: String) {
        request("PATCH", "/repos/$owner/$repo", JSONObject().put("default_branch", branch.trim()))
    }

    fun translateText(text: String, targetLang: String): String {
        if (text.isBlank()) return ""
        val q = URLEncoder.encode(text.take(1500), "UTF-8")
        val url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$targetLang&dt=t&q=$q"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10000
            readTimeout = 15000
            setRequestProperty("User-Agent", "Mozilla/5.0")
        }
        val code = conn.responseCode
        val raw = readText(conn)
        conn.disconnect()
        if (code !in 200..299) throw RuntimeException("HTTP $code")
        val outer = JSONArray(raw).getJSONArray(0)
        val sb = StringBuilder()
        for (i in 0 until outer.length()) {
            sb.append(outer.getJSONArray(i).getString(0))
        }
        return sb.toString()
    }

    fun getReadme(owner: String, repo: String): String {
        val o = JSONObject(request("GET", "/repos/$owner/$repo/readme"))
        val b64 = o.optString("content", "").replace("\n", "").replace("\r", "")
        if (b64.isEmpty()) return ""
        return String(Base64.decode(b64, Base64.DEFAULT), StandardCharsets.UTF_8)
    }

    fun getLanguages(owner: String, repo: String): List<Pair<String, Long>> {
        val o = JSONObject(request("GET", "/repos/$owner/$repo/languages"))
        val out = ArrayList<Pair<String, Long>>()
        val keys = o.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            out.add(k to o.optLong(k, 0L))
        }
        out.sortByDescending { it.second }
        return out
    }

    fun listContents(owner: String, repo: String, path: String, branch: String): List<ContentItem> {
        val encPath = encodePath(path)
        val suffix = if (encPath.isEmpty()) "" else "/$encPath"
        val encBranch = URLEncoder.encode(branch, "UTF-8")
        val raw = request("GET", "/repos/$owner/$repo/contents$suffix?ref=$encBranch")
        val arr = JSONArray(raw)
        val out = ArrayList<ContentItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(
                ContentItem(
                    name = o.optString("name", ""),
                    path = o.optString("path", ""),
                    type = o.optString("type", "file"),
                    sha = o.optString("sha", ""),
                    size = o.optLong("size", 0L)
                )
            )
        }
        out.sortWith(compareBy<ContentItem> { if (it.type == "dir") 0 else 1 }.thenBy { it.name.lowercase() })
        return out
    }

    fun getFileContent(owner: String, repo: String, path: String, branch: String): FileContent {
        val encPath = encodePath(path)
        val encBranch = URLEncoder.encode(branch, "UTF-8")
        val o = JSONObject(request("GET", "/repos/$owner/$repo/contents/$encPath?ref=$encBranch"))
        val sha = o.optString("sha", "")
        val b64 = o.optString("content", "").replace("\n", "").replace("\r", "")
        val bytes = if (b64.isEmpty()) ByteArray(0) else Base64.decode(b64, Base64.DEFAULT)
        return FileContent(path = path, sha = sha, text = String(bytes, StandardCharsets.UTF_8))
    }

    fun listForksRaw(owner: String, repo: String): String =
        request("GET", "/repos/$owner/$repo/forks?per_page=50&sort=newest")

    fun deleteFile(owner: String, repo: String, path: String, branch: String, sha: String) {
        val encPath = encodePath(path)
        val body = JSONObject()
            .put("message", "Borrar $path desde GitLite")
            .put("sha", sha)
            .put("branch", branch)
        request("DELETE", "/repos/$owner/$repo/contents/$encPath", body)
    }

    fun putFile(owner: String, repo: String, path: String, branch: String, message: String, contentBytes: ByteArray, sha: String?) {
        val encPath = encodePath(path)
        val body = JSONObject()
            .put("message", message.ifBlank { "Update $path" })
            .put("content", Base64.encodeToString(contentBytes, Base64.NO_WRAP))
            .put("branch", branch)
        if (!sha.isNullOrBlank()) {
            body.put("sha", sha)
        }
        request("PUT", "/repos/$owner/$repo/contents/$encPath", body)
    }

    // Rama aparte para las imágenes/videos de releases: no ensucia main ni aparece en Assets
    fun cancelRun(owner: String, repo: String, runId: Long) {
        request("POST", "/repos/$owner/$repo/actions/runs/$runId/cancel", JSONObject())
    }

    // Crea la rama "build" (con su workflow) la primera vez. Sube ahí el zip como source.zip, no a la rama principal.
    fun ensureBuildBranch(owner: String, repo: String, baseBranch: String, branch: String) {
        var exists = true
        try {
            request("GET", "/repos/$owner/$repo/git/ref/heads/$branch")
        } catch (e: Exception) {
            exists = false
        }
        if (!exists) {
            val sha = JSONObject(request("GET", "/repos/$owner/$repo/git/ref/heads/$baseBranch"))
                .getJSONObject("object").getString("sha")
            request("POST", "/repos/$owner/$repo/git/refs",
                JSONObject().put("ref", "refs/heads/$branch").put("sha", sha))
        }
        // Siempre actualiza el workflow para que coincida con esta versión de la app
        val wfPath = ".github/workflows/gitlite-build.yml"
        val wfSha = tryGetFileSha(owner, repo, wfPath, branch)
        putFile(owner, repo, wfPath, branch, "Workflow de compilación [skip ci]",
            BUILD_WORKFLOW_YAML.toByteArray(), wfSha)
    }

    fun uploadReleaseMedia(owner: String, repo: String, baseBranch: String, path: String, bytes: ByteArray) {
        val branch = "release-media"
        try {
            request("GET", "/repos/$owner/$repo/git/ref/heads/$branch")
        } catch (e: Exception) {
            val sha = JSONObject(request("GET", "/repos/$owner/$repo/git/ref/heads/$baseBranch"))
                .getJSONObject("object").getString("sha")
            request("POST", "/repos/$owner/$repo/git/refs",
                JSONObject().put("ref", "refs/heads/$branch").put("sha", sha))
        }
        putFile(owner, repo, path, branch, "Media de release [skip ci]", bytes, null)
    }

    fun tryGetFileSha(owner: String, repo: String, path: String, branch: String): String? {
        return try {
            val encPath = encodePath(path)
            val encBranch = URLEncoder.encode(branch, "UTF-8")
            val o = JSONObject(request("GET", "/repos/$owner/$repo/contents/$encPath?ref=$encBranch"))
            o.optString("sha", "").ifBlank { null }
        } catch (_: Exception) {
            null
        }
    }

    fun deleteFile(owner: String, repo: String, path: String, branch: String, sha: String, message: String) {
        val encPath = encodePath(path)
        val body = JSONObject()
            .put("message", message.ifBlank { "Delete $path" })
            .put("sha", sha)
            .put("branch", branch)
        request("DELETE", "/repos/$owner/$repo/contents/$encPath", body)
    }

    fun listRuns(owner: String, repo: String): List<WorkflowRun> {
        val o = JSONObject(request("GET", "/repos/$owner/$repo/actions/runs?per_page=20"))
        val arr = o.optJSONArray("workflow_runs") ?: JSONArray()
        val out = ArrayList<WorkflowRun>(arr.length())
        for (i in 0 until arr.length()) {
            val r = arr.getJSONObject(i)
            out.add(
                WorkflowRun(
                    id = r.optLong("id", 0L),
                    name = r.optString("name", "Workflow"),
                    status = r.optString("status", ""),
                    conclusion = r.optString("conclusion", "").let { if (it == "null") "" else it },
                    branch = r.optString("head_branch", ""),
                    createdAt = r.optString("created_at", "").replace("T", " ").take(16),
                    updatedAt = r.optString("updated_at", ""),
                    rawCreatedAt = r.optString("created_at", ""),
                    title = r.optString("display_title", ""),
                    number = r.optInt("run_number", 0)
                )
            )
        }
        return out
    }

    fun getRepoInfo(owner: String, repo: String): JSONObject =
        JSONObject(request("GET", "/repos/$owner/$repo"))

    fun deleteRun(owner: String, repo: String, runId: Long) {
        request("DELETE", "/repos/$owner/$repo/actions/runs/$runId")
    }

    fun getJobsJson(owner: String, repo: String, runId: Long): JSONArray =
        JSONObject(request("GET", "/repos/$owner/$repo/actions/runs/$runId/jobs?per_page=50"))
            .optJSONArray("jobs") ?: JSONArray()

    fun rerunWorkflow(owner: String, repo: String, runId: Long) {
        request("POST", "/repos/$owner/$repo/actions/runs/$runId/rerun", JSONObject())
    }

    fun listJobs(owner: String, repo: String, runId: Long): List<WorkflowJob> {
        val o = JSONObject(request("GET", "/repos/$owner/$repo/actions/runs/$runId/jobs"))
        val arr = o.optJSONArray("jobs") ?: JSONArray()
        val out = ArrayList<WorkflowJob>(arr.length())
        for (i in 0 until arr.length()) {
            val j = arr.getJSONObject(i)
            out.add(
                WorkflowJob(
                    id = j.optLong("id", 0L),
                    name = j.optString("name", "Job"),
                    status = j.optString("status", ""),
                    conclusion = j.optString("conclusion", "").let { if (it == "null") "" else it }
                )
            )
        }
        return out
    }

    fun downloadJobLogs(owner: String, repo: String, jobId: Long): String {
        val bytes = downloadWithRedirect("$baseUrl/repos/$owner/$repo/actions/jobs/$jobId/logs")
        return String(bytes, StandardCharsets.UTF_8)
    }

    fun listArtifacts(owner: String, repo: String, runId: Long): List<Artifact> {
        val o = JSONObject(request("GET", "/repos/$owner/$repo/actions/runs/$runId/artifacts"))
        val arr = o.optJSONArray("artifacts") ?: JSONArray()
        val out = ArrayList<Artifact>(arr.length())
        for (i in 0 until arr.length()) {
            val a = arr.getJSONObject(i)
            out.add(
                Artifact(
                    id = a.optLong("id", 0L),
                    name = a.optString("name", "artifact"),
                    sizeInBytes = a.optLong("size_in_bytes", 0L)
                )
            )
        }
        return out
    }

    fun downloadArtifactToStream(owner: String, repo: String, artifactId: Long, outStream: OutputStream) {
        var urlStr = "$baseUrl/repos/$owner/$repo/actions/artifacts/$artifactId/zip"
        var sendAuth = true
        for (hop in 0 until 5) {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 20000
                readTimeout = 60000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "GitLite-Android/1.0")
                if (sendAuth) {
                    setRequestProperty("Authorization", "Bearer $token")
                    setRequestProperty("Accept", "application/vnd.github+json")
                }
            }
            val code = conn.responseCode
            if (code in 301..308) {
                val loc = conn.getHeaderField("Location") ?: throw RuntimeException("Redirección sin URL")
                conn.disconnect()
                urlStr = loc
                sendAuth = false
                continue
            }
            if (code !in 200..299) {
                val msg = readText(conn)
                conn.disconnect()
                throw RuntimeException("HTTP $code: $msg")
            }
            BufferedInputStream(conn.inputStream).use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    outStream.write(buf, 0, n)
                }
            }
            conn.disconnect()
            return
        }
        throw RuntimeException("Demasiadas redirecciones al descargar")
    }

    private fun downloadWithRedirect(initialUrl: String): ByteArray {
        var urlStr = initialUrl
        var sendAuth = true
        for (hop in 0 until 5) {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15000
                readTimeout = 40000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "GitLite-Android/1.0")
                if (sendAuth) {
                    setRequestProperty("Authorization", "Bearer $token")
                    setRequestProperty("Accept", "application/vnd.github+json")
                }
            }
            val code = conn.responseCode
            if (code in 301..308) {
                val loc = conn.getHeaderField("Location") ?: throw RuntimeException("Redirección sin URL")
                conn.disconnect()
                urlStr = loc
                sendAuth = false
                continue
            }
            if (code !in 200..299) {
                val msg = readText(conn)
                conn.disconnect()
                throw RuntimeException("HTTP $code: $msg")
            }
            val out = ByteArrayOutputStream()
            BufferedInputStream(conn.inputStream).use { input ->
                val buf = ByteArray(8 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                }
            }
            conn.disconnect()
            return out.toByteArray()
        }
        throw RuntimeException("Demasiadas redirecciones")
    }
}
