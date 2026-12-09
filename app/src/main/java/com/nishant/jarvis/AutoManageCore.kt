package com.nishant.jarvis

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * v0.9.5 Autonomous App & Website Management Core for FRIDAY AI.
 *
 * Design guarantees:
 * 1. Preserves an immutable original copy (`original/`) of both AutoCut Studio source and website.
 * 2. Every mutation first saves a timestamped backup snapshot (`backups/<ts>/`) enabling 1-tap rollback.
 * 3. Approved updates apply IN-PLACE to existing working project files (no duplicate "-2" copies).
 * 4. Strict ApprovalGate blocks applying code edits, syncing to CodeAssist, triggering CI builds,
 *    or publishing/exporting website updates unless explicit user approval is recorded.
 * 5. Zero secrets hardcoded: Site Admin Key and GitHub PAT live only in private SharedPreferences.
 */
object AutoManageCore {
    const val DEFAULT_SITE_URL = "https://autocutstudio.sites.tab.bot"
    const val ASSET_SOURCE_ZIP = "projects/autocut_v080_source.zip"
    const val ASSET_SITE_ZIP = "projects/autocut_site_v080.zip"
    const val PROJECT_ID = "autocut_studio"
    const val PROJECT_PKG = "com.nishant.bolcut"
    private const val PREFS = "friday_auto_manage_v095"

    // ------------------------------------------------------------------ Models
    enum class ProposalStatus { PENDING_APPROVAL, APPROVED, REJECTED, APPLIED, ROLLED_BACK }

    data class ReviewItem(
        val rating: Int,
        val text: String,
        val broken: String = "",
        val name: String = "Anonymous",
        val device: String = "",
        val country: String = "",
        val date: String = ""
    )

    data class DownloadItem(
        val name: String,
        val contact: String,
        val version: String,
        val device: String,
        val country: String,
        val createdAt: String
    )

    data class MonitorSnapshot(
        val siteUrl: String,
        val httpStatus: Int,
        val latencyMs: Long,
        val liveVersion: String,
        val hasAdminStats: Boolean,
        val visitsTotal: Int,
        val signupsTotal: Int,
        val downloadsTotal: Int,
        val downloadsUnique: Int,
        val feedbackTotal: Int,
        val avgRating: Double?,
        val reviews: List<ReviewItem>,
        val downloads: List<DownloadItem>,
        val error: String? = null,
        val fetchedAt: Long = System.currentTimeMillis()
    )

    data class FileEdit(
        val relativePath: String,
        val summary: String,
        val beforeSnippet: String,
        val afterSnippet: String,
        val fullReplacement: String? = null
    )

    data class SiteUpdateSpec(
        val version: String,
        val changelog: String,
        val description: String,
        val apkDownloadUrl: String
    )

    data class UpdateProposal(
        val id: String,
        val title: String,
        val summary: String,
        val bugsFound: List<String>,
        val improvements: List<String>,
        val newVersion: String,
        val changelog: String,
        val fileEdits: List<FileEdit>,
        val siteUpdate: SiteUpdateSpec?,
        val status: ProposalStatus = ProposalStatus.PENDING_APPROVAL,
        val createdAt: Long = System.currentTimeMillis(),
        val approvedAt: Long? = null,
        val approvalNote: String? = null
    ) {
        fun toJson(): JSONObject = JSONObject().apply {
            put("id", id)
            put("title", title)
            put("summary", summary)
            put("bugsFound", JSONArray(bugsFound))
            put("improvements", JSONArray(improvements))
            put("newVersion", newVersion)
            put("changelog", changelog)
            put("status", status.name)
            put("createdAt", createdAt)
            if (approvedAt != null) put("approvedAt", approvedAt)
            if (approvalNote != null) put("approvalNote", approvalNote)
            put("fileEdits", JSONArray().apply {
                fileEdits.forEach { e ->
                    put(JSONObject().apply {
                        put("relativePath", e.relativePath)
                        put("summary", e.summary)
                        put("beforeSnippet", e.beforeSnippet)
                        put("afterSnippet", e.afterSnippet)
                        if (e.fullReplacement != null) put("fullReplacement", e.fullReplacement)
                    })
                }
            })
            if (siteUpdate != null) {
                put("siteUpdate", JSONObject().apply {
                    put("version", siteUpdate.version)
                    put("changelog", siteUpdate.changelog)
                    put("description", siteUpdate.description)
                    put("apkDownloadUrl", siteUpdate.apkDownloadUrl)
                })
            }
        }

        companion object {
            fun fromJson(o: JSONObject): UpdateProposal {
                fun arr(k: String): List<String> {
                    val a = o.optJSONArray(k) ?: return emptyList()
                    return (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }
                }
                val editsArr = o.optJSONArray("fileEdits") ?: JSONArray()
                val edits = (0 until editsArr.length()).mapNotNull { i ->
                    val eo = editsArr.optJSONObject(i) ?: return@mapNotNull null
                    FileEdit(
                        relativePath = eo.optString("relativePath"),
                        summary = eo.optString("summary"),
                        beforeSnippet = eo.optString("beforeSnippet"),
                        afterSnippet = eo.optString("afterSnippet"),
                        fullReplacement = eo.optString("fullReplacement").takeIf { it.isNotBlank() }
                    )
                }
                val su = o.optJSONObject("siteUpdate")?.let {
                    SiteUpdateSpec(
                        version = it.optString("version"),
                        changelog = it.optString("changelog"),
                        description = it.optString("description"),
                        apkDownloadUrl = it.optString("apkDownloadUrl")
                    )
                }
                val st = try { ProposalStatus.valueOf(o.optString("status", "PENDING_APPROVAL")) } catch (_: Exception) { ProposalStatus.PENDING_APPROVAL }
                return UpdateProposal(
                    id = o.optString("id", "prop_" + System.currentTimeMillis()),
                    title = o.optString("title", "AutoCut Update Proposal"),
                    summary = o.optString("summary"),
                    bugsFound = arr("bugsFound"),
                    improvements = arr("improvements"),
                    newVersion = o.optString("newVersion", "0.8.1"),
                    changelog = o.optString("changelog"),
                    fileEdits = edits,
                    siteUpdate = su,
                    status = st,
                    createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                    approvedAt = if (o.has("approvedAt")) o.optLong("approvedAt") else null,
                    approvalNote = o.optString("approvalNote").takeIf { it.isNotBlank() }
                )
            }
        }
    }

