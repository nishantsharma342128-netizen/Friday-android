package com.nishant.jarvis

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.view.Gravity
import android.webkit.WebView
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * v0.9.5 Autonomous App & Website Management Activity for FRIDAY AI.
 *
 * 4 clean tabs:
 * 1. Monitor   — Live site health, /api/reviews, private /api/stats?k=<adminKey>, downloads/devices, manual feedback
 * 2. AI Plan   — Analyze AutoCut source + feedback via Friday's AI, view diffs, Approve / Reject gate
 * 3. Code      — Browse files, automatic backups + 1-tap Rollback, apply approved edits IN-PLACE,
 *                CodeAssist IN-PLACE DocumentsProvider sync + first-time ZIP import, GitHub Actions CI push
 * 4. Website   — Update version/changelog/description/APK link (after backup + approval), WebView preview,
 *                Export Site ZIP (for Tab / autocutstudio.sites.tab.bot), Publish to GitHub Pages, or Netlify Drop
 */
class AutoManageActivity : Activity() {
    companion object {
        const val EXTRA_TAB = "am_tab"
        const val EXTRA_ACTION = "am_action"
        const val TAB_MONITOR = "monitor"
        const val TAB_PLAN = "plan"
        const val TAB_CODE = "code"
        const val TAB_WEB = "web"

        fun open(ctx: android.content.Context, tab: String = TAB_MONITOR, action: String? = null) {
            try {
                val i = Intent(ctx, AutoManageActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(EXTRA_TAB, tab)
                if (!action.isNullOrBlank()) i.putExtra(EXTRA_ACTION, action)
                ctx.startActivity(i)
            } catch (_: Throwable) {}
        }
    }

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var rootWorkspace: File
    private lateinit var body: LinearLayout
    private lateinit var footer: LinearLayout
    private lateinit var content: LinearLayout

    private var activeTab = TAB_MONITOR
    private var lastSnapshot: AutoManageCore.MonitorSnapshot? = null

    private fun bg(work: () -> Any?, done: (Any?) -> Unit) {
        Thread {
            val res = try { work() } catch (t: Throwable) { t }
            ui.post { if (!isFinishing) done(res) }
        }.start()
    }

    private fun toast(s: String) = try { Toast.makeText(this, s, Toast.LENGTH_SHORT).show() } catch (_: Throwable) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        rootWorkspace = AutoManageCore.ensureWorkspaceInitialized(this)
        val (root, b0, f0) = UiKit.screen(this)
        body = b0
        footer = f0

        body.addView(UiKit.appBar(this, "🤖 AutoCut Manager (Friday)", { finish() }))
        body.addView(UiKit.helper(this, "Autonomous App & Website Manager · Backup + Approval Gate ON · In-place updates"))

        // Tab bar
        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        fun tabBtn(id: String, label: String) = UiKit.chip(this, label).apply {
            setOnClickListener { activeTab = id; render() }
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = UiKit.dp(this@AutoManageActivity, 4) }
        }
        tabBar.addView(tabBtn(TAB_MONITOR, "📊 Monitor"))
        tabBar.addView(tabBtn(TAB_PLAN, "🧠 AI Plan"))
        tabBar.addView(tabBtn(TAB_CODE, "💻 Code"))
        tabBar.addView(tabBtn(TAB_WEB, "🌐 Site"))
        body.addView(tabBar, UiKit.lp(this, 8))

        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(content, UiKit.lp(this, 8))
        setContentView(root)

        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        activeTab = i?.getStringExtra(EXTRA_TAB)?.takeIf { it.isNotBlank() } ?: TAB_MONITOR
        val act = i?.getStringExtra(EXTRA_ACTION)
        render()
        when (act) {
            "refresh_stats" -> fetchMonitor()
            "analyze" -> runAiAnalysis()
            "backup" -> {
                val b1 = AutoManageCore.createBackup(rootWorkspace, "source", "voice_backup")
                val b2 = AutoManageCore.createBackup(rootWorkspace, "site", "voice_backup")
                toast("Backup saved: ${b1.id} & ${b2.id}")
                render()
            }
        }
    }

    private fun render() {
        content.removeAllViews()
        footer.removeAllViews()
        when (activeTab) {
            TAB_MONITOR -> renderMonitor()
            TAB_PLAN -> renderPlan()
            TAB_CODE -> renderCode()
            TAB_WEB -> renderWebsite()
        }
        (body.parent as? ScrollView)?.scrollTo(0, 0)
    }

    // ------------------------------------------------------------------ TAB 1: MONITOR
    private fun renderMonitor() {
        val statusCard = UiKit.box(this)
        statusCard.addView(UiKit.label(this, "📡 Live AutoCut Studio Dashboard"))
        val snap = lastSnapshot
        if (snap == null) {
            statusCard.addView(UiKit.helper(this, "Refresh dabao live downloads, signups, reviews aur site health dekhne ke liye."))
        } else {
            val health = if (snap.httpStatus in 200..299) "🟢 Online (HTTP ${snap.httpStatus}, ${snap.latencyMs}ms)" else "🔴 Issue (${snap.error ?: "HTTP ${snap.httpStatus}"})"
            statusCard.addView(UiKit.text(this, "$health\nLive Version: v${snap.liveVersion}", 14.5f, UiKit.TEXT, bold = true), UiKit.lp(this, 6))
            if (snap.hasAdminStats) {
                statusCard.addView(UiKit.text(this,
                    "⬇ Downloads: ${snap.downloadsTotal} (unique ${snap.downloadsUnique})\n" +
                    "👤 Signups: ${snap.signupsTotal}  ·  👁 Visits: ${snap.visitsTotal}\n" +
                    "⭐ Avg Rating: ${snap.avgRating ?: "N/A"} / 5  (${snap.feedbackTotal} reviews)",
                    14.5f, UiKit.OK), UiKit.lp(this, 6))
            } else {
                statusCard.addView(UiKit.helper(this, "Public reviews: ${snap.feedbackTotal} · Avg rating: ${snap.avgRating ?: "N/A"} / 5\n(Private downloads/signups dekhne ke liye neeche apna Site Admin Key save karo.)"))
            }
            if (!snap.error.isNullOrBlank()) {
                statusCard.addView(UiKit.text(this, "⚠️ ${snap.error}", 13.5f, UiKit.ACCENT), UiKit.lp(this, 4))
            }
        }
        statusCard.addView(UiKit.primary(this, "🔄 Refresh Live Stats") { fetchMonitor() }, UiKit.lp(this, 8))
        if (AutoManageCore.adminKey(this).isNotBlank()) {
            statusCard.addView(UiKit.secondary(this, "📈 Open Full Live Stats Page (In-App)") { openStatsWebView() }, UiKit.lp(this, 6))
        }
        content.addView(statusCard, UiKit.lp(this, 6))

        // Reviews & downloads list
        if (snap != null && snap.reviews.isNotEmpty()) {
            val revCard = UiKit.box(this)
            revCard.addView(UiKit.label(this, "💬 User Reviews & Bug Reports (${snap.reviews.size})"))
            snap.reviews.take(12).forEach { r ->
                val line = "${"★".repeat(r.rating.coerceIn(0, 5))} (${r.date}) ${r.name}\n" +
                    (if (r.text.isNotBlank()) "Like: ${r.text}\n" else "") +
                    (if (r.broken.isNotBlank()) "Bug: ${r.broken}\n" else "") +
                    (if (r.device.isNotBlank()) "Device: ${r.device} ${r.country}" else "")
                revCard.addView(UiKit.text(this, line.trim(), 13.5f), UiKit.lp(this, 6))
            }
            content.addView(revCard, UiKit.lp(this, 10))
        }
        if (snap != null && snap.downloads.isNotEmpty()) {
            val dlCard = UiKit.box(this)
            dlCard.addView(UiKit.label(this, "📱 Recent Downloads (${snap.downloads.size})"))
            snap.downloads.take(10).forEach { d ->
                dlCard.addView(UiKit.text(this, "• ${d.name.ifBlank { d.contact }} · v${d.version} · ${d.device} (${d.country})", 13.5f), UiKit.lp(this, 4))
            }
            content.addView(dlCard, UiKit.lp(this, 10))
        }

        // Site Admin Key & Manual Bug Entry
        val cfgCard = UiKit.box(this)
        cfgCard.addView(UiKit.label(this, "🔐 Live Site & Admin Key Settings"))
        cfgCard.addView(UiKit.helper(this, "Admin Key sirf tere phone ki private storage mein save hoti hai — kabhi code ya APK mein hardcode nahi hoti."))
        val urlF = UiKit.field(this, "https://autocutstudio.sites.tab.bot", AutoManageCore.siteUrl(this))
        val keyF = UiKit.field(this, "Site Admin Key (private /api/stats ke liye)", AutoManageCore.adminKey(this), password = true)
        cfgCard.addView(urlF, UiKit.lp(this, 6))
        cfgCard.addView(keyF, UiKit.lp(this, 6))
        cfgCard.addView(UiKit.secondary(this, "💾 Save & Refresh Stats") {
            AutoManageCore.setSiteUrl(this, urlF.text.toString())
            AutoManageCore.setAdminKey(this, keyF.text.toString())
            toast("Saved! Fetching live stats…")
            fetchMonitor()
        }, UiKit.lp(this, 6))
        content.addView(cfgCard, UiKit.lp(this, 10))

        val manualCard = UiKit.box(this)
        manualCard.addView(UiKit.label(this, "📝 Add Manual Feedback / Crash Note"))
        val fbNote = UiKit.field(this, "User review ya improvement idea", "")
        val fbBug = UiKit.field(this, "Bug / crash detail (optional)", "")
        manualCard.addView(fbNote, UiKit.lp(this, 6))
        manualCard.addView(fbBug, UiKit.lp(this, 6))
        manualCard.addView(UiKit.secondary(this, "➕ Save Feedback Note") {
            val n = fbNote.text.toString().trim()
            val b = fbBug.text.toString().trim()
            if (n.isBlank() && b.isBlank()) { toast("Kuch likho pehle"); return@secondary }
            AutoManageCore.addManualFeedback(rootWorkspace, 3, n, b)
            toast("Saved for AI analysis ✅")
            render()
        }, UiKit.lp(this, 6))
        val manuals = AutoManageCore.listManualFeedback(rootWorkspace)
        if (manuals.isNotEmpty()) {
            manualCard.addView(UiKit.helper(this, "Saved manual notes: ${manuals.size} (latest: ${manuals.first().broken.ifBlank { manuals.first().text }.take(60)})"))
        }
        content.addView(manualCard, UiKit.lp(this, 10))
    }

    private fun fetchMonitor() {
        toast("Live stats fetch ho rahe hain…")
        val url = AutoManageCore.siteUrl(this)
        val key = AutoManageCore.adminKey(this)
        bg({ AutoManageCore.fetchLiveMonitor(url, key) }) { res ->
            val snap = res as? AutoManageCore.MonitorSnapshot
            if (snap != null) {
                lastSnapshot = snap
                render()
            } else {
                toast("Fetch error: ${(res as? Throwable)?.message?.take(60)}")
            }
        }
    }

    private fun openStatsWebView() {
        val base = AutoManageCore.siteUrl(this).trimEnd('/')
        val key = java.net.URLEncoder.encode(AutoManageCore.adminKey(this), "UTF-8")
        val wv = WebView(this).apply {
            settings.javaScriptEnabled = true
            loadUrl("$base/stats?k=$key")
        }
        AlertDialog.Builder(this).setTitle("Live AutoCut Stats").setView(wv).setPositiveButton("Close", null).show()
    }

    // ------------------------------------------------------------------ TAB 2: AI PLAN & APPROVAL GATE
    private fun renderPlan() {
        val runCard = UiKit.box(this)
        runCard.addView(UiKit.label(this, "🧠 AI Code & Feedback Analysis"))
        runCard.addView(UiKit.helper(this, "Friday AutoCut source code + live reviews/bugs analyze karke proposal banayega. Koi bhi edit ya publish bina tere explicit Approve ke nahi chalega."))
        runCard.addView(UiKit.primary(this, "⚡ Run AI Analysis Now") { runAiAnalysis() }, UiKit.lp(this, 8))
        content.addView(runCard, UiKit.lp(this, 6))

        val props = AutoManageCore.listProposals(rootWorkspace)
        if (props.isEmpty()) {
            content.addView(UiKit.helper(this, "Abhi koi proposal nahi hai — upar 'Run AI Analysis Now' dabao."), UiKit.lp(this, 10))
            return
        }

        for (p in props.take(6)) {
            val c = UiKit.box(this, ok = p.status == AutoManageCore.ProposalStatus.APPROVED || p.status == AutoManageCore.ProposalStatus.APPLIED)
            c.addView(UiKit.label(this, "${p.title}  (v${p.newVersion})"))
            c.addView(UiKit.text(this, "Status: ${p.status.name}", 13.5f,
                if (p.status == AutoManageCore.ProposalStatus.APPROVED) UiKit.OK else UiKit.ACCENT, bold = true), UiKit.lp(this, 4))
            c.addView(UiKit.text(this, p.summary, 14f), UiKit.lp(this, 6))
            if (p.bugsFound.isNotEmpty()) {
                c.addView(UiKit.text(this, "🐛 Bugs:\n• " + p.bugsFound.joinToString("\n• "), 13.5f), UiKit.lp(this, 6))
            }
            if (p.improvements.isNotEmpty()) {
                c.addView(UiKit.text(this, "✨ Improvements:\n• " + p.improvements.joinToString("\n• "), 13.5f), UiKit.lp(this, 6))
            }
            if (p.fileEdits.isNotEmpty()) {
                c.addView(UiKit.text(this, "📝 Proposed File Edits (${p.fileEdits.size}):\n" +
                    p.fileEdits.joinToString("\n") { "• ${it.relativePath}: ${it.summary}" }, 13f), UiKit.lp(this, 6))
            }

            if (p.status == AutoManageCore.ProposalStatus.PENDING_APPROVAL) {
                c.addView(UiKit.primary(this, "✅ Explicit Approve Proposal") {
                    val approved = AutoManageCore.ApprovalGate.approve(p)
                    AutoManageCore.saveProposal(rootWorkspace, approved)
                    toast("Approved! Ab Code ya Website tab se apply kar sakta hai.")
                    render()
                }, UiKit.lp(this, 8))
                c.addView(UiKit.secondary(this, "❌ Reject") {
                    val rej = AutoManageCore.ApprovalGate.reject(p)
                    AutoManageCore.saveProposal(rootWorkspace, rej)
                    toast("Rejected")
                    render()
                }, UiKit.lp(this, 6))
            } else if (p.status == AutoManageCore.ProposalStatus.APPROVED) {
                c.addView(UiKit.primary(this, "🛠 Apply Code Edits In-Place (with Backup)") {
                    try {
                        val (bk, changed) = AutoManageCore.applyApprovedSourceProposal(rootWorkspace, p)
                        val valRep = AutoManageCore.validateWorkingSource(AutoManageCore.workingSourceDir(rootWorkspace))
                        toast("Backup ${bk.id} saved. Updated ${changed.size} file(s) in-place. Sanity: ${if (valRep.passed) "PASS" else "WARN"}")
                        render()
                    } catch (e: Exception) {
                        toast(e.message ?: "Blocked")
                    }
                }, UiKit.lp(this, 8))
            }
            content.addView(c, UiKit.lp(this, 10))
        }
    }

    private fun runAiAnalysis() {
        if (!RepoAiActivity.hasKey()) {
            toast("Gemini API key set karo Friday Settings -> API Keys mein")
            return
        }
        toast("Friday AutoCut project + feedback analyze kar raha hai…")
        val snap = lastSnapshot
        val manuals = AutoManageCore.listManualFeedback(rootWorkspace)
        bg({
            val digest = AutoManageCore.buildSourceDigest(AutoManageCore.workingSourceDir(rootWorkspace))
            val (sys, user) = AutoManageCore.buildAnalysisPrompt(digest, snap, manuals)
            val raw = RepoAiActivity.ai(sys, user)
            val prop = AutoManageCore.parseProposalFromAi(raw)
            AutoManageCore.saveProposal(rootWorkspace, prop)
            prop
        }) { res ->
            if (res is AutoManageCore.UpdateProposal) {
                toast("AI Proposal ready (PENDING_APPROVAL) ✅")
                activeTab = TAB_PLAN
                render()
            } else {
                toast("AI Analysis failed: ${(res as? Throwable)?.message?.take(80)}")
            }
        }
    }

    // ------------------------------------------------------------------ TAB 3: CODE, BACKUPS & BUILD (CodeAssist + GitHub)
    private fun renderCode() {
        val workDir = AutoManageCore.workingSourceDir(rootWorkspace)
        val files = AutoManageCore.listWorkspaceFiles(workDir)
        val valRep = AutoManageCore.validateWorkingSource(workDir)

        val infoCard = UiKit.box(this, ok = valRep.passed)
        infoCard.addView(UiKit.label(this, "💻 AutoCut Studio Source Workspace (In-Place)"))
        infoCard.addView(UiKit.text(this,
            "Package: ${AutoManageCore.PROJECT_PKG}\n" +
            "Files in working workspace: ${files.size}\n" +
            "Offline Sanity Check: ${if (valRep.passed) "✅ PASS (${valRep.filesChecked} source files)" else "⚠️ ${valRep.errors.joinToString()}"}",
            14f), UiKit.lp(this, 6))
        infoCard.addView(UiKit.primary(this, "🚀 Sync In-Place to CodeAssist") { syncToCodeAssistInPlace() }, UiKit.lp(this, 8))
        infoCard.addView(UiKit.secondary(this, "📦 First-Time Import ZIP to CodeAssist") { importZipToCodeAssist() }, UiKit.lp(this, 6))
        infoCard.addView(UiKit.secondary(this, "📤 Export Updated AutoCut Source ZIP (with CI)") { exportSourceZip() }, UiKit.lp(this, 6))
        content.addView(infoCard, UiKit.lp(this, 6))

        // Backups & 1-Tap Rollback
        val bkCard = UiKit.box(this)
        bkCard.addView(UiKit.label(this, "🛟 Automatic Backups & 1-Tap Rollback"))
        bkCard.addView(UiKit.secondary(this, "💾 Create Manual Backup Now") {
            val b = AutoManageCore.createBackup(rootWorkspace, "source", "manual_backup")
            toast("Saved backup ${b.id} (${b.fileCount} files)")
            render()
        }, UiKit.lp(this, 6))
        bkCard.addView(UiKit.secondary(this, "⏪ Rollback to Immutable Original v0.8.0") {
            confirmAction("Rollback Source?", "Working AutoCut source ko original v0.8.0 par restore karein? (Current state ka safety backup banega.)") {
                val n = AutoManageCore.rollback(rootWorkspace, "source", "ORIGINAL")
                toast("Restored $n original files ✅")
                render()
            }
        }, UiKit.lp(this, 6))
        val backups = AutoManageCore.listBackups(rootWorkspace, "source")
        backups.take(5).forEach { b ->
            val ts = SimpleDateFormat("dd MMM HH:mm", Locale.US).format(Date(b.createdAt))
            bkCard.addView(UiKit.secondary(this, "↩ Restore ${b.label} ($ts · ${b.fileCount} files)") {
                confirmAction("Restore Backup?", "Backup '${b.id}' restore karein?") {
                    val n = AutoManageCore.rollback(rootWorkspace, "source", b.id)
                    toast("Restored $n files ✅")
                    render()
                }
            }, UiKit.lp(this, 4))
        }
        content.addView(bkCard, UiKit.lp(this, 10))

        // Optional GitHub Actions CI
        val ghCard = UiKit.box(this)
        ghCard.addView(UiKit.label(this, "🐙 Optional GitHub Actions CI Build"))
        ghCard.addView(UiKit.helper(this, "Phone pe CodeAssist ke alawa full Gradle release build ke liye GitHub repo + PAT save kar sakta hai."))
        val repoF = UiKit.field(this, "owner/autocut-android", AutoManageCore.githubRepo(this))
        val tokF = UiKit.field(this, "GitHub Personal Access Token (repo scope)", AutoManageCore.githubToken(this), password = true)
        ghCard.addView(repoF, UiKit.lp(this, 6))
        ghCard.addView(tokF, UiKit.lp(this, 6))
        ghCard.addView(UiKit.secondary(this, "💾 Save GitHub CI Settings") {
            AutoManageCore.setGithubRepo(this, repoF.text.toString())
            AutoManageCore.setGithubToken(this, tokF.text.toString())
            toast("GitHub settings saved ✅")
        }, UiKit.lp(this, 6))
        ghCard.addView(UiKit.secondary(this, "⬆ Push Approved Code + CI Workflow to GitHub") {
            val approved = latestApprovedProposal()
            if (approved == null) { toast("Blocked: Pehle AI Plan tab mein proposal Approve karo!"); return@secondary }
            confirmAction("Push to GitHub?", "Approved v${approved.newVersion} source + CI workflow ko ${AutoManageCore.githubRepo(this)} par push karein?") {
                val wfFile = File(workDir, ".github/workflows/autocut-ci.yml")
                wfFile.parentFile?.mkdirs()
                wfFile.writeText(AutoManageCore.generateGithubActionsWorkflow())
                toast("GitHub par push ho raha hai…")
                bg({
                    AutoManageCore.pushDirectoryToGithub(
                        AutoManageCore.githubRepo(this),
                        AutoManageCore.githubToken(this),
                        "friday-update-${approved.newVersion}",
                        workDir,
                        "FRIDAY AutoManage v${approved.newVersion}",
                        isWebsitePages = false
                    )
                }) { r ->
                    @Suppress("UNCHECKED_CAST")
                    val p = r as? Pair<Int, String>
                    toast(p?.second ?: "GitHub error: ${(r as? Throwable)?.message}")
                }
            }
        }, UiKit.lp(this, 6))
        content.addView(ghCard, UiKit.lp(this, 10))
    }

    /** Writes ONLY changed AutoCut source files IN-PLACE into CodeAssist's linked folder (reusing ForgeStore.caTree). */
    private fun syncToCodeAssistInPlace() {
        if (!ForgeCa.installed(this)) {
            toast("CodeAssist install nahi hai — Play Store khol raha hoon.")
            ForgeCa.playStore(this)
            return
        }
        val treeStr = ForgeStore.caTree(this)
        if (treeStr.isNullOrBlank()) {
            toast("Pehle Friday -> App Builder mein CodeAssist folder permission link karo, ya First-Time Import ZIP use karo.")
            return
        }
        toast("CodeAssist folder mein in-place sync ho raha hai…")
        bg({
            val tree = Uri.parse(treeStr)
            val rootDocId = DocumentsContract.getTreeDocumentId(tree)
            val projectsId = if (rootDocId.endsWith("/projects")) rootDocId else "$rootDocId/projects"
            var targetFolderId: String? = null
            contentResolver.query(
                DocumentsContract.buildChildDocumentsUriUsingTree(tree, projectsId),
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0)
                    val name = c.getString(1).lowercase(Locale.US)
                    if (name.contains("autocut") || name.contains("bolcut")) {
                        targetFolderId = id
                        break
                    }
                }
            }
            val folderId = targetFolderId ?: return@bg "AutoCut folder CodeAssist mein nahi mila — pehle 'First-Time Import ZIP' karo."
            val workDir = AutoManageCore.workingSourceDir(rootWorkspace)
            var updated = 0
            workDir.walkTopDown().filter { it.isFile }.forEach { f ->
                val rel = f.relativeTo(workDir).path.replace('\\', '/')
                if (rel.endsWith(".jks") || rel.contains("keystore")) return@forEach
                val docId = "$folderId/$rel"
                try {
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(tree, docId)
                    val existing = try { contentResolver.openInputStream(docUri)?.use { it.readBytes() } } catch (_: Exception) { null }
                    val newBytes = f.readBytes()
                    if (existing != null && existing.contentEquals(newBytes)) return@forEach
                    if (existing != null) {
                        contentResolver.openOutputStream(docUri, "wt")?.use { it.write(newBytes) }
                        updated++
                    }
                } catch (_: Exception) {}
            }
            "In-place sync done: $updated file(s) updated in existing CodeAssist project. Opening CodeAssist…"
        }) { res ->
            toast(res.toString())
            if (res.toString().startsWith("In-place sync done")) ForgeCa.launch(this)
        }
    }

    private fun importZipToCodeAssist() {
        val workDir = AutoManageCore.workingSourceDir(rootWorkspace)
        val outZip = File(AutoManageCore.exportRoot(this), "AutoCut_Studio_Project.zip")
        AutoManageCore.exportDirectoryToZip(workDir, outZip)
        val uri = Uri.parse("content://${AnyFileProvider.AUTHORITY}/" + Uri.encode(outZip.canonicalPath, "/"))
        val i = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/zip")
            if (ForgeCa.installed(this@AutoManageActivity)) setPackage(Forge.CA_PKG)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            startActivity(i)
            toast("CodeAssist import opened ✅")
        } catch (_: Exception) {
            shareFile(outZip, "application/zip", "Import AutoCut ZIP into CodeAssist")
        }
    }

    private fun exportSourceZip() {
        val workDir = AutoManageCore.workingSourceDir(rootWorkspace)
        val outZip = File(AutoManageCore.exportRoot(this), "AutoCut_Updated_Source.zip")
        AutoManageCore.exportDirectoryToZip(
            workDir,
            outZip,
            mapOf(".github/workflows/autocut-ci.yml" to AutoManageCore.generateGithubActionsWorkflow())
        )
        shareFile(outZip, "application/zip", "Share AutoCut Source ZIP")
    }

    // ------------------------------------------------------------------ TAB 4: WEBSITE MANAGER
    private fun renderWebsite() {
        val siteDir = AutoManageCore.workingSiteDir(rootWorkspace)
        val siteFiles = AutoManageCore.listWorkspaceFiles(siteDir)

        val editCard = UiKit.box(this)
        editCard.addView(UiKit.label(this, "🌐 AutoCut Studio Website Manager"))
        editCard.addView(UiKit.helper(this, "Workspace files: ${siteFiles.size} · Har edit se pehle backup banta hai aur bina explicit Approval ke kuch live nahi hota."))

        val verF = UiKit.field(this, "Version (e.g. 0.9.0)", "0.9.0")
        val apkUrlF = UiKit.field(this, "APK Download Link (optional)", "")
        val descF = UiKit.field(this, "Website description", "AutoCut Studio — Auto video editor for Indian creators")
        val logF = UiKit.field(this, "Changelog / What's new", "Bug fixes & faster cuts").apply { isSingleLine = false; maxLines = 4 }
        editCard.addView(verF, UiKit.lp(this, 6))
        editCard.addView(apkUrlF, UiKit.lp(this, 6))
        editCard.addView(descF, UiKit.lp(this, 6))
        editCard.addView(logF, UiKit.lp(this, 6))

        editCard.addView(UiKit.primary(this, "✅ Approve & Stage Website Update (with Backup)") {
            val spec = AutoManageCore.SiteUpdateSpec(
                verF.text.toString().trim(),
                logF.text.toString().trim(),
                descF.text.toString().trim(),
                apkUrlF.text.toString().trim()
            )
            confirmAction("Approve Website Update?", "Backup bana kar local staged website ko v${spec.version} par update karein? (Live site abhi overwrite nahi hogi.)") {
                val prop = AutoManageCore.ApprovalGate.approve(
                    AutoManageCore.UpdateProposal(
                        id = "site_" + System.currentTimeMillis(),
                        title = "Website Update v${spec.version}",
                        summary = spec.changelog,
                        bugsFound = emptyList(),
                        improvements = emptyList(),
                        newVersion = spec.version,
                        changelog = spec.changelog,
                        fileEdits = emptyList(),
                        siteUpdate = spec
                    )
                )
                AutoManageCore.saveProposal(rootWorkspace, prop)
                val (bk, mod) = AutoManageCore.updateWebsiteFilesInPlace(rootWorkspace, prop)
                toast("Backup ${bk.id} saved · Staged ${mod.joinToString()} ✅")
                render()
            }
        }, UiKit.lp(this, 8))

        editCard.addView(UiKit.secondary(this, "👁 Preview Staged Website (WebView)") { previewStagedSite() }, UiKit.lp(this, 6))
        content.addView(editCard, UiKit.lp(this, 6))

        // Live Publish Options (ALL Approval-Gated)
        val pubCard = UiKit.box(this)
        pubCard.addView(UiKit.label(this, "🚀 Live Publish Options (Approval Required)"))
        pubCard.addView(UiKit.helper(this, "• autocutstudio.sites.tab.bot: Export Site ZIP -> Tab ko WhatsApp par bhej de (1-tap live publish).\n• GitHub Pages: Neeche repo + token save karo -> direct same live URL update hoga.\n• Netlify Drop: Friday ka existing browser publish."))

        pubCard.addView(UiKit.primary(this, "📤 Export Site ZIP (Send to Tab for Live Site)") {
            confirmAction("Export Approved Site ZIP?", "Staged website ka ready ZIP export karein (Tab ko bhejne ke liye)?") {
                val outZip = File(AutoManageCore.exportRoot(this), "AutoCut_Website_Ready.zip")
                AutoManageCore.exportDirectoryToZip(siteDir, outZip)
                shareFile(outZip, "application/zip", "Send Site ZIP to Tab")
            }
        }, UiKit.lp(this, 8))

        val ghSiteRepoF = UiKit.field(this, "GitHub Pages repo (e.g. nishant/autocut-studio)", AutoManageCore.githubSiteRepo(this))
        val ghBranchF = UiKit.field(this, "Branch (default: main)", AutoManageCore.githubBranch(this))
        val ghTokF = UiKit.field(this, "GitHub PAT (repo scope)", AutoManageCore.githubToken(this), password = true)
        pubCard.addView(ghSiteRepoF, UiKit.lp(this, 8))
        pubCard.addView(ghBranchF, UiKit.lp(this, 6))
        pubCard.addView(ghTokF, UiKit.lp(this, 6))
        pubCard.addView(UiKit.secondary(this, "💾 Save GitHub Pages Settings") {
            AutoManageCore.setGithubSiteRepo(this, ghSiteRepoF.text.toString())
            AutoManageCore.setGithubBranch(this, ghBranchF.text.toString())
            AutoManageCore.setGithubToken(this, ghTokF.text.toString())
            toast("GitHub Pages settings saved ✅")
        }, UiKit.lp(this, 6))

        pubCard.addView(UiKit.primary(this, "🌍 Approve & Publish to GitHub Pages") {
            val repo = AutoManageCore.githubSiteRepo(this)
            val tok = AutoManageCore.githubToken(this)
            val br = AutoManageCore.githubBranch(this)
            confirmAction("Publish Live to GitHub Pages?", "Staged website files ko $repo ($br) par live overwrite karein?") {
                toast("GitHub Pages par publish ho raha hai…")
                bg({
                    AutoManageCore.pushDirectoryToGithub(repo, tok, br, siteDir, "FRIDAY AutoManage Website Update", isWebsitePages = true)
                }) { res ->
                    @Suppress("UNCHECKED_CAST")
                    val p = res as? Pair<Int, String>
                    toast(p?.second ?: "Publish error: ${(res as? Throwable)?.message}")
                }
            }
        }, UiKit.lp(this, 6))

        pubCard.addView(UiKit.secondary(this, "⏪ Rollback Website to Original v0.8.0") {
            confirmAction("Rollback Website?", "Website workspace ko original v0.8.0 par restore karein?") {
                val n = AutoManageCore.rollback(rootWorkspace, "site", "ORIGINAL")
                toast("Website restored ($n files) ✅")
                render()
            }
        }, UiKit.lp(this, 6))
        content.addView(pubCard, UiKit.lp(this, 10))
    }

    private fun previewStagedSite() {
        val page = File(AutoManageCore.workingSiteDir(rootWorkspace), "page.html")
        if (!page.exists()) { toast("page.html missing in workspace"); return }
        val wv = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.allowFileAccess = true
            loadDataWithBaseURL("file://${page.parentFile?.absolutePath}/", page.readText(), "text/html", "UTF-8", null)
        }
        AlertDialog.Builder(this).setTitle("Staged Website Preview").setView(wv).setPositiveButton("Close", null).show()
    }

    private fun latestApprovedProposal(): AutoManageCore.UpdateProposal? =
        AutoManageCore.listProposals(rootWorkspace).firstOrNull { it.status == AutoManageCore.ProposalStatus.APPROVED }

    private fun confirmAction(title: String, msg: String, onYes: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(msg)
            .setPositiveButton("Approve") { _, _ -> onYes() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun shareFile(f: File, mime: String, chooserTitle: String) {
        val uri = Uri.parse("content://${AnyFileProvider.AUTHORITY}/" + Uri.encode(f.canonicalPath, "/"))
        val i = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try { startActivity(Intent.createChooser(i, chooserTitle)) } catch (e: Exception) { toast("Share failed: ${e.message}") }
    }
}

/**
 * v0.9.5 Voice & Chat Slice for Autonomous App & Website Management (works from main screen & orb overlay).
 * Supported voice commands:
 *  - "autocut manager kholo" / "app manager open karo"
 *  - "autocut stats batao" / "autocut downloads kitne hue" / "autocut reviews sunao"
 *  - "autocut analyze karo" / "autocut bugs check karo"
 *  - "autocut backup lo"
 *  - "autocut website update karo"
 *  - "autocut codeassist mein kholo"
 *  - "autocut rollback" / "autocut approve"
 */
object V170AutoManage : V146.Slice {
    const val ID = "auto_manage"
    @Volatile var enabled = true

    override val TOOLS: List<HfTools.T> = listOf(
        HfTools.T(
            ID, V146T.E, "🤖 AutoCut App & Site Manager",
            "Manages Nishant's AutoCut Studio app & website: live stats/downloads/reviews, AI code analysis, automatic backups/rollback, CodeAssist in-place sync, and approval-gated website updates.",
            listOf(V146T.s("action", "monitor | stats | analyze | backup | code | website | approve | rollback")),
            V146T.S, V146T.H, false, "n:$ID",
            V146T.k("autocut manager", "app manager", "autocut stats", "autocut downloads", "autocut reviews", "autocut analyze", "autocut backup", "autocut website", "autocut rollback"),
            V146T.k("autocut stats batao", "autocut analyze karo", "autocut website update karo", "autocut backup lo"),
            listOf("opened", "action")
        )
    )

    override val OVERRIDES: List<HfTools.T> get() = emptyList()

    private val SUBJECT = Regex("(?:autocut|auto cut|bolcut|app manager|site manager|website manager)")
    private val ACTION_STATS = Regex("(?:stats|stat|download|downloads|review|reviews|rating|feedback|kitne|sunao|batao)")
    private val ACTION_ANALYZE = Regex("(?:analyz|analyse|bug|bugs|improve|scan|audit|plan)")
    private val ACTION_BACKUP = Regex("(?:backup|snapshot|save karo)")
    private val ACTION_ROLLBACK = Regex("(?:rollback|restore|undo|purana)")
    private val ACTION_WEB = Regex("(?:website|site|changelog|publish|github pages)")
    private val ACTION_CODE = Regex("(?:codeassist|code assist|code|build|apk|github)")
    private val ACTION_APPROVE = Regex("(?:approve|approval|confirm)")

    override fun route(t: String, raw: String): HfRouter.Route? {
        if (!enabled) return null
        val s = " ${t.lowercase(Locale.US)} "
        if (!SUBJECT.containsMatchIn(s)) return null
        val act = when {
            ACTION_BACKUP.containsMatchIn(s) -> "backup"
            ACTION_ROLLBACK.containsMatchIn(s) -> "rollback"
            ACTION_APPROVE.containsMatchIn(s) -> "approve"
            ACTION_ANALYZE.containsMatchIn(s) -> "analyze"
            ACTION_WEB.containsMatchIn(s) -> "website"
            ACTION_CODE.containsMatchIn(s) -> "code"
            ACTION_STATS.containsMatchIn(s) -> "stats"
            else -> "monitor"
        }
        return V146T.r(ID, mapOf("action" to act), "v0.9.5 auto_manage:$act")
    }

    override fun native(ctx: android.content.Context, name: String, a: Map<String, String>, heard: String): HfResults.R? {
        if (name != ID) return null
        val act = a["action"].orEmpty().ifBlank { "monitor" }
        val ws = AutoManageCore.ensureWorkspaceInitialized(ctx)

        return when (act) {
            "backup" -> {
                val b1 = AutoManageCore.createBackup(ws, "source", "voice_backup")
                val b2 = AutoManageCore.createBackup(ws, "site", "voice_backup")
                val msg = "Backup ban gaya boss — source (${b1.fileCount} files) aur website (${b2.fileCount} files) dono safe hain."
                HandsFree.show(ID, "🛟 $msg", msg, mapOf("opened" to "false", "action" to "backup"))
            }
            "stats" -> {
                AutoManageActivity.open(ctx, AutoManageActivity.TAB_MONITOR, "refresh_stats")
                val snap = AutoManageCore.fetchLiveMonitor(AutoManageCore.siteUrl(ctx), AutoManageCore.adminKey(ctx))
                val spoken = if (snap.error != null) {
                    "AutoCut site check mein issue aaya: ${snap.error.take(60)}. Monitor tab khol diya hai."
                } else if (snap.hasAdminStats) {
                    "AutoCut live hai v${snap.liveVersion} par. Total ${snap.downloadsTotal} downloads, ${snap.signupsTotal} signups, aur ${snap.feedbackTotal} reviews hain (average rating ${snap.avgRating ?: "N/A"})."
                } else {
                    "AutoCut live hai v${snap.liveVersion} par, ${snap.feedbackTotal} public reviews hain (rating ${snap.avgRating ?: "N/A"}). Private downloads dekhne ke liye Monitor tab mein admin key save karo."
                }
                HandsFree.show(ID, "📊 $spoken", spoken, mapOf("opened" to "true", "action" to "stats"))
            }
            "analyze" -> {
                AutoManageActivity.open(ctx, AutoManageActivity.TAB_PLAN, "analyze")
                val msg = "AutoCut AI analysis shuru kar diya hai — report aur diffs AI Plan tab mein milenge, approval ke baad hi edit hoga."
                HandsFree.show(ID, "🧠 $msg", msg, mapOf("opened" to "true", "action" to "analyze"))
            }
            "website" -> {
                AutoManageActivity.open(ctx, AutoManageActivity.TAB_WEB)
                val msg = "AutoCut Website Manager khol diya hai — preview dekh kar Approve dabane par hi update hoga."
                HandsFree.show(ID, "🌐 $msg", msg, mapOf("opened" to "true", "action" to "website"))
            }
            "code" -> {
                AutoManageActivity.open(ctx, AutoManageActivity.TAB_CODE)
                val msg = "AutoCut Code & Build tab khol diya hai — yahin se CodeAssist in-place sync ya GitHub build chalega."
                HandsFree.show(ID, "💻 $msg", msg, mapOf("opened" to "true", "action" to "code"))
            }
            "rollback" -> {
                AutoManageActivity.open(ctx, AutoManageActivity.TAB_CODE)
                val msg = "Rollback screen khol di hai — backup choose karke confirm dabao."
                HandsFree.show(ID, "⏪ $msg", msg, mapOf("opened" to "true", "action" to "rollback"))
            }
            "approve" -> {
                AutoManageActivity.open(ctx, AutoManageActivity.TAB_PLAN)
                val msg = "Pending proposals khol diye hain — safety ke liye screen par Approve button tap karo."
                HandsFree.show(ID, "✅ $msg", msg, mapOf("opened" to "true", "action" to "approve"))
            }
            else -> {
                AutoManageActivity.open(ctx, AutoManageActivity.TAB_MONITOR)
                val msg = "AutoCut App & Site Manager khol diya hai."
                HandsFree.show(ID, "🤖 $msg", msg, mapOf("opened" to "true", "action" to "monitor"))
            }
        }
    }
}
