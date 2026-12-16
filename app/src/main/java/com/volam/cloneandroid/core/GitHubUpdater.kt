package com.volam.cloneandroid.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.volam.cloneandroid.BuildConfig
import com.volam.cloneandroid.data.DEFAULT_GITHUB_REPO
import com.volam.cloneandroid.inject.JsScripts
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

class GitHubUpdater(
    private val context: Context,
    private val repoGetter: () -> String,
    private val branchGetter: () -> String
) {
    companion object {
        private val SEMVER_RE = Regex("^v?(\\d+)\\.(\\d+)\\.(\\d+)", RegexOption.IGNORE_CASE)

        fun compareSemver(a: String, b: String): Int? {
            val mA = SEMVER_RE.find(a.trim()) ?: return null
            val mB = SEMVER_RE.find(b.trim()) ?: return null
            for (i in 1..3) {
                val nA = mA.groupValues[i].toIntOrNull() ?: return null
                val nB = mB.groupValues[i].toIntOrNull() ?: return null
                if (nA != nB) return if (nA > nB) 1 else -1
            }
            return 0
        }

        fun evaluateReleaseUpdate(remoteTag: String, currentVer: String, currentTag: String): Boolean {
            val cleanRemote = remoteTag.trim()
            if (cleanRemote.isEmpty()) return false
            if (cleanRemote == currentTag.trim() || cleanRemote.removePrefix("v") == currentVer.trim()) {
                return false
            }
            val cmp = compareSemver(cleanRemote, currentVer) ?: return (cleanRemote != currentTag.trim())
            return cmp > 0
        }

        private val TAG_FROM_LOC_RE = Regex("/releases/tag/([^/?#]+)", RegexOption.IGNORE_CASE)
        private val HREF_ASSET_RE = Regex("href\\s*=\\s*[\"']([^\"']*/releases/download/[^\"']+)[\"']", RegexOption.IGNORE_CASE)

        fun extractTagFromLocation(location: String): String {
            val m = TAG_FROM_LOC_RE.find(location.trim()) ?: return ""
            return try {
                java.net.URLDecoder.decode(m.groupValues[1], "UTF-8").trim()
            } catch (_: Exception) {
                m.groupValues[1].trim()
            }
        }

        fun extractWebReleaseAssets(html: String, repo: String, tag: String): Map<String, String> {
            var apkUrl = ""
            var apkName = ""
            var jsUrl = ""
            var jsName = ""
            for (m in HREF_ASSET_RE.findAll(html)) {
                val rawHref = m.groupValues[1].trim()
                val absUrl = if (rawHref.startsWith("http", ignoreCase = true)) {
                    rawHref
                } else {
                    "https://github.com${if (rawHref.startsWith("/")) "" else "/"}$rawHref"
                }
                val fileName = try {
                    java.net.URLDecoder.decode(absUrl.substringBefore('?').substringAfterLast('/'), "UTF-8")
                } catch (_: Exception) {
                    absUrl.substringBefore('?').substringAfterLast('/')
                }
                if (fileName.endsWith(".apk", ignoreCase = true) && apkUrl.isEmpty()) {
                    apkUrl = absUrl
                    apkName = fileName
                } else if (fileName.equals("js-bundle.zip", ignoreCase = true) && jsUrl.isEmpty()) {
                    jsUrl = absUrl
                    jsName = fileName
                }
            }
            if (apkUrl.isEmpty() && jsUrl.isEmpty() && tag.isNotBlank()) {
                val encTag = try { java.net.URLEncoder.encode(tag, "UTF-8").replace("+", "%20") } catch (_: Exception) { tag }
                val cleanVer = tag.removePrefix("v").removePrefix("V")
                apkUrl = "https://github.com/$repo/releases/download/$encTag/CloneAndroid-v$cleanVer.apk"
                apkName = "CloneAndroid-v$cleanVer.apk"
            }
            return mapOf("apkUrl" to apkUrl, "apkName" to apkName, "jsUrl" to jsUrl, "jsName" to jsName)
        }
    }

    private val metaFile = File(context.filesDir, "js-override/meta.json")
    private val jsOverrideFile = File(context.filesDir, "js-override/autopilot-template.js")

    @Volatile
    private var cachedAtMs: Long = 0L

    @Volatile
    private var cachedRemote: JSONObject = JSONObject()

    private fun readInstalledMeta(): JSONObject {
        if (metaFile.exists()) {
            try {
                return JSONObject(metaFile.readText(Charsets.UTF_8))
            } catch (_: Exception) {}
        }
        return JSONObject()
    }

    private fun writeInstalledMeta(meta: JSONObject) {
        metaFile.parentFile?.mkdirs()
        metaFile.writeText(meta.toString(2), Charsets.UTF_8)
    }

    private fun httpGetString(
        urlStr: String,
        timeoutMs: Int = 10_000,
        accept: String = "application/vnd.github+json",
        followRedirects: Boolean = true
    ): Pair<Int, String> {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            instanceFollowRedirects = followRedirects
            setRequestProperty("Accept", accept)
            setRequestProperty("User-Agent", "CloneAndroid-Updater/${BuildConfig.VERSION_NAME}")
        }
        return try {
            val code = conn.responseCode
            if (!followRedirects && code in 300..399) {
                return code to (conn.getHeaderField("Location") ?: "")
            }
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: ByteArrayInputStream(ByteArray(0)))
            val body = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            code to body
        } finally {
            conn.disconnect()
        }
    }

    private fun httpGetBytes(urlStr: String, timeoutMs: Int = 60_000): ByteArray {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/octet-stream")
            setRequestProperty("User-Agent", "CloneAndroid-Updater/${BuildConfig.VERSION_NAME}")
        }
        return try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Tải gói GitHub thất bại (HTTP $code)")
            }
            conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }

    fun getStatus(forceRemote: Boolean = false): JSONObject {
        JsScripts.clearStaleOverrideIfApkUpgraded(context)
        val repo = repoGetter().trim().ifBlank { DEFAULT_GITHUB_REPO }
        val branch = branchGetter().trim().ifBlank { "main" }
        val instMeta = readInstalledMeta()
        val curVer = BuildConfig.VERSION_NAME
        val savedTag = instMeta.optString("releaseTag", "")
        val sameApkMeta = instMeta.optInt("apkVersionCode", 0) == BuildConfig.VERSION_CODE
        val curTag = if (sameApkMeta && savedTag.isNotEmpty() && (compareSemver(savedTag, curVer) ?: -1) >= 0) {
            savedTag
        } else {
            "v$curVer"
        }
        val curSha = if (sameApkMeta) instMeta.optString("commitSha", "") else ""
        val curJsVer = if (sameApkMeta) instMeta.optString("jsBuildId", curVer) else curVer

        val now = System.currentTimeMillis()
        if (forceRemote || now - cachedAtMs >= 15 * 60_000L || !cachedRemote.has("githubTargetId")) {
            cachedRemote = checkGithubRemote(repo, branch, curVer, curTag, curSha)
            cachedAtMs = now
        }

        return JSONObject().apply {
            put("isAndroid", true)
            put("isPortable", true)
            put("currentVersion", curVer)
            put("currentBuildId", curJsVer)
            put("currentReleaseTag", curTag)
            put("currentCommitSha", curSha)
            put("githubRepo", repo)
            put("githubBranch", branch)
            put("hasStagedUpdate", false)
            put("hasSourceChanges", false)
            put("canBuildFromSource", false)
            put("hasGithubUpdate", cachedRemote.optBoolean("hasGithubUpdate", false))
            put("githubSource", cachedRemote.optString("githubSource", "none"))
            put("githubTargetId", cachedRemote.opt("githubTargetId") ?: JSONObject.NULL)
            put("githubAssetName", cachedRemote.optString("githubAssetName", ""))
            put("githubDownloadUrl", cachedRemote.optString("githubDownloadUrl", ""))
            put("githubNotes", cachedRemote.optString("githubNotes", ""))
            put("githubError", cachedRemote.optString("githubError", ""))
        }
    }

    private fun checkGithubRemote(
        repo: String,
        branch: String,
        curVer: String,
        curTag: String,
        curSha: String
    ): JSONObject {
        val out = JSONObject().apply {
            put("hasGithubUpdate", false)
            put("githubSource", "none")
            put("githubTargetId", JSONObject.NULL)
            put("githubAssetName", "")
            put("githubDownloadUrl", "")
            put("githubNotes", "")
            put("githubError", "")
        }

        var releaseErr = ""
        try {
            val (code, body) = httpGetString("https://api.github.com/repos/$repo/releases/latest")
            if (code in 200..299) {
                val rel = JSONObject(body)
                val tag = rel.optString("tag_name", "").trim()
                val assets = rel.optJSONArray("assets")
                var apkUrl = ""
                var apkName = ""
                var jsUrl = ""
                var jsName = ""
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.optJSONObject(i) ?: continue
                        val nm = a.optString("name", "")
                        val dl = a.optString("browser_download_url", "")
                        if (nm.endsWith(".apk", ignoreCase = true) && apkUrl.isEmpty()) {
                            apkUrl = dl
                            apkName = nm
                        } else if (nm.equals("js-bundle.zip", ignoreCase = true) && jsUrl.isEmpty()) {
                            jsUrl = dl
                            jsName = nm
                        }
                    }
                }
                if (evaluateReleaseUpdate(tag, curVer, curTag) && (apkUrl.isNotEmpty() || jsUrl.isNotEmpty())) {
                    val useApk = apkUrl.isNotEmpty()
                    out.put("hasGithubUpdate", true)
                    out.put("githubSource", if (useApk) "apk" else "js_bundle")
                    out.put("githubTargetId", tag)
                    out.put("githubDownloadUrl", if (useApk) apkUrl else jsUrl)
                    out.put("githubAssetName", if (useApk) apkName else jsName)
                    out.put("githubNotes", rel.optString("name", tag))
                    return out
                }
                // Release exists and current version is up-to-date or newer: never fall through to branch commits!
                return out
            } else if (code != 404) {
                releaseErr = "GitHub Release HTTP $code"
            }
        } catch (err: Exception) {
            releaseErr = err.message ?: "Lỗi kết nối GitHub Release"
        }

        // Web redirect + expanded_assets fallback when api.github.com returns 403/429 rate-limit or fails
        try {
            val (wCode, locOrBody) = httpGetString(
                "https://github.com/$repo/releases/latest",
                timeoutMs = 10_000,
                accept = "text/html",
                followRedirects = false
            )
            val tag = if (wCode in 300..399) extractTagFromLocation(locOrBody) else extractTagFromLocation(locOrBody)
            if (tag.isNotEmpty()) {
                if (!evaluateReleaseUpdate(tag, curVer, curTag)) {
                    return out
                }
                val encTag = try { java.net.URLEncoder.encode(tag, "UTF-8").replace("+", "%20") } catch (_: Exception) { tag }
                val expHtml = try {
                    val (eCode, eBody) = httpGetString("https://github.com/$repo/releases/expanded_assets/$encTag", 10_000, "text/html", true)
                    if (eCode in 200..299) eBody else ""
                } catch (_: Exception) { "" }
                val parsed = extractWebReleaseAssets(expHtml, repo, tag)
                val apkUrl = parsed["apkUrl"].orEmpty()
                val apkName = parsed["apkName"].orEmpty()
                val jsUrl = parsed["jsUrl"].orEmpty()
                val jsName = parsed["jsName"].orEmpty()
                if (apkUrl.isNotEmpty() || jsUrl.isNotEmpty()) {
                    val useApk = apkUrl.isNotEmpty()
                    out.put("hasGithubUpdate", true)
                    out.put("githubSource", if (useApk) "apk" else "js_bundle")
                    out.put("githubTargetId", tag)
                    out.put("githubDownloadUrl", if (useApk) apkUrl else jsUrl)
                    out.put("githubAssetName", if (useApk) apkName else jsName)
                    out.put("githubNotes", "Clone Android pages.dev $tag")
                    return out
                }
            }
        } catch (_: Exception) {}

        // Branch commit fallback for hot JS update
        try {
            val (cCode, cBody) = httpGetString("https://api.github.com/repos/$repo/commits/$branch")
            if (cCode in 200..299) {
                val com = JSONObject(cBody)
                val sha = com.optString("sha", "").trim()
                if (sha.isNotEmpty() && curSha.isNotEmpty() && sha != curSha) {
                    val msg = com.optJSONObject("commit")?.optString("message", "")?.lineSequence()?.firstOrNull() ?: sha.take(7)
                    out.put("hasGithubUpdate", true)
                    out.put("githubSource", "branch_js")
                    out.put("githubTargetId", "gh-${sha.take(7)}")
                    out.put("githubCommitSha", sha)
                    out.put("githubDownloadUrl", "https://api.github.com/repos/$repo/zipball/$branch")
                    out.put("githubAssetName", "$branch.zip")
                    out.put("githubNotes", msg)
                    return out
                }
                if (curSha.isEmpty() && sha.isNotEmpty()) {
                    // Stamp baseline commit SHA on first check
                    val meta = readInstalledMeta()
                    meta.put("commitSha", sha)
                    writeInstalledMeta(meta)
                }
            } else if (releaseErr.isNotEmpty()) {
                out.put("githubError", releaseErr)
            }
        } catch (err: Exception) {
            out.put("githubError", releaseErr.ifBlank { err.message ?: "Không kết nối được GitHub" })
        }

        return out
    }

    fun applyUpdate(): JSONObject {
        val st = getStatus(forceRemote = true)
        if (!st.optBoolean("hasGithubUpdate", false)) {
            throw IllegalStateException(
                st.optString("githubError", "").ifBlank { "Đang chạy bản mới nhất trên GitHub." }
            )
        }
        val source = st.optString("githubSource", "")
        val dlUrl = st.optString("githubDownloadUrl", "")
        val targetId = st.optString("githubTargetId", "")

        if (source == "apk") {
            val bytes = httpGetBytes(dlUrl, 120_000)
            val apkFile = File(context.cacheDir, "CloneAndroid-update.apk")
            FileOutputStream(apkFile).use { it.write(bytes) }
            val uri: Uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            return JSONObject().apply {
                put("ok", true)
                put("mode", "apk_installer_launched")
                put("restarting", false)
                put("message", "Đã tải xong bản APK $targetId. Hãy bấm Cài đặt trên hộp thoại hệ thống.")
            }
        }

        // Hot JS update (`js_bundle` or `branch_js`)
        val zipBytes = httpGetBytes(dlUrl, 60_000)
        var updatedJs: String? = null
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val name = entry.name.replace('\\', '/')
                if (!entry.isDirectory && name.endsWith("autopilot-template.js")) {
                    updatedJs = zis.readBytes().toString(Charsets.UTF_8)
                    break
                }
                entry = zis.nextEntry
            }
        }
        val content = updatedJs ?: throw IllegalStateException("Không tìm thấy autopilot-template.js trong gói cập nhật GitHub.")
        jsOverrideFile.parentFile?.mkdirs()
        jsOverrideFile.writeText(content, Charsets.UTF_8)
        JsScripts.invalidateTemplateCache()

        val meta = readInstalledMeta()
        meta.put("apkVersionCode", BuildConfig.VERSION_CODE)
        meta.put("jsBuildId", targetId)
        if (source == "js_bundle") meta.put("releaseTag", targetId)
        cachedRemote.optString("githubCommitSha", "").takeIf { it.isNotEmpty() }?.let { meta.put("commitSha", it) }
        writeInstalledMeta(meta)
        cachedAtMs = 0L

        return JSONObject().apply {
            put("ok", true)
            put("mode", "js_hot_updated")
            put("restarting", false)
            put("message", "Đã cập nhật nóng lõi AutoPilot ($targetId) từ GitHub! Hãy Dừng & Chạy lại các tab để áp dụng ngay.")
        }
    }
}