    data class BackupEntry(
        val id: String,
        val scope: String, // "source" or "site"
        val label: String,
        val createdAt: Long,
        val fileCount: Int,
        val path: File
    )

    data class ValidationReport(
        val passed: Boolean,
        val filesChecked: Int,
        val errors: List<String>,
        val warnings: List<String>
    )

    // ------------------------------------------------------------------ Strict Approval Gate
    object ApprovalGate {
        fun requireApproved(proposal: UpdateProposal?, actionName: String) {
            if (proposal == null) {
                throw IllegalStateException("Blocked ($actionName): No proposal selected. Create & explicitly approve a proposal first.")
            }
            if (proposal.status != ProposalStatus.APPROVED || proposal.approvedAt == null) {
                throw IllegalStateException("Blocked ($actionName): Proposal '${proposal.title}' is ${proposal.status}. Explicit user approval is required.")
            }
        }

        fun approve(proposal: UpdateProposal, note: String = "Approved by Nishant"): UpdateProposal =
            proposal.copy(
                status = ProposalStatus.APPROVED,
                approvedAt = System.currentTimeMillis(),
                approvalNote = note
            )

        fun reject(proposal: UpdateProposal, reason: String = "Rejected by user"): UpdateProposal =
            proposal.copy(
                status = ProposalStatus.REJECTED,
                approvedAt = null,
                approvalNote = reason
            )
    }

    // ------------------------------------------------------------------ Settings (no hardcoded keys)
    private fun sp(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun siteUrl(ctx: Context): String = sp(ctx).getString("site_url", DEFAULT_SITE_URL)?.trim().orEmpty().ifBlank { DEFAULT_SITE_URL }
    fun setSiteUrl(ctx: Context, url: String) = sp(ctx).edit().putString("site_url", url.trim().trimEnd('/').ifBlank { DEFAULT_SITE_URL }).apply()

    // v1.69 Karen OS: secrets live in the encrypted SecurityService store, never in plain prefs
    fun adminKey(ctx: Context): String = com.nishant.jarvis.os.SecurityService.secret(ctx, com.nishant.jarvis.os.SecurityService.AM_ADMIN_KEY)
    fun setAdminKey(ctx: Context, key: String) = com.nishant.jarvis.os.SecurityService.setSecret(ctx, com.nishant.jarvis.os.SecurityService.AM_ADMIN_KEY, key)

    fun githubRepo(ctx: Context): String = sp(ctx).getString("gh_repo", "")?.trim().orEmpty() // owner/repo
    fun setGithubRepo(ctx: Context, repo: String) = sp(ctx).edit().putString("gh_repo", repo.trim()).apply()

    fun githubSiteRepo(ctx: Context): String = sp(ctx).getString("gh_site_repo", "")?.trim().orEmpty() // owner/site-repo
    fun setGithubSiteRepo(ctx: Context, repo: String) = sp(ctx).edit().putString("gh_site_repo", repo.trim()).apply()

    fun githubToken(ctx: Context): String = com.nishant.jarvis.os.SecurityService.secret(ctx, com.nishant.jarvis.os.SecurityService.AM_GH_TOKEN)
    fun setGithubToken(ctx: Context, token: String) = com.nishant.jarvis.os.SecurityService.setSecret(ctx, com.nishant.jarvis.os.SecurityService.AM_GH_TOKEN, token)

    fun githubBranch(ctx: Context): String = sp(ctx).getString("gh_branch", "main")?.trim().orEmpty().ifBlank { "main" }
    fun setGithubBranch(ctx: Context, branch: String) = sp(ctx).edit().putString("gh_branch", branch.trim().ifBlank { "main" }).apply()

    // ------------------------------------------------------------------ Workspace & Backups
    fun workspaceRoot(ctx: Context): File = File(ctx.filesDir, "auto_manage/$PROJECT_ID").apply { mkdirs() }
    fun exportRoot(ctx: Context): File = File(File(ctx.filesDir, "autoedit"), "automanage_export").apply { mkdirs() }

    fun originalSourceDir(root: File): File = File(root, "original/source")
    fun workingSourceDir(root: File): File = File(root, "working/source")
    fun originalSiteDir(root: File): File = File(root, "original/site")
    fun workingSiteDir(root: File): File = File(root, "working/site")
    fun backupsDir(root: File, scope: String): File = File(root, "backups/$scope").apply { mkdirs() }

    fun ensureWorkspaceInitialized(ctx: Context): File {
        val root = workspaceRoot(ctx)
        val origSrc = originalSourceDir(root)
        val workSrc = workingSourceDir(root)
        if (!origSrc.exists() || (origSrc.list()?.isEmpty() != false)) {
            origSrc.mkdirs()
            extractAssetZip(ctx, ASSET_SOURCE_ZIP, origSrc)
        }
        if (!workSrc.exists() || (workSrc.list()?.isEmpty() != false)) {
            workSrc.mkdirs()
            copyTree(origSrc, workSrc)
        }
        val origSite = originalSiteDir(root)
        val workSite = workingSiteDir(root)
        if (!origSite.exists() || (origSite.list()?.isEmpty() != false)) {
            origSite.mkdirs()
            extractAssetZip(ctx, ASSET_SITE_ZIP, origSite)
        }
        if (!workSite.exists() || (workSite.list()?.isEmpty() != false)) {
            workSite.mkdirs()
            copyTree(origSite, workSite)
        }
        return root
    }

    private fun extractAssetZip(ctx: Context, assetPath: String, destDir: File) {
        try {
            ctx.assets.open(assetPath).use { input ->
                ZipInputStream(input).use { zis ->
                    val destCanonical = destDir.canonicalPath + File.separator
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val outFile = File(destDir, entry.name)
                        if (outFile.canonicalPath.startsWith(destCanonical)) {
                            if (entry.isDirectory) {
                                outFile.mkdirs()
                            } else {
                                outFile.parentFile?.mkdirs()
                                FileOutputStream(outFile).use { fos -> zis.copyTo(fos) }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }
        } catch (_: Exception) {
            // Asset missing in unit test environment
        }
    }

    fun copyTree(src: File, dst: File) {
        if (!src.exists()) return
        dst.mkdirs()
        src.walkTopDown().forEach { f ->
            val rel = f.relativeTo(src).path
            if (rel.isEmpty()) return@forEach
            val target = File(dst, rel)
            if (f.isDirectory) {
                target.mkdirs()
            } else {
                target.parentFile?.mkdirs()
                f.copyTo(target, overwrite = true)
            }
        }
    }

    /** Create an automatic timestamped backup snapshot before any mutation. */
    fun createBackup(root: File, scope: String, label: String): BackupEntry {
        val src = if (scope == "site") workingSiteDir(root) else workingSourceDir(root)
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        val id = "${scope}_$ts"
        val dest = File(backupsDir(root, scope), id)
        val filesDir = File(dest, "files")
        copyTree(src, filesDir)
        val count = filesDir.walkTopDown().count { it.isFile }
        val meta = JSONObject().apply {
            put("id", id)
            put("scope", scope)
            put("label", label)
            put("createdAt", System.currentTimeMillis())
            put("fileCount", count)
        }
        File(dest, "backup_meta.json").writeText(meta.toString(2))
        return BackupEntry(id, scope, label, meta.getLong("createdAt"), count, dest)
    }

    fun listBackups(root: File, scope: String): List<BackupEntry> {
        val dir = backupsDir(root, scope)
        val kids = dir.listFiles { f -> f.isDirectory } ?: return emptyList()
        return kids.mapNotNull { d ->
            val mf = File(d, "backup_meta.json")
            if (!mf.exists()) return@mapNotNull null
            try {
                val o = JSONObject(mf.readText())
                BackupEntry(
                    id = o.optString("id", d.name),
                    scope = o.optString("scope", scope),
                    label = o.optString("label", "Backup"),
                    createdAt = o.optLong("createdAt", d.lastModified()),
                    fileCount = o.optInt("fileCount", 0),
                    path = d
                )
            } catch (_: Exception) { null }
        }.sortedByDescending { it.createdAt }
    }

    /** 1-tap rollback to any backup snapshot (or to immutable original if backupId == "ORIGINAL"). */
    fun rollback(root: File, scope: String, backupId: String): Int {
        val targetWorking = if (scope == "site") workingSiteDir(root) else workingSourceDir(root)
        val restoreFrom = if (backupId == "ORIGINAL") {
            if (scope == "site") originalSiteDir(root) else originalSourceDir(root)
        } else {
            File(File(backupsDir(root, scope), backupId), "files")
        }
        if (!restoreFrom.exists()) throw IllegalArgumentException("Backup not found: $backupId")
        createBackup(root, scope, "pre_rollback_safety")
        targetWorking.deleteRecursively()
        targetWorking.mkdirs()
        copyTree(restoreFrom, targetWorking)
        return targetWorking.walkTopDown().count { it.isFile }
    }

    // ------------------------------------------------------------------ Manual Feedback & Proposals Store
    fun manualFeedbackFile(root: File): File = File(root, "manual_feedback.json")
    fun proposalsFile(root: File): File = File(root, "proposals.json")

    fun listManualFeedback(root: File): List<ReviewItem> {
        val f = manualFeedbackFile(root)
        if (!f.exists()) return emptyList()
        return try {
            val a = JSONArray(f.readText())
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                ReviewItem(
                    rating = o.optInt("rating", 3),
                    text = o.optString("text"),
                    broken = o.optString("broken"),
                    name = o.optString("name", "Manual Note"),
                    device = o.optString("device"),
                    country = o.optString("country"),
                    date = o.optString("date")
                )
            }
        } catch (_: Exception) { emptyList() }
    }

    fun addManualFeedback(root: File, rating: Int, note: String, broken: String) {
        val cur = listManualFeedback(root).toMutableList()
        val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        cur.add(0, ReviewItem(rating.coerceIn(1, 5), note.trim(), broken.trim(), "Manual", "", "", dateStr))
        val arr = JSONArray()
        cur.take(100).forEach { r ->
            arr.put(JSONObject().apply {
                put("rating", r.rating)
                put("text", r.text)
                put("broken", r.broken)
                put("name", r.name)
                put("date", r.date)
            })
        }
        manualFeedbackFile(root).writeText(arr.toString(2))
    }

    fun listProposals(root: File): List<UpdateProposal> {
        val f = proposalsFile(root)
        if (!f.exists()) return emptyList()
        return try {
            val a = JSONArray(f.readText())
            (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { UpdateProposal.fromJson(it) } }
                .sortedByDescending { it.createdAt }
        } catch (_: Exception) { emptyList() }
    }

    fun saveProposal(root: File, p: UpdateProposal) {
        val list = listProposals(root).filter { it.id != p.id }.toMutableList()
        list.add(0, p)
        val arr = JSONArray()
        list.take(30).forEach { arr.put(it.toJson()) }
        proposalsFile(root).writeText(arr.toString(2))
    }

    // ------------------------------------------------------------------ Live Monitoring & Parsing
    fun parsePublicReviewsJson(jsonStr: String): Pair<Double?, List<ReviewItem>> {
        val o = JSONObject(jsonStr)
        val avg = if (o.isNull("avg")) null else o.optDouble("avg")
        val arr = o.optJSONArray("reviews") ?: JSONArray()
        val list = (0 until arr.length()).mapNotNull { i ->
            val r = arr.optJSONObject(i) ?: return@mapNotNull null
            ReviewItem(
                rating = r.optInt("rating", 5),
                text = r.optString("text"),
                name = r.optString("name", "Anonymous"),
                date = r.optString("date")
            )
        }
        return avg to list
    }

    fun parseAdminStatsJson(siteUrl: String, httpStatus: Int, latencyMs: Long, liveVersion: String, jsonStr: String): MonitorSnapshot {
        val o = JSONObject(jsonStr)
        val fbArr = o.optJSONArray("feedback") ?: JSONArray()
        val reviews = (0 until fbArr.length()).mapNotNull { i ->
            val r = fbArr.optJSONObject(i) ?: return@mapNotNull null
            ReviewItem(
                rating = r.optInt("rating", 0),
                text = r.optString("liked"),
                broken = r.optString("broken"),
                name = r.optString("email").ifBlank { "User #${r.optInt("id")}" },
                device = r.optString("device"),
                country = r.optString("country"),
                date = r.optString("created_at").take(10)
            )
        }
        val dlArr = o.optJSONArray("downloads") ?: JSONArray()
        val downloads = (0 until dlArr.length()).mapNotNull { i ->
            val d = dlArr.optJSONObject(i) ?: return@mapNotNull null
            DownloadItem(
                name = d.optString("name"),
                contact = d.optString("contact"),
                version = d.optString("version"),
                device = d.optString("device"),
                country = d.optString("country"),
                createdAt = d.optString("created_at")
            )
        }
        return MonitorSnapshot(
            siteUrl = siteUrl,
            httpStatus = httpStatus,
            latencyMs = latencyMs,
            liveVersion = liveVersion,
            hasAdminStats = true,
            visitsTotal = o.optInt("visits_total", 0),
            signupsTotal = o.optInt("total", 0),
            downloadsTotal = o.optInt("downloads_total", downloads.size),
            downloadsUnique = o.optInt("downloads_unique", downloads.size),
            feedbackTotal = o.optInt("feedback_total", reviews.size),
            avgRating = if (o.isNull("feedback_avg")) null else o.optDouble("feedback_avg"),
            reviews = reviews,
            downloads = downloads
        )
    }

    fun extractVersionFromHtml(html: String): String {
        val m = Regex("v(\\d+\\.\\d+\\.\\d+)").find(html)
        return m?.groupValues?.get(1) ?: "unknown"
    }

    private fun httpGet(urlStr: String, headers: Map<String, String> = emptyMap()): Triple<Int, Long, String> {
        val t0 = System.currentTimeMillis()
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 12_000
            setRequestProperty("User-Agent", "Karen-AutoManage/0.9.5")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
        conn.disconnect()
        return Triple(code, System.currentTimeMillis() - t0, body)
    }

    fun fetchLiveMonitor(siteUrl: String, adminKey: String): MonitorSnapshot {
        val base = siteUrl.trimEnd('/')
        return try {
            val (code, ms, html) = httpGet(base)
            val liveVer = extractVersionFromHtml(html)
            if (adminKey.isNotBlank()) {
                val enc = URLEncoder.encode(adminKey, "UTF-8")
                val (sc, _, sBody) = httpGet("$base/api/stats?k=$enc")
                if (sc == 200 && sBody.trim().startsWith("{")) {
                    return parseAdminStatsJson(base, code, ms, liveVer, sBody)
                }
            }
            val (rc, _, rBody) = httpGet("$base/api/reviews")
            if (rc == 200 && rBody.trim().startsWith("{")) {
                val (avg, revs) = parsePublicReviewsJson(rBody)
                val count = JSONObject(rBody).optInt("count", revs.size)
                return MonitorSnapshot(
                    siteUrl = base,
                    httpStatus = code,
                    latencyMs = ms,
                    liveVersion = liveVer,
                    hasAdminStats = false,
                    visitsTotal = 0,
                    signupsTotal = 0,
                    downloadsTotal = 0,
                    downloadsUnique = 0,
                    feedbackTotal = count,
                    avgRating = avg,
                    reviews = revs,
                    downloads = emptyList()
                )
            }
            MonitorSnapshot(base, code, ms, liveVer, false, 0, 0, 0, 0, 0, null, emptyList(), emptyList(),
                error = if (adminKey.isNotBlank()) "Admin key rejected or stats unavailable (HTTP $rc)" else null)
        } catch (e: Exception) {
            MonitorSnapshot(base, 0, 0, "offline", false, 0, 0, 0, 0, 0, null, emptyList(), emptyList(),
                error = e.message ?: "Network error")
        }
    }

    // ------------------------------------------------------------------ Source Inspection & In-Place Editing
    fun listWorkspaceFiles(dir: File): List<String> {
        if (!dir.exists()) return emptyList()
        return dir.walkTopDown()
            .filter { it.isFile }
            .map { it.relativeTo(dir).path.replace('\\', '/') }
            .sorted()
            .toList()
    }

    fun buildSourceDigest(sourceDir: File, maxChars: Int = 10_000): String {
        val sb = StringBuilder()
        val files = listWorkspaceFiles(sourceDir)
        sb.append("AutoCut Project Files (${files.size} total):\n")
        files.take(60).forEach { sb.append(" - $it\n") }
        val keyFiles = files.filter {
            it.endsWith("build.gradle") || it.endsWith("build.gradle.kts") ||
                it.endsWith("AndroidManifest.xml") || it.endsWith("MainActivity.kt") ||
                it.contains("Editor", ignoreCase = true)
        }.take(6)
        for (rel in keyFiles) {
            val content = File(sourceDir, rel).readText().take(1500)
            if (sb.length + content.length > maxChars) break
            sb.append("\n--- $rel ---\n").append(content).append("\n")
        }
        return sb.toString().take(maxChars)
    }

    /**
     * Apply an APPROVED proposal IN-PLACE into workingSourceDir (after taking an automatic backup).
     * Never creates duplicate project folders; updates original relative file paths directly.
     */
    fun applyApprovedSourceProposal(root: File, proposal: UpdateProposal): Pair<BackupEntry, List<String>> {
        ApprovalGate.requireApproved(proposal, "apply_source_edits")
        val workDir = workingSourceDir(root)
        val backup = createBackup(root, "source", "before_${proposal.id}_${proposal.newVersion}")
        val changedPaths = ArrayList<String>()
        val canonicalBase = workDir.canonicalPath + File.separator

        for (edit in proposal.fileEdits) {
            val cleanRel = edit.relativePath.trimStart('/')
            if (cleanRel.isBlank() || cleanRel.contains("..")) continue
            val target = File(workDir, cleanRel)
            if (!target.canonicalPath.startsWith(canonicalBase)) continue
            target.parentFile?.mkdirs()

            if (!edit.fullReplacement.isNullOrBlank()) {
                target.writeText(edit.fullReplacement)
                changedPaths.add(cleanRel)
            } else if (target.exists() && edit.beforeSnippet.isNotBlank()) {
                val cur = target.readText()
                if (cur.contains(edit.beforeSnippet)) {
                    target.writeText(cur.replaceFirst(edit.beforeSnippet, edit.afterSnippet))
                    changedPaths.add(cleanRel)
                }
            }
        }
        saveProposal(root, proposal.copy(status = ProposalStatus.APPLIED))
        return backup to changedPaths
    }

    /** Basic offline sanity validation on Kotlin/XML/Gradle files in the working source dir. */
    fun validateWorkingSource(sourceDir: File): ValidationReport {
        val errors = ArrayList<String>()
        val warnings = ArrayList<String>()
        var checked = 0

        val manifest = sourceDir.walkTopDown().firstOrNull { it.name == "AndroidManifest.xml" }
        if (manifest == null) {
            errors.add("AndroidManifest.xml missing")
        } else {
            val txt = manifest.readText()
            if (!txt.contains("<manifest") || !txt.contains("</manifest>")) {
                errors.add("AndroidManifest.xml malformed")
            }
        }

        sourceDir.walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "java") }.forEach { f ->
            checked++
            val t = f.readText()
            var depth = 0
            var inStr = false
            var esc = false
            for (ch in t) {
                if (esc) { esc = false; continue }
                if (ch == '\\' && inStr) { esc = true; continue }
                if (ch == '"') { inStr = !inStr; continue }
                if (!inStr) {
                    if (ch == '{') depth++
                    else if (ch == '}') depth--
                }
            }
            if (depth != 0) {
                warnings.add("Brace check note in ${f.name} (delta=$depth)")
            }
            if (t.contains("AIzaSy") || t.contains("gsk_") || t.contains("ghp_")) {
                errors.add("Potential hardcoded API key detected in ${f.name}")
            }
        }

        return ValidationReport(errors.isEmpty(), checked, errors, warnings)
    }

    // ------------------------------------------------------------------ Website Updater (with Backup + Approval)
    fun updateWebsiteFilesInPlace(root: File, proposal: UpdateProposal): Pair<BackupEntry, List<String>> {
        ApprovalGate.requireApproved(proposal, "update_website")
        val spec = proposal.siteUpdate ?: throw IllegalStateException("Proposal has no website update fields")
        val siteDir = workingSiteDir(root)
        val backup = createBackup(root, "site", "before_site_${spec.version}")
        val modified = ArrayList<String>()

        val pageFile = File(siteDir, "page.html")
        if (pageFile.exists()) {
            var html = pageFile.readText()
            if (spec.version.isNotBlank()) {
                val cleanVer = spec.version.removePrefix("v")
                html = html.replace(Regex("v\\d+\\.\\d+\\.\\d+"), "v$cleanVer")
            }
            if (spec.apkDownloadUrl.isNotBlank()) {
                html = html.replace(Regex("href=\"/download/[^\"]*\""), "href=\"${spec.apkDownloadUrl}\"")
            }
            if (spec.description.isNotBlank()) {
                val metaRegex = Regex("<meta\\s+name=\"description\"\\s+content=\"[^\"]*\"")
                if (metaRegex.containsMatchIn(html)) {
                    html = metaRegex.replaceFirst(html, "<meta name=\"description\" content=\"${spec.description.replace("\"", "&quot;")}\"")
                }
            }
            if (spec.changelog.isNotBlank()) {
                val markerStart = "<!-- FRIDAY_CHANGELOG_START -->"
                val markerEnd = "<!-- FRIDAY_CHANGELOG_END -->"
                val safeNotes = spec.changelog.replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>")
                val block = "$markerStart<section id=\"friday-changelog\" style=\"max-width:720px;margin:24px auto;padding:16px;border-radius:14px;background:rgba(255,255,255,0.06);color:#fff\"><h3>What's New in v${spec.version.removePrefix("v")}</h3><p>$safeNotes</p></section>$markerEnd"
                html = if (html.contains(markerStart) && html.contains(markerEnd)) {
                    html.replace(Regex("$markerStart[\\s\\S]*?$markerEnd"), Regex.escapeReplacement(block))
                } else if (html.contains("</body>")) {
                    html.replace("</body>", "$block\n</body>")
                } else {
                    html + "\n" + block
                }
            }
            pageFile.writeText(html)
            modified.add("page.html")
        }

        val siteJson = File(siteDir, "tab-site.json")
        if (siteJson.exists()) {
            try {
                val o = JSONObject(siteJson.readText())
                if (spec.version.isNotBlank()) o.put("version", spec.version.removePrefix("v"))
                if (spec.description.isNotBlank()) o.put("description", spec.description)
                if (spec.changelog.isNotBlank()) o.put("changelog", spec.changelog)
                if (spec.apkDownloadUrl.isNotBlank()) o.put("apkDownloadUrl", spec.apkDownloadUrl)
                siteJson.writeText(o.toString(2))
                modified.add("tab-site.json")
            } catch (_: Exception) {}
        }

        return backup to modified
    }

    // ------------------------------------------------------------------ ZIP Export & GitHub Workflows
    fun generateGithubActionsWorkflow(): String = """
        name: AutoCut Android CI Build
        on:
          workflow_dispatch:
          push:
            branches: [ "friday-update-*" ]
        jobs:
          build:
            runs-on: ubuntu-latest
            steps:
              - uses: actions/checkout@v4
              - uses: actions/setup-java@v4
                with:
                  distribution: temurin
                  java-version: 17
              - name: Run Unit Tests
                run: chmod +x gradlew && ./gradlew testDebugUnitTest --no-daemon
              - name: Build Debug APK
                run: ./gradlew assembleDebug --no-daemon
              - name: Upload APK Artifact
                uses: actions/upload-artifact@v4
                with:
                  name: AutoCut-Updated-APK
                  path: app/build/outputs/apk/debug/*.apk
    """.trimIndent() + "\n"

    fun exportDirectoryToZip(sourceDir: File, outZip: File, extraFiles: Map<String, String> = emptyMap()): File {
        outZip.parentFile?.mkdirs()
        ZipOutputStream(BufferedOutputStream(FileOutputStream(outZip))).use { zos ->
            sourceDir.walkTopDown().filter { it.isFile }.forEach { f ->
                val rel = f.relativeTo(sourceDir).path.replace('\\', '/')
                // Safety: never export secret/keystore files
                if (rel.endsWith(".jks") || rel.contains("keystore") || rel.endsWith("local.properties")) return@forEach
                zos.putNextEntry(ZipEntry(rel))
                f.inputStream().use { it.copyTo(zos) }
                zos.closeEntry()
            }
            extraFiles.forEach { (rel, content) ->
                zos.putNextEntry(ZipEntry(rel))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return outZip
    }

    // ------------------------------------------------------------------ GitHub Pages / Repo REST API (In-Place Upsert)
    fun pushDirectoryToGithub(
        ownerRepo: String,
        token: String,
        branch: String,
        dir: File,
        commitMsg: String,
        isWebsitePages: Boolean = false
    ): Pair<Int, String> {
        if (ownerRepo.isBlank() || !ownerRepo.contains("/")) return 0 to "GitHub repo format should be owner/repo"
        if (token.isBlank()) return 0 to "GitHub Personal Access Token missing in settings"
        var uploaded = 0
        val files = dir.walkTopDown().filter { it.isFile }.toList()
        for (f in files) {
            val rel = f.relativeTo(dir).path.replace('\\', '/')
            if (rel.endsWith(".jks") || rel.contains("keystore") || rel.endsWith("local.properties")) continue
            val targetPath = if (isWebsitePages && rel == "page.html") "index.html" else rel
            val apiUrl = "https://api.github.com/repos/$ownerRepo/contents/$targetPath"

            // Fetch existing file SHA so GitHub updates IN-PLACE
            var existingSha: String? = null
            try {
                val (gc, _, gb) = httpGet("$apiUrl?ref=$branch", mapOf(
                    "Authorization" to "Bearer $token",
                    "Accept" to "application/vnd.github+json"
                ))
                if (gc == 200) existingSha = JSONObject(gb).optString("sha").takeIf { it.isNotBlank() }
            } catch (_: Exception) {}

            val payload = JSONObject().apply {
                put("message", "$commitMsg ($targetPath)")
                put("branch", branch)
                put("content", Base64.encodeToString(f.readBytes(), Base64.NO_WRAP))
                if (existingSha != null) put("sha", existingSha)
            }

            val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "PUT"
                doOutput = true
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("User-Agent", "Karen-AutoManage/0.9.5")
            }
            conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val resp = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            conn.disconnect()
            if (code !in 200..299) {
                return uploaded to "GitHub upload failed at $targetPath (HTTP $code): ${resp.take(160)}"
            }
            uploaded++
        }
        val liveHint = if (isWebsitePages) {
            val parts = ownerRepo.split("/")
            "https://${parts[0]}.github.io/${parts[1]}/"
        } else {
            "https://github.com/$ownerRepo/tree/$branch"
        }
        return uploaded to "Updated $uploaded files in-place -> $liveHint"
    }

    // ------------------------------------------------------------------ AI Analysis Prompt & Parser
    fun buildAnalysisPrompt(sourceDigest: String, snapshot: MonitorSnapshot?, manualNotes: List<ReviewItem>): Pair<String, String> {
        val sys = """
            You are Karen's Autonomous App & Website Manager for Nishant's Android app AutoCut Studio (com.nishant.bolcut).
            Analyze the provided source code digest, live metrics, and user reviews/feedback.
            Return ONLY valid JSON with this exact schema (no markdown fences):
            {
              "title": "Short update title",
              "summary": "2-3 sentence Hinglish/English summary",
              "bugsFound": ["bug 1", "bug 2"],
              "improvements": ["improvement 1", "improvement 2"],
              "newVersion": "0.8.1",
              "changelog": "Bullet list of changes",
              "fileEdits": [
                {
                  "relativePath": "app/src/main/...",
                  "summary": "What this change fixes",
                  "beforeSnippet": "exact existing snippet if editing",
                  "afterSnippet": "replacement snippet"
                }
              ],
              "siteUpdate": {
                "version": "0.8.1",
                "changelog": "Short public changelog for website",
                "description": "Updated meta description",
                "apkDownloadUrl": ""
              }
            }
            Never invent secrets or break existing features.
        """.trimIndent()

        val sb = StringBuilder()
        sb.append("=== LIVE METRICS ===\n")
        if (snapshot != null) {
            sb.append("Site: ${snapshot.siteUrl} (HTTP ${snapshot.httpStatus}, ${snapshot.latencyMs}ms, version v${snapshot.liveVersion})\n")
            sb.append("Downloads: ${snapshot.downloadsTotal} (unique ${snapshot.downloadsUnique}), Signups: ${snapshot.signupsTotal}, Avg Rating: ${snapshot.avgRating ?: "n/a"}\n")
            sb.append("Reviews (${snapshot.reviews.size}):\n")
            snapshot.reviews.take(15).forEach { r ->
                sb.append(" - ${r.rating}★ (${r.device}): liked='${r.text}' broken='${r.broken}'\n")
            }
        } else {
            sb.append("No live snapshot fetched yet.\n")
        }
        if (manualNotes.isNotEmpty()) {
            sb.append("\n=== MANUAL BUGS / FEEDBACK ===\n")
            manualNotes.take(15).forEach { r ->
                sb.append(" - ${r.rating}★: ${r.text} | Broken: ${r.broken}\n")
            }
        }
        sb.append("\n=== AUTOCUT SOURCE DIGEST ===\n").append(sourceDigest)
        return sys to sb.toString()
    }

    fun parseProposalFromAi(rawText: String): UpdateProposal {
        val cleaned = rawText.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        val jsonSlice = if (start >= 0 && end > start) cleaned.substring(start, end + 1) else cleaned
        return try {
            val o = JSONObject(jsonSlice)
            if (!o.has("id")) o.put("id", "prop_" + System.currentTimeMillis())
            o.put("status", ProposalStatus.PENDING_APPROVAL.name)
            UpdateProposal.fromJson(o)
        } catch (_: Exception) {
            UpdateProposal(
                id = "prop_" + System.currentTimeMillis(),
                title = "AutoCut AI Analysis Report",
                summary = rawText.take(600).ifBlank { "Analysis completed." },
                bugsFound = listOf("See summary for detailed AI observations"),
                improvements = listOf("Review feedback and approve targeted edits"),
                newVersion = "0.8.1",
                changelog = "Maintenance & feedback improvements",
                fileEdits = emptyList(),
                siteUpdate = SiteUpdateSpec("0.8.1", "Bug fixes & stability updates", "AutoCut Studio — Auto video editor for Indian creators", ""),
                status = ProposalStatus.PENDING_APPROVAL
            )
        }
    }
}
