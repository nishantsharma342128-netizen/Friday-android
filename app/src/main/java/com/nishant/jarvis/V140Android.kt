package com.nishant.jarvis

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.speech.RecognizerIntent
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// ================================================================================================ v1.40 EDITH × CodeAssist (Android glue)

/** Projects (one JSON each in filesDir/forge), the ready templates (assets/forge), current project, CodeAssist folder link. */
object ForgeStore {
    private const val PREFS = "jarvis_v140"
    private fun sp(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun dir(ctx: Context) = File(ctx.filesDir, "forge").apply { mkdirs() }
    @Volatile private var tplCache: List<Forge.Template>? = null

    fun templates(ctx: Context): List<Forge.Template> = tplCache ?: try {
        val am = ctx.assets
        val ids = JSONArray(am.open("forge/index.json").bufferedReader().readText())
        (0 until ids.length()).map { i ->
            val id = ids.getString(i)
            Forge.templateFrom(am.open("forge/$id/meta.json").bufferedReader().readText()) { rel -> am.open("forge/$id/$rel").bufferedReader().readText() }
        }.also { tplCache = it }
    } catch (_: Exception) { emptyList() }

    @Volatile private var stackTplCache: List<Forge.Template>? = null
    /** v1.42 Kotlin + XML and Compose ready apps (assets/forge/index_stacks.json; index.json stays the 11 Java ones). */
    fun stackTemplates(ctx: Context): List<Forge.Template> = stackTplCache ?: try {
        val am = ctx.assets
        val ids = JSONArray(am.open("forge/index_stacks.json").bufferedReader().readText())
        (0 until ids.length()).map { i ->
            val id = ids.getString(i)
            Forge.templateFrom(am.open("forge/$id/meta.json").bufferedReader().readText()) { rel -> am.open("forge/$id/$rel").bufferedReader().readText() }
        }.also { stackTplCache = it }
    } catch (_: Exception) { emptyList() }
    fun templatesFor(ctx: Context, stack: AppStack): List<Forge.Template> = if (stack == AppStack.JAVA_XML) templates(ctx) else stackTemplates(ctx).filter { it.stack == stack }
    /** Picker: "java" (default, as before) / "kotlin" / "compose" / "auto". */
    fun stackChoice(ctx: Context): String = Stacks.cleanChoice(sp(ctx).getString("stack", "java"))
    /** v1.44 Design Kit pick (palette + UI style) for new apps. */
    fun kitChoice(ctx: Context): DesignKit.Choice = DesignKit.choice(sp(ctx).getString("kit_palette", "auto"), sp(ctx).getString("kit_style", "modern")).also { DesignKit.current = it }
    fun setKitChoice(ctx: Context, c: DesignKit.Choice) { sp(ctx).edit().putString("kit_palette", c.palette).putString("kit_style", c.style).apply(); DesignKit.current = c }
    fun setStackChoice(ctx: Context, c: String) = sp(ctx).edit().putString("stack", Stacks.cleanChoice(c)).apply()

    fun list(ctx: Context): List<Forge.Project> = (dir(ctx).listFiles { f -> f.name.endsWith(".json") } ?: emptyArray())
        .mapNotNull { try { Forge.Project.parse(it.readText()) } catch (_: Exception) { null } }.sortedByDescending { it.updated }

    fun get(ctx: Context, id: String?): Forge.Project? = if (id.isNullOrBlank()) null else try { File(dir(ctx), "$id.json").takeIf { it.exists() }?.readText()?.let { Forge.Project.parse(it) } } catch (_: Exception) { null }
    fun save(ctx: Context, p: Forge.Project) { File(dir(ctx), "${p.id}.json").writeText(p.toJson()); setCurrent(ctx, p.id) }
    fun delete(ctx: Context, id: String) { File(dir(ctx), "$id.json").delete(); if (sp(ctx).getString("current", null) == id) sp(ctx).edit().remove("current").apply() }
    fun current(ctx: Context): Forge.Project? = get(ctx, sp(ctx).getString("current", null)) ?: list(ctx).firstOrNull()
    fun setCurrent(ctx: Context, id: String) { sp(ctx).edit().putString("current", id).putLong("active", System.currentTimeMillis()).apply() }
    fun touch(ctx: Context) = sp(ctx).edit().putLong("active", System.currentTimeMillis()).apply()
    fun active(ctx: Context): Boolean = System.currentTimeMillis() - sp(ctx).getLong("active", 0L) < 60 * 60_000L
    fun caTree(ctx: Context): String? = sp(ctx).getString("ca_tree", null)
    fun setCaTree(ctx: Context, uri: String?) = sp(ctx).edit().apply { if (uri == null) remove("ca_tree") else putString("ca_tree", uri) }.apply()
    var planFirst: Boolean
        get() = AppCtx.get()?.let { sp(it).getBoolean("plan_first", true) } ?: true
        set(v) { AppCtx.get()?.let { sp(it).edit().putBoolean("plan_first", v).apply() } }
    var autoOpen: Boolean
        get() = AppCtx.get()?.let { sp(it).getBoolean("auto_open", true) } ?: true
        set(v) { AppCtx.get()?.let { sp(it).edit().putBoolean("auto_open", v).apply() } }
    /** v1.40: watch CodeAssist after a handoff and fix new build errors by itself (accessibility + folder link). */
    var autoFix: Boolean
        get() = AppCtx.get()?.let { sp(it).getBoolean("auto_fix", true) } ?: true
        set(v) { AppCtx.get()?.let { sp(it).edit().putBoolean("auto_fix", v).apply() }; if (!v) try { ForgeWatch.stop() } catch (_: Throwable) {} }

    /** EDITH chat lines for the builder screen (last 40). */
    fun chat(ctx: Context): List<Pair<String, String>> = try { val a = JSONArray(sp(ctx).getString("chat", "[]")); (0 until a.length()).map { a.getJSONObject(it).let { o -> o.optString("w") to o.optString("t") } } } catch (_: Exception) { emptyList() }
    fun addChat(ctx: Context, who: String, text: String) {
        val l = (chat(ctx) + (who to text)).takeLast(40)
        sp(ctx).edit().putString("chat", JSONArray().apply { l.forEach { put(JSONObject().put("w", it.first).put("t", it.second)) } }.toString()).apply()
    }
    fun clearChat(ctx: Context) = sp(ctx).edit().remove("chat").apply()

    fun newId(): String = java.lang.Long.toString(System.currentTimeMillis(), 36) + (100 + (Math.random() * 800).toInt())
}

/** Everything that talks to CodeAssist: installed?, zip import, Documents copy, in-place writes through its folder, reading its error panel. */
object ForgeCa {
    fun installed(ctx: Context): Boolean = try { ctx.packageManager.getPackageInfo(Forge.CA_PKG, 0); true } catch (_: Exception) { false }

    fun intentOf(s: Forge.IntentSpec): Intent = Intent(s.action).apply {
        if (s.pkg != null) setPackage(s.pkg)
        if (s.data != null && s.type != null) setDataAndType(Uri.parse(s.data), s.type) else if (s.data != null) data = Uri.parse(s.data) else if (s.type != null) type = s.type
        for ((k, v) in s.extras) if (k.endsWith("STREAM") || k.endsWith("INITIAL_URI")) putExtra(k, Uri.parse(v)) else putExtra(k, v)
        if (s.grantRead) addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (s.newTask) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun playStore(ctx: Context) {
        try { ctx.startActivity(intentOf(Forge.playStoreSpec(true))) } catch (_: Exception) { try { ctx.startActivity(intentOf(Forge.playStoreSpec(false))) } catch (_: Exception) {} }
    }

    fun launch(ctx: Context): Boolean = try { ctx.packageManager.getLaunchIntentForPackage(Forge.CA_PKG)?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } ?: false } catch (_: Exception) { false }

    /** The zip in filesDir/edith_export (served by ShareProvider as content://…/<Name>.zip). */
    fun writeZip(ctx: Context, p: Forge.Project): File {
        val d = File(ctx.filesDir, "edith_export").apply { mkdirs() }
        val f = File(d, p.folder + ".zip")
        f.writeBytes(Forge.zip(p, EdithAiApps.ownKey()))
        return f
    }

    /** v1.41: CodeAssist's own package (filesDir/edith_export/<Name>.caproj, served as content://…/<Name>.caproj, application/x-caproj). */
    fun writeCaproj(ctx: Context, p: Forge.Project): File {
        val d = File(ctx.filesDir, "edith_export").apply { mkdirs() }
        val f = File(d, p.folder + "." + Caproj.EXT)
        f.writeBytes(Caproj.bytes(p, EdithAiApps.ownKey()))
        return f
    }

    /** Copy to Documents/JARVIS_Apps/<Name>/ (+ <Name>.caproj + <Name>.zip) so he can see / import it by hand too. Best effort. */
    fun exportDocuments(ctx: Context, p: Forge.Project, zip: File?, caproj: File? = null): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        return try {
            val base = "Documents/JARVIS_Apps/"
            for ((rel, body) in Forge.exportFiles(p, EdithAiApps.ownKey())) {
                val dirPart = rel.substringBeforeLast('/', "")
                writeDoc(ctx, base + p.folder + "/" + (if (dirPart.isEmpty()) "" else "$dirPart/"), rel.substringAfterLast('/'), body.toByteArray(Charsets.UTF_8), "text/plain")
            }
            if (zip != null) writeDoc(ctx, base, zip.name, zip.readBytes(), "application/zip")
            if (caproj != null) writeDoc(ctx, base, caproj.name, caproj.readBytes(), "application/octet-stream")
            true
        } catch (_: Exception) { false }
    }

    private fun writeDoc(ctx: Context, relPath: String, name: String, bytes: ByteArray, mime: String) {
        val cr = ctx.contentResolver
        val coll = MediaStore.Files.getContentUri("external")
        var uri: Uri? = null
        try {
            cr.query(coll, arrayOf(MediaStore.MediaColumns._ID), "${MediaStore.MediaColumns.RELATIVE_PATH}=? AND ${MediaStore.MediaColumns.DISPLAY_NAME}=?", arrayOf(relPath, name), null)?.use { c ->
                if (c.moveToFirst()) uri = android.content.ContentUris.withAppendedId(coll, c.getLong(0))
            }
        } catch (_: Exception) {}
        if (uri == null) uri = cr.insert(coll, ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, mime); put(MediaStore.MediaColumns.RELATIVE_PATH, relPath) })
        uri?.let { u -> cr.openOutputStream(u, "wt")?.use { it.write(bytes) } }
    }

    // ---- CodeAssist's folder (its DocumentsProvider; he grants it once)
    fun linkIntent(): Intent = intentOf(Forge.linkFolderSpec()).apply { addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) }

    fun onLinked(ctx: Context, uri: Uri): Boolean {
        if (uri.authority != Forge.CA_DOCS) return false
        try { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } catch (_: Exception) {}
        ForgeStore.setCaTree(ctx, uri.toString()); return true
    }

    fun unlink(ctx: Context) {
        ForgeStore.caTree(ctx)?.let { try { ctx.contentResolver.releasePersistableUriPermission(Uri.parse(it), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } catch (_: Exception) {} }
        ForgeStore.setCaTree(ctx, null)
    }

    fun linked(ctx: Context): Boolean = ForgeStore.caTree(ctx) != null

    private fun projectsDocId(tree: Uri): String {
        val id = DocumentsContract.getTreeDocumentId(tree)
        return if (id.endsWith("/projects")) id else if (id.endsWith("/codeassist")) "$id/projects" else "$id/codeassist/projects"
    }

    private fun children(ctx: Context, tree: Uri, docId: String): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        try {
            ctx.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId), arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                while (c.moveToNext()) out.add(c.getString(0) to c.getString(1))
            }
        } catch (_: Exception) {}
        return out
    }

    private fun readText(ctx: Context, tree: Uri, docId: String): String? = try { ctx.contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, docId))?.use { it.readBytes().toString(Charsets.UTF_8) } } catch (_: Exception) { null }

    /** CodeAssist folder that holds this project (by our marker file), or null. */
    fun findFolder(ctx: Context, p: Forge.Project): String? {
        val tree = ForgeStore.caTree(ctx)?.let { Uri.parse(it) } ?: return null
        val pid = projectsDocId(tree)
        val folders = HashMap<String, String?>()
        for ((id, name) in children(ctx, tree, pid)) if (!name.startsWith(".")) folders[id] = readText(ctx, tree, "$id/${Forge.MARKER}")
        return Forge.pickCaFolder(p, folders)
    }

    private fun ensureDir(ctx: Context, tree: Uri, parent: String, name: String): String {
        val id = "$parent/$name"
        if (children(ctx, tree, parent).any { it.first == id }) return id
        return DocumentsContract.createDocument(ctx.contentResolver, DocumentsContract.buildDocumentUriUsingTree(tree, parent), DocumentsContract.Document.MIME_TYPE_DIR, name)?.let { DocumentsContract.getDocumentId(it) } ?: id
    }

    /** Write the project straight into CodeAssist's copy (fix loop without a second import). Returns changed file count or -1. */
    fun writeInPlace(ctx: Context, p: Forge.Project, folderId: String, removed: Collection<String>): Int {
        val tree = ForgeStore.caTree(ctx)?.let { Uri.parse(it) } ?: return -1
        val cr = ctx.contentResolver
        var n = 0
        for ((rel, body) in Caproj.inPlaceFiles(p, EdithAiApps.ownKey())) {   // v1.41: sources only — never CodeAssist's model / gradle files
            val existing = readText(ctx, tree, "$folderId/$rel")
            if (existing == body) continue
            val parts = rel.split('/')
            var dir = folderId
            for (seg in parts.dropLast(1)) dir = ensureDir(ctx, tree, dir, seg)
            val docId = "$dir/${parts.last()}"
            val uri = if (existing != null) DocumentsContract.buildDocumentUriUsingTree(tree, docId)
                else DocumentsContract.createDocument(cr, DocumentsContract.buildDocumentUriUsingTree(tree, dir), "text/plain", parts.last()) ?: continue
            cr.openOutputStream(uri, "wt")?.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            n++
        }
        for (rel in removed) try { DocumentsContract.deleteDocument(cr, DocumentsContract.buildDocumentUriUsingTree(tree, "$folderId/$rel")); n++ } catch (_: Exception) {}
        return n
    }

    enum class How { IN_PLACE, IMPORT, NOT_INSTALLED, SAVED_ONLY }

    /** Hand the project to CodeAssist the best way available. Returns how, plus a Hinglish line to show/speak. */
    fun deliver(ctx: Context, p: Forge.Project, open: Boolean = true, removed: Collection<String> = emptyList()): Pair<How, String> {
        val zip = try { writeZip(ctx, p) } catch (_: Exception) { null }
        val cap = try { writeCaproj(ctx, p) } catch (_: Exception) { null }
        val docs = exportDocuments(ctx, p, zip, cap)
        val where = if (docs) "Documents/JARVIS_Apps/${p.folder}" else "Friday ke projects"
        if (!installed(ctx)) return How.NOT_INSTALLED to "Project ready ($where). CodeAssist install nahi hai — Play Store se free install karo, phir \"CodeAssist mein bhejo\" bolo."
        val folder = try { findFolder(ctx, p) } catch (_: Exception) { null }
        if (folder != null) {
            val n = try { writeInPlace(ctx, p, folder, removed) } catch (_: Exception) { -1 }
            if (n >= 0) {
                if (open) { launch(ctx); try { ForgeWatch.start(ctx, p) } catch (_: Throwable) {} }
                return How.IN_PLACE to (if (n == 0) "CodeAssist mein pehle se latest hai." else "CodeAssist ke project mein $n file update kar di.") + " Wahan ▶ Run dabao."
            }
        }
        if (zip == null && cap == null) return How.SAVED_ONLY to "Package nahi ban paya, project $where mein hai."
        if (!open) return How.SAVED_ONLY to "Project $where mein save hai (${p.folder}.caproj)."
        val again = if (p.sentAt > 0 && !linked(ctx)) " (Dobara bheja to naya copy banega — \"CodeAssist folder jodo\" karo to fix seedha usi project mein jayega.)" else ""
        // v1.41: CodeAssist's own .caproj first (its import preview → Import), the old .zip only as a fallback
        if (cap != null) try {
            ctx.startActivity(intentOf(Caproj.openSpec(ShareProvider.uri(cap).toString())))
            try { ForgeWatch.start(ctx, p) } catch (_: Throwable) {}
            return How.IMPORT to "CodeAssist mein bhej diya — wahan \"Import\" dabao, phir ▶ Run. Na khule to: ${Caproj.importSteps(p.folder)}.$again"
        } catch (_: Exception) {}
        if (zip != null) try {
            ctx.startActivity(intentOf(Forge.openZipSpec(ShareProvider.uri(zip).toString())))
            try { ForgeWatch.start(ctx, p) } catch (_: Throwable) {}
            return How.IMPORT to "CodeAssist mein bhej diya — wahan project import hoga, phir ▶ Run dabao. Na khule to: ${Caproj.importSteps(p.folder)}.$again"
        } catch (_: Exception) {}
        launch(ctx)
        return How.IMPORT to "CodeAssist khol diya. Wahan: ${Caproj.importSteps(p.folder)}."
    }

    /** Text on CodeAssist's screen (its build/error panel) through JARVIS's accessibility service; null if not possible. */
    fun readScreen(): Pair<String?, String> {
        val svc = JarvisAccessibilityService.instance ?: return null to "Accessibility ON nahi hai (Settings → Accessibility → Friday)."
        val snap = try { ScreenNodes.snapshot(svc) } catch (_: Throwable) { return null to "Screen padh nahi paya." }
        if (snap.pkg != Forge.CA_PKG) return null to "Abhi CodeAssist screen pe nahi hai."
        val text = snap.nodes.flatMap { listOf(it.text, it.desc) }.filter { it.isNotBlank() }.distinct().joinToString("\n")
        return text to "CodeAssist ki screen se padha."
    }

    fun clipboard(ctx: Context): String? = try { (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString() } catch (_: Exception) { null }
}

/** The EDITH app pipeline: plan → Gemini → parse → normalize → validate (+1 repair) → save → CodeAssist. Background thread, callbacks on main. */
object ForgeEngine {
    private val main = Handler(Looper.getMainLooper())
    @Volatile var busy = false
    @Volatile var cancel = false
    interface Ui { fun status(s: String); fun done(p: Forge.Project?, msg: String, plan: Forge.Plan? = null, ok: Boolean = true) }

    private fun post(f: () -> Unit) = main.post { try { f() } catch (_: Throwable) {} }
    /** v1.41: every EDITH call goes through the AI Brain router (Gemini + his free providers, auto fallback). */
    @Volatile var lastBy: List<String> = emptyList()
    private fun ai(ctx: Context, role: FreeAi.Role, system: String, user: String, ui: Ui, maxTok: Int = 16000, accept: ((String) -> Boolean)? = null): FreeAi.Answer =
        AiBrainRuntime.call(ctx, role, system, user, maxTok, accept, progress = { s -> post { ui.status("🧠 $s likh rahi hai…") } }, cancelled = { cancel })
    private fun caller(ctx: Context, ui: Ui) = ForgePro.Caller { role, system, user, maxTok, accept -> ai(ctx, role, system, user, ui, maxTok, accept) }
    private fun byLine(by: List<String>): String {
        val names = by.map { it.substringAfter(": ") }.distinct()
        return if (names.isEmpty()) "" else "\n🧠 " + names.joinToString(" + ")
    }

    fun hasKey() = Prefs.apiKey.isNotBlank() || (AppCtx.ctx?.let { AiBrainRuntime.any(it) } ?: false)
    private const val NO_KEY = "Custom app ke liye ek free AI key chahiye — Settings → 🧠 AI Brain (Gemini / Groq / OpenRouter / Mistral, sab free)."

    fun fromTemplate(ctx: Context, tp: Forge.Template, name: String? = null): Forge.Project {
        val nm = name ?: tp.title
        // v1.42: Kotlin / Compose copies get their own package (…calculatorkotlin / …calculatorcompose) so they never replace his Java app on the phone
        val pkg = Forge.pkgFor(Forge.folderName(nm) + if (tp.stack == AppStack.JAVA_XML) "" else tp.stack.badge, ForgeStore.list(ctx).map { it.pkg })
        val now = System.currentTimeMillis()
        val files = Forge.render(tp, nm, pkg, tp.color)
        return Forge.Project(ForgeStore.newId(), nm, pkg, tp.color, files, tp.permissions, tp.id, listOf("${tp.emoji} ${tp.title} (ready template)"), emptyList(), now, now, stack = tp.stack)
    }

    /** v1.42: which language this request gets (his words "kotlin mein …" > picker; Auto → EDITH decides). */
    fun stackFor(ctx: Context, request: String, plan: Forge.Plan? = null): AppStack = Stacks.resolve(ForgeStore.stackChoice(ctx), request, plan)

    fun plan(ctx: Context, request: String, ui: Ui) {
        if (busy) { ui.status("Ek kaam chal raha hai, ruko…"); return }
        busy = true; cancel = false
        val stack = stackFor(ctx, request)
        Thread {
            try {
                ui.let { post { it.status("Plan bana rahi hoon (${stack.label})…") } }
                val a = ai(ctx, FreeAi.Role.PLAN, "You are Friday, a senior Android developer. Answer only in the requested shape.", Forge.planPrompt(Stacks.strip(request), stack), ui, 1500) { it.contains("NAME", true) || it.contains("FEATURES", true) }
                val p = Forge.parsePlan(a.text, Forge.nameFrom(request))
                lastBy = listOf(a.by())
                busy = false
                post { ui.done(null, p.spoken() + " (${stack.label})" + "\n🧠 " + a.by(), plan = p) }
            } catch (e: Exception) { busy = false; post { ui.done(null, errLine(e), ok = false) } }
        }.start()
    }

    /** Few-shot: the matching verified template, else the 2-screen Notes app (style reference). */
    private fun example(ctx: Context, request: String, stack: AppStack = AppStack.JAVA_XML): String = try {
        val tps = ForgeStore.templatesFor(ctx, stack).ifEmpty { ForgeStore.templates(ctx) }
        ForgePro.fewShot(Forge.matchTemplate(request, tps) ?: tps.firstOrNull { it.id == "notes" || it.id.startsWith("notes_") } ?: tps.firstOrNull())
    } catch (_: Exception) { "" }

    /** New app. Template match without extra wishes = instant & verified; else the v1.41 pipeline (contract → chunks → review → checker → repair ≤ 2). */
    fun build(ctx: Context, request0: String, plan: Forge.Plan?, ui: Ui, forced: AppStack? = null) {
        if (busy) { ui.status("Ek kaam chal raha hai, ruko…"); return }
        val stack = forced ?: stackFor(ctx, request0, plan)
        val request = Stacks.strip(request0).ifBlank { request0 }
        val tps = ForgeStore.templatesFor(ctx, stack)
        var tp = Forge.matchTemplate(request, tps)
        var fallbackNote = ""
        if (tp == null && stack != AppStack.JAVA_XML && !hasKey()) {
            // no key + no ${stack.badge} version of this ready app → the verified Java one, said plainly
            Forge.matchTemplate(request, ForgeStore.templates(ctx))?.let { tp = it; fallbackNote = " (${it.title} ka ${stack.label} ready version abhi nahi hai, isliye Java + XML wala diya. ${stack.label} mein custom banane ke liye 🧠 AI Brain mein free key daalo.)" }
        }
        val extras = tp?.let { Forge.extraWishes(request, it) } ?: emptyList()
        if (tp != null && (extras.isEmpty() || !hasKey())) {
            val t = tp!!
            val p = fromTemplate(ctx, t).let { if (request0.isNotBlank()) it.copy(asks = it.asks + request0) else it }
            ForgeStore.save(ctx, p)
            val note = if (extras.isNotEmpty()) " (Extra cheezein \"${extras.joinToString(" ")}\" ke liye ek free AI key chahiye — Settings → 🧠 AI Brain, phir \"is app mein … add karo\" bolo.)" else ""
            ui.done(p, "${t.emoji} ${p.name} ready (${p.stack.chip}) — ready template, pehle se box pe CodeAssist se build karke check kiya hua.$note$fallbackNote${Stacks.handoffNote(p.stack)}")
            return
        }
        if (!hasKey()) { ui.done(null, "$NO_KEY Tab tak ready apps (${stack.label}) mein se chuno: " + tps.ifEmpty { ForgeStore.templates(ctx) }.joinToString(", ") { it.title } + ". Bada app? \"Tab se banwao\".", ok = false); return }
        busy = true; cancel = false
        Thread {
            try {
                val now = System.currentTimeMillis()
                val name0 = plan?.name ?: Forge.nameFrom(request, tp?.id, tps.associate { it.id to it.title })
                val taken = ForgeStore.list(ctx).map { it.pkg }
                val t0 = tp
                if (t0 != null) {
                    val p = fromTemplate(ctx, t0, name0)
                    post { ui.status("${t0.title} template (${p.stack.badge}) se shuru, ab \"${extras.joinToString(" ")}\" jod rahi hoon…") }
                    val a = ai(ctx, FreeAi.Role.CODE, ForgePro.system(p.pkg, p.name, p.stack), Forge.editPrompt(p, request), ui) { Forge.parseReply(it, p.pkg).ops.isNotEmpty() || it.contains("<<<ASK") }
                    val r = Forge.parseReply(a.text, p.pkg)
                    if (r.ask != null && r.ops.isEmpty()) { busy = false; post { ui.done(null, "Friday: " + r.ask, ok = false) }; return@Thread }
                    val out = finish(ctx, p, r, request, ui, fresh = false, by = listOf("Code: " + a.by()))
                    busy = false; post { ui.done(out.first, out.second, ok = out.third) }
                    return@Thread
                }
                val pkg = Forge.pkgFor(Forge.folderName(name0), taken)
                val acc = Forge.accentFor(name0)
                val p0 = Forge.Project(ForgeStore.newId(), name0, pkg, acc, Forge.scaffold(name0, pkg, acc, stack, EdithDeal.kitForNewBuild(ctx)), plan?.perms ?: emptyList(), null, emptyList(), emptyList(), now, now, stack = stack)
                val o = ForgePro.build(request, plan, p0, example(ctx, request, stack), caller(ctx, ui)) { s -> post { ui.status(s) } }
                if (o.ask != null) { busy = false; post { ui.done(null, "Friday: " + o.ask, ok = false) }; return@Thread }
                val p = Forge.commit(p0.copy(name = o.name), o.files, "build", System.currentTimeMillis(), request, o.perms)
                ForgeStore.save(ctx, p)
                lastBy = o.by
                busy = false
                post { ui.done(p, message(p, o), ok = o.issues.isEmpty()) }
            } catch (e: Exception) { busy = false; post { ui.done(null, errLine(e), ok = false) } }
        }.start()
    }

    private fun message(p: Forge.Project, o: ForgePro.Out): String {
        val checks = buildString {
            if (o.chunks > 1) append(" ${o.chunks} hisson mein likha,")
            if (o.reviewed) append(if (o.reviewChanged) " khud review karke sudhara," else " khud review kiya,")
            if (o.rounds > 0) append(" ${o.rounds} round fix,")
            if (o.ruleFixes.isNotEmpty()) append(" ${o.ruleFixes.size} chhoti galti auto-fix,")
        }.trimEnd(',')
        val head = o.say.ifBlank { "${p.name} ready." } + " (${p.stack.chip})"
        return (if (o.issues.isEmpty()) "$head Check kiya:$checks — CodeAssist ke liye ready ✅${Stacks.handoffNote(p.stack)}"
            else "$head Par ${o.issues.size} cheez abhi bhi theek nahi: " + o.issues.take(3).joinToString("; ") { it.path.substringAfterLast('/') + " " + it.msg } + ". \"Phir se theek karo\" bolo, CodeAssist mein Run karke error bhejo, ya \"Tab se banwao\".") + byLine(o.by)
    }

    /** Apply a reply, then the v1.41 polish (rule fixes → self-review → checker + consistency → repair ≤ 2), commit. Returns (project, message, clean?). */
    private fun finish(ctx: Context, p0: Forge.Project, reply: Forge.Reply, ask: String, ui: Ui, fresh: Boolean, label: String = "build", by: List<String> = emptyList(), review: Boolean = true): Triple<Forge.Project, String, Boolean> {
        val perms = (if (reply.perms.isNotEmpty()) reply.perms else p0.perms)
        val name = if (fresh && reply.name != null && p0.files.keys.none { it.endsWith(".java") || it.endsWith(".kt") }) reply.name else p0.name
        val applied = Forge.apply(p0.files, reply.ops)
        val files0 = if (applied.failed.isEmpty() && reply.cutOff.isEmpty()) applied.files else applied.files
        val o = ForgePro.polish(files0, p0.pkg, name, p0.accent, perms, reply.say, caller(ctx, ui), by, 1, { s -> post { ui.status(s) } }, review = review, stack = p0.stack)
        val p = Forge.commit(p0.copy(name = name), o.files, label, System.currentTimeMillis(), ask, o.perms)
        ForgeStore.save(ctx, p)
        lastBy = o.by
        return Triple(p, message(p, o.copy(chunks = 0)), o.issues.isEmpty())
    }

    fun edit(ctx: Context, p: Forge.Project, instruction: String, ui: Ui) {
        if (!hasKey()) { ui.done(p, "App mein badlav ke liye ek free AI key chahiye (Settings → 🧠 AI Brain). Bina key ready templates chalte hain.", ok = false); return }
        if (busy) { ui.status("Ek kaam chal raha hai, ruko…"); return }
        busy = true; cancel = false
        Thread {
            try {
                post { ui.status("\"${instruction.take(40)}\" — ${p.name} mein kar rahi hoon…") }
                val a = ai(ctx, FreeAi.Role.CODE, ForgePro.system(p.pkg, p.name, p.stack), Forge.editPrompt(p, instruction), ui) { Forge.parseReply(it, p.pkg).ops.isNotEmpty() || it.contains("<<<ASK") }
                val r = Forge.parseReply(a.text, p.pkg)
                if (r.ask != null && r.ops.isEmpty()) { busy = false; post { ui.done(p, "Friday: " + r.ask, ok = false) }; return@Thread }
                val out = finish(ctx, p, r, instruction, ui, fresh = false, label = instruction.take(40), by = listOf("Code: " + a.by()))
                busy = false; post { ui.done(out.first, out.second, ok = out.third) }
            } catch (e: Exception) { busy = false; post { ui.done(p, errLine(e), ok = false) } }
        }.start()
    }

    fun fix(ctx: Context, p: Forge.Project, raw: String, ui: Ui) {
        val errs = Forge.parseErrors(raw)
        if (errs.isEmpty() && !Forge.looksLikeBuildError(raw)) { ui.done(p, "Isme koi build error nahi dikha. CodeAssist mein Run karo, error aaye to woh text copy karke \"error theek karo\" bolo.", ok = false); return }
        if (!hasKey()) { ui.done(p, "Error mila: ${errs.firstOrNull() ?: raw.take(80)}. Theek karne ke liye ek free AI key chahiye (Settings → 🧠 AI Brain).", ok = false); return }
        if (busy) { ui.status("Ek kaam chal raha hai, ruko…"); return }
        busy = true; cancel = false
        Thread {
            try {
                post { ui.status("${errs.size.coerceAtLeast(1)} error padhe — theek kar rahi hoon…") }
                val a = ai(ctx, FreeAi.Role.FIX, ForgePro.system(p.pkg, p.name, p.stack), Forge.fixPrompt(p, errs, raw), ui) { Forge.parseReply(it, p.pkg).ops.isNotEmpty() }
                val r = Forge.parseReply(a.text, p.pkg)
                val out = finish(ctx, p.copy(lastErrors = errs.map { it.toString() }), r, "fix: " + (errs.firstOrNull()?.message ?: "build error").take(50), ui, fresh = false, label = "error fix", by = listOf("Fix: " + a.by()), review = false)
                busy = false; post { ui.done(out.first, "Error theek kiya (${errs.size}). " + out.second, ok = out.third) }
            } catch (e: Exception) { busy = false; post { ui.done(p, errLine(e), ok = false) } }
        }.start()
    }

    fun explain(ctx: Context, p: Forge.Project, q: String, ui: Ui) {
        if (!hasKey()) {
            val acts = Forge.activitiesIn(p.files, p.pkg)
            val kt = p.files.keys.count { it.endsWith(".kt") }; val jv = p.files.keys.count { it.endsWith(".java") }
            ui.done(p, "${p.name} (${p.stack.label}): ${acts.size} screen (${acts.joinToString()}), " + (if (kt > 0) "$kt Kotlin file" + (if (jv > 0) " + $jv Java" else "") else "$jv Java file") + ", ${p.files.keys.count { it.contains("/layout/") }} layout" + (if (p.stack == AppStack.COMPOSE) " (UI @Composable functions mein)" else "") + ". Poori samjhane ke liye ek free AI key chahiye (🧠 AI Brain).", ok = false); return
        }
        if (busy) { ui.status("Ek kaam chal raha hai, ruko…"); return }
        busy = true; cancel = false
        Thread {
            try { val a = ai(ctx, FreeAi.Role.CHAT, "You are Friday, a friendly Android teacher. Plain Hinglish text only.", Forge.explainPrompt(p, q), ui, 1500); lastBy = listOf(a.by()); busy = false; post { ui.done(p, a.text.trim().take(1500) + "\n🧠 " + a.by()) } }
            catch (e: Exception) { busy = false; post { ui.done(p, errLine(e), ok = false) } }
        }.start()
    }

    fun errLine(e: Exception): String = when (e) {
        is EdithGen.Cancelled -> "Ruk gayi."
        is FreeAi.AllFailed -> FreeAi.redact(e.message ?: "AI se baat nahi hui", AppCtx.ctx?.let { AiKeys.all(it) } ?: emptyList()) + " Bada app? \"Tab se banwao\"."
        is NetError -> try { Edith.errorText(e.code, e.message) } catch (_: Throwable) { "Gemini se baat nahi hui (${e.code})." }
        else -> "Kuch gadbad: ${e.message ?: e.javaClass.simpleName}".take(160)
    }
}

/** Voice / typed / Telegram entry point. */
object ForgeHub {
    @Volatile var screenOpen = false
    private val main = Handler(Looper.getMainLooper())

    fun ctxOf(ctx: Context): ForgeParser.Ctx {
        val caFront = try { JarvisAccessibilityService.instance?.anyRootPkg() == Forge.CA_PKG } catch (_: Throwable) { false }
        val has = try { ForgeStore.list(ctx).isNotEmpty() } catch (_: Throwable) { false }
        return ForgeParser.Ctx(active = screenOpen || (has && ForgeStore.active(ctx)), screenOpen = screenOpen, caFront = caFront, hasProjects = has)
    }

    fun parse(ctx: Context, text: String): ForgeParser.Ask? = try { ForgeParser.parse(text, ctxOf(ctx)) } catch (_: Throwable) { null }

    private fun say(s: String) { try { Assistant.say(s) } catch (_: Throwable) {} }
    private fun log(what: String, heard: String, ok: Boolean = true, why: String = "") {
        try { ActionLog.add(ActionLog.Entry(System.currentTimeMillis(), ActionTrigger.now().source, "📱 $what", heard.take(60), ok, why.take(60))) } catch (_: Throwable) {}
    }

    fun open(ctx: Context, action: String? = null, arg: String? = null): Boolean = try {
        ctx.startActivity(Intent(ctx, AppForgeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).apply {
            if (action != null) putExtra(AppForgeActivity.EXTRA_ACTION, action); if (arg != null) putExtra(AppForgeActivity.EXTRA_ARG, arg) }); true
    } catch (_: Exception) { false }

    fun handle(ctx: Context, a: ForgeParser.Ask, heard: String) {
        ForgeStore.touch(ctx)
        if (AppCtx.ctx == null) AppCtx.ctx = ctx.applicationContext
        when (a.kind) {
            ForgeParser.Kind.BUILD -> if (Mixer.wants(heard)) { try { ctx.startActivity(MixerAssets.intentFor(ctx, heard)) } catch (_: Exception) {}; say("Theek hai, bina AI ke App Mixer se bana rahi hoon.") } else {
                val idea0 = a.idea.ifBlank { heard }
                // v1.42: "kotlin mein …" / "compose mein …" travels with the idea (the builder reads it), names/templates use the bare idea
                val st = ForgeEngine.stackFor(ctx, heard)
                val spokenStack = Stacks.spoken(heard)
                val idea = if (spokenStack != null && Stacks.spoken(idea0) == null) "$idea0 $spokenStack mein" else idea0
                val bare = Stacks.strip(idea)
                val tp = Forge.matchTemplate(bare, ForgeStore.templatesFor(ctx, st))
                val instant = tp != null && (Forge.extraWishes(bare, tp).isEmpty() || !ForgeEngine.hasKey())
                open(ctx, AppForgeActivity.ACT_BUILD, idea)
                say(when { instant -> "${tp!!.title} app ${st.label} mein bana raha hoon, phir CodeAssist mein kholunga."; ForgeEngine.hasKey() -> "Theek hai, Friday ${st.label} mein app bana raha hai. Pehle plan dikhaunga."; else -> "Custom app ke liye ek free AI key chahiye, AI Brain mein daalo. Ready apps screen pe hain." })
            }
            ForgeParser.Kind.EDIT -> { open(ctx, AppForgeActivity.ACT_EDIT, heard); say("Theek hai, app mein kar rahi hoon.") }
            ForgeParser.Kind.FIX -> fixFromScreen(ctx, heard)
            ForgeParser.Kind.LIST -> { open(ctx, AppForgeActivity.ACT_PROJECTS); say("Ye rahe tumhare apps.") }
            ForgeParser.Kind.TEMPLATES -> { open(ctx, AppForgeActivity.ACT_TEMPLATES); say("Ready apps: " + ForgeStore.templates(ctx).joinToString(", ") { it.title } + ". Kaunsa banaun?") }
            ForgeParser.Kind.CONNECT -> { open(ctx, AppForgeActivity.ACT_CA); say(if (ForgeCa.installed(ctx)) "CodeAssist mila. Ek baar uska folder jod do, phir fix seedha project mein jayenge." else "CodeAssist install nahi hai. Play Store ka button screen pe hai.") }
            ForgeParser.Kind.SEND -> { val p = ForgeStore.current(ctx); if (p == null) say("Abhi koi app project nahi hai. Bolo: ek calculator app bana.") else { val (_, m) = ForgeCa.deliver(ctx, p); save(ctx, p); say(m) } }
            ForgeParser.Kind.UNDO -> { val p = ForgeStore.current(ctx); val u = p?.let { Forge.undo(it, System.currentTimeMillis()) }
                if (u == null) say("Undo ke liye pichla version nahi hai.") else { ForgeStore.save(ctx, u); val (_, m) = ForgeCa.deliver(ctx, u, open = false); say("Pichla version wapas. $m") } }
            ForgeParser.Kind.EXPLAIN -> open(ctx, AppForgeActivity.ACT_EXPLAIN, heard)
            ForgeParser.Kind.STACK -> { ForgeStore.setStackChoice(ctx, a.idea); open(ctx, AppForgeActivity.ACT_STACK, a.idea)
                say("Theek hai, ab Friday naye apps " + (if (a.idea == Stacks.AUTO) "khud language chun ke" else AppStack.of(a.idea).label + " mein") + " banayega.") }
            ForgeParser.Kind.TAB -> { val ok = tabAsk(ctx, a, heard); say(if (ok) "WhatsApp pe Tab ke liye request likh di — bas Send dabao. Tab bana ke APK bhejega." else "WhatsApp nahi khula. Tab ko WhatsApp pe khud message karo.") }
        }
        log(a.kind.name.lowercase(), heard)
    }

    private fun save(ctx: Context, p: Forge.Project) = ForgeStore.save(ctx, p.copy(sentAt = System.currentTimeMillis()))

    /** v1.41 "Tab se banwao": his idea (+ EDITH's plan / current app) prefilled in a WhatsApp chat to Tab. He taps Send. No API, no keys. */
    @Volatile var pendingPlan: Forge.Plan? = null
    @Volatile var pendingIdea: String = ""
    fun tabIdea(ctx: Context, said: String): Pair<String, String?> {
        val cleaned = said.replace(Regex("(?i)\\b(?:ye|yeh|is|iss|isko)?\\s*(?:app\\s+)?(?:tab|taab|टैब)\\s+(?:se|say|ko|से|को)\\s+\\S+(?:\\s+(?:do|de|lo|karo))?\\b"), "").replace(Regex("(?i)^(?:jarvis|edith)\\s+"), "").trim(' ', ',', '.')
        val plan = pendingPlan
        if (plan != null) return (pendingIdea.ifBlank { cleaned.ifBlank { plan.name } }) to (plan.text() + "\nLanguage: " + ForgeEngine.stackFor(ctx, pendingIdea, plan).label)
        val p = ForgeStore.current(ctx)
        if (cleaned.split(' ').size >= 3) return cleaned to null
        if (p != null && ForgeStore.active(ctx)) return (p.asks.lastOrNull { !it.contains("(ready template)") } ?: p.name) to ("App abhi: ${p.name} (${p.pkg}, ${p.stack.label}), " + p.files.keys.count { it.endsWith(".java") || it.endsWith(".kt") } + " code files" + (if (p.lastErrors.isNotEmpty()) "\nAakhri error: " + p.lastErrors.first().take(200) else ""))
        return cleaned to null
    }
    fun tabAsk(ctx: Context, a: ForgeParser.Ask, heard: String): Boolean {
        val (idea, plan) = tabIdea(ctx, heard)
        return try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(TabAsk.url(idea, plan))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (_: Exception) { false }
    }

    /** "error theek karo": CodeAssist's screen (accessibility) → else clipboard → else open the paste box. */
    fun fixFromScreen(ctx: Context, heard: String) {
        val p = ForgeStore.current(ctx)
        if (p == null) { say("Pehle ek app banao, phir error theek karungi."); return }
        val (screen, _) = ForgeCa.readScreen()
        val clip = ForgeCa.clipboard(ctx)
        val raw = when {
            screen != null && Forge.looksLikeBuildError(screen) -> screen
            clip != null && Forge.looksLikeBuildError(clip) -> clip
            else -> null
        }
        if (raw == null) { open(ctx, AppForgeActivity.ACT_FIX); say("Error dikh nahi raha. CodeAssist mein error text copy karo ya yahan paste karo, phir Theek karo dabao."); return }
        say("Error padh liya, theek kar rahi hoon.")
        ForgeEngine.fix(ctx, p, raw, object : ForgeEngine.Ui {
            override fun status(s: String) {}
            override fun done(p2: Forge.Project?, msg: String, plan: Forge.Plan?, ok: Boolean) {
                ForgeStore.addChat(ctx, "Friday", msg)
                if (p2 != null && p2.updated != p.updated) { val removed = p.files.keys - p2.files.keys; val (_, m) = ForgeCa.deliver(ctx, p2, removed = removed.mapNotNull { it }); save(ctx, p2); say(msg.substringBefore(" Check kiya") + " " + m) } else say(msg)
            }
        })
    }

    /** Telegram: building happens on the phone; Telegram gets status / list / honest pointer. */
    fun telegram(ctx: Context, text: String): String? {
        val a = parse(ctx, text) ?: return null
        val list = ForgeStore.list(ctx)
        return when (a.kind) {
            ForgeParser.Kind.LIST -> if (list.isEmpty()) "📱 Abhi koi app nahi. Phone pe bolo: \"Friday ek calculator app bana\"." else "📱 Tumhare apps:\n" + list.take(10).joinToString("\n") { "• ${it.name} [${it.stack.badge}] (${it.pkg}) · ${it.files.size} files" }
            ForgeParser.Kind.TEMPLATES -> "📱 Ready apps (Java + XML): " + ForgeStore.templates(ctx).joinToString(", ") { it.emoji + " " + it.title } +
                ForgeStore.stackTemplates(ctx).groupBy { it.stack }.entries.joinToString("") { (st, l) -> "\n${st.chip}: " + l.joinToString(", ") { it.title } }
            ForgeParser.Kind.BUILD -> { main.post { handle(ctx, a, text) }; "📱 Phone pe Friday App Builder khul raha hai: \"${a.idea.take(60)}\". Plan/app wahin dikhega, phir CodeAssist mein ▶ Run." }
            ForgeParser.Kind.FIX -> if (Forge.looksLikeBuildError(text) && list.isNotEmpty()) { main.post { ForgeEngine.fix(ctx, ForgeStore.current(ctx)!!, text, object : ForgeEngine.Ui { override fun status(s: String) {}; override fun done(p: Forge.Project?, msg: String, plan: Forge.Plan?, ok: Boolean) { ForgeStore.addChat(ctx, "Friday", msg); if (p != null) { ForgeCa.deliver(ctx, p, open = false); save(ctx, p) } } }) }; "🛠 Error mila, phone pe theek kar raha hoon — fix CodeAssist ke folder / Documents/JARVIS_Apps mein jayega." }
                else "🛠 Error ka text yahin paste karo (\"error theek karo\" + error), ya phone pe CodeAssist khol ke bolo \"error theek karo\"."
            ForgeParser.Kind.STACK -> { ForgeStore.setStackChoice(ctx, a.idea); "📱 App language: " + Stacks.choiceLabel(a.idea) + " — ab naye apps isi mein banenge." }
            ForgeParser.Kind.TAB -> "📨 Phone pe App Builder mein \"📨 Tab se banwao\" dabao — WhatsApp pe request ready ho jayegi, tum Send dabana."
            else -> "📱 Ye phone pe Friday App Builder mein hota hai. Bolo: \"${text.take(60)}\""
        }
    }
}

/** v1.40 auto fix loop: after a handoff JARVIS keeps an eye on CodeAssist (accessibility) — a NEW build error is fixed and written back
 *  into the same project (needs the folder link), up to 3 rounds; then "ab dobara ▶ Run dabao". Stops on success, after 15 min, or when switched off. */
object ForgeWatch {
    private val main = Handler(Looper.getMainLooper())
    @Volatile var state = Forge.Watch(); private set
    @Volatile var projectId: String? = null; private set
    @Volatile private var busy = false
    private var until = 0L
    private var told = false
    const val POLL_MS = 2500L; const val LIFE_MS = 15 * 60_000L

    fun start(ctx: Context, p: Forge.Project) {
        if (!ForgeStore.autoFix || JarvisAccessibilityService.instance == null) return
        val app = ctx.applicationContext
        if (projectId != p.id) state = Forge.Watch()
        projectId = p.id; until = System.currentTimeMillis() + LIFE_MS; told = false
        state = state.copy(over = false)
        main.removeCallbacksAndMessages(null)
        main.postDelayed({ tick(app) }, POLL_MS)
    }
    fun stop() { main.removeCallbacksAndMessages(null); projectId = null }

    private fun tick(ctx: Context) {
        if (System.currentTimeMillis() > until || projectId == null) { stop(); return }
        if (!busy) {
            val (screen, _) = try { ForgeCa.readScreen() } catch (_: Throwable) { null to "" }
            if (screen != null) {
                val (w, step) = Forge.watchStep(state, screen); state = w
                when (step) {
                    Forge.Step.SUCCESS -> { say("Build ho gaya ✅. App install karke chala ke dekho."); stop(); return }
                    Forge.Step.GIVE_UP -> { say("Teen baar fix kiya, error abhi bhi hai. App Builder mein error dikha rahi hoon — mujhe batao kya karna hai."); ForgeHub.open(ctx, AppForgeActivity.ACT_FIX); stop(); return }
                    Forge.Step.FIX -> fix(ctx, screen)
                    Forge.Step.NONE -> {}
                }
            }
        }
        main.postDelayed({ tick(ctx) }, POLL_MS)
    }

    private fun fix(ctx: Context, screen: String) {
        val p = ForgeStore.list(ctx).firstOrNull { it.id == projectId } ?: return
        if (!ForgeCa.linked(ctx)) {   // writing a new copy each round would scatter projects → ask once
            if (!told) { told = true; say("CodeAssist mein error dikha. Bolo \"error theek karo\" — aur CodeAssist folder jod do to main khud theek karti rahungi.") }
            state = state.copy(rounds = state.rounds - 1); return
        }
        busy = true
        say("Error dikha, theek kar rahi hoon (${state.rounds}/${Forge.AUTO_ROUNDS}).")
        ForgeEngine.fix(ctx, p, screen, object : ForgeEngine.Ui {
            override fun status(s: String) {}
            override fun done(p2: Forge.Project?, msg: String, plan: Forge.Plan?, ok: Boolean) {
                busy = false
                ForgeStore.addChat(ctx, "Friday", msg)
                if (p2 != null && p2.updated != p.updated) {
                    val (how, _) = ForgeCa.deliver(ctx, p2, open = false, removed = p.files.keys - p2.files.keys)
                    ForgeStore.save(ctx, p2.copy(sentAt = System.currentTimeMillis()))
                    say(if (how == ForgeCa.How.IN_PLACE) "Theek kar diya. Ab dobara ▶ Run dabao." else msg)
                } else say(msg)
            }
        })
    }
    private fun say(s: String) { try { Assistant.say(s) } catch (_: Throwable) {} }
}

/** EDITH App Builder screen: chat + plan card + current app, Projects list, CodeAssist card (status, folder, steps). */
class AppForgeActivity : Activity(), ForgeEngine.Ui {
    companion object {
        const val EXTRA_ACTION = "forge_action"; const val EXTRA_ARG = "forge_arg"
        const val ACT_BUILD = "build"; const val ACT_EDIT = "edit"; const val ACT_FIX = "fix"; const val ACT_PROJECTS = "projects"; const val ACT_CA = "ca"
        const val ACT_TEMPLATES = "templates"; const val ACT_EXPLAIN = "explain"; const val ACT_STACK = "stack"
        private const val REQ_VOICE = 4401; private const val REQ_TREE = 4402
        /** Tests: fake phone state. */
        @Volatile var installedOverride: Boolean? = null
        @Volatile var linkedOverride: Boolean? = null
    }

    lateinit var body: LinearLayout
    private lateinit var footer: LinearLayout
    var tab = "chat"
    private var status: String = ""
    var plan: Forge.Plan? = null
    private var planRequest: String = ""
    private var showFix = false
    private var input: EditText? = null
    /** Set when a build / edit / fix / undo starts: only those hand the result to CodeAssist (an explanation never does). */
    private var deliverNext = false
    private var fixBox: EditText? = null

    private fun installed() = installedOverride ?: ForgeCa.installed(this)
    private fun linked() = linkedOverride ?: ForgeCa.linked(this)

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        AppCtx.ctx = applicationContext
        val (root, bd, ft) = UiKit.screen(this)
        body = bd; footer = ft
        setContentView(root)
        render()
        handleIntent(intent)
    }

    override fun onNewIntent(i: Intent?) { super.onNewIntent(i); if (i != null) { setIntent(i); handleIntent(i) } }
    override fun onResume() { super.onResume(); ForgeHub.screenOpen = true; ForgeStore.touch(this); render() }
    override fun onPause() { super.onPause(); ForgeHub.screenOpen = false }

    private fun handleIntent(i: Intent) {
        val act = i.getStringExtra(EXTRA_ACTION); val arg = i.getStringExtra(EXTRA_ARG)
        if (i.action == Intent.ACTION_SEND) { i.getStringExtra(Intent.EXTRA_TEXT)?.let { t -> showFix = true; tab = "chat"; render(); fixBox?.setText(t); runFix(t) }; return }
        i.removeExtra(EXTRA_ACTION)
        when (act) {
            ACT_BUILD -> { tab = "chat"; if (!arg.isNullOrBlank()) send(arg) }
            ACT_EDIT -> { tab = "chat"; if (!arg.isNullOrBlank()) send(arg) }
            ACT_FIX -> { tab = "chat"; showFix = true; render() }
            ACT_PROJECTS -> { tab = "projects"; render() }
            ACT_CA -> { tab = "ca"; render() }
            ACT_TEMPLATES -> { tab = "chat"; render() }
            ACT_STACK -> { tab = "chat"; if (!arg.isNullOrBlank()) ForgeStore.setStackChoice(this, arg); render() }
            ACT_EXPLAIN -> { tab = "chat"; ForgeStore.current(this)?.let { p -> chat("YOU", arg ?: "code samjhao"); ForgeEngine.explain(this, p, arg ?: "code samjhao", this) } }
        }
    }

    // ---------------------------------------------------------------- engine callbacks
    override fun status(s: String) { status = s; render() }
    override fun done(p: Forge.Project?, msg: String, plan: Forge.Plan?, ok: Boolean) {
        status = ""
        if (plan != null) { this.plan = plan; ForgeHub.pendingPlan = plan; ForgeHub.pendingIdea = planRequest
            chat("Friday", "Plan ready 👇 \"Banao\" dabao ya badlav likho." + msg.substringAfter("\n🧠", "").let { if (it.isBlank()) "" else "\n🧠$it" })
            speak(plan.spoken()); render(); return }
        if (p != null) ForgeHub.pendingPlan = null
        chat("Friday", msg)
        val deliver = deliverNext; deliverNext = false
        if (deliver && p != null && ok && ForgeStore.autoOpen && p.updated > p.sentAt && !isFinishing) {
            val prev = p.versions.lastOrNull()?.files?.keys ?: emptySet()
            val (_, m) = ForgeCa.deliver(this, p, open = true, removed = prev - p.files.keys)
            ForgeStore.save(this, p.copy(sentAt = System.currentTimeMillis()))
            chat("Friday", m); speak(msg.substringBefore(". ") + ". " + m)
        } else speak(msg)
        render()
    }

    private fun speak(s: String) { try { Assistant.say(s.take(400), log = false) } catch (_: Throwable) {} }
    private fun chat(who: String, t: String) = ForgeStore.addChat(this, who, t)

    /** Typed / spoken text from this screen. */
    fun send(text0: String) {
        val text = text0.trim(); if (text.isEmpty()) return
        chat("YOU", text)
        if (Mixer.wants(text)) { startActivity(MixerAssets.intentFor(this, text)); return }
        val cur = ForgeStore.current(this)
        val a = ForgeParser.parse(text, ForgeParser.Ctx(active = cur != null, screenOpen = true, hasProjects = cur != null))
        val pending = plan
        when {
            a?.kind == ForgeParser.Kind.TAB -> tabNow(text)
            a?.kind == ForgeParser.Kind.STACK -> {
                ForgeStore.setStackChoice(this, a.idea)
                if (pending != null) { plan = null; deliverNext = true; ForgeEngine.build(this, planRequest, pending, this, forced = ForgeEngine.stackFor(this, planRequest + " " + a.idea, pending)) }
                else chat("Friday", "Theek hai — ab naye apps " + Stacks.choiceLabel(a.idea) + " mein banenge.")
            }
            pending != null && Regex("^(?:haan|ha|han|yes|ok|okay|theek hai|thik hai|banao|bana do|kar do|chalo|go|done|sahi hai)\\b").containsMatchIn(Forge.norm(text)) -> { plan = null; deliverNext = true; ForgeEngine.build(this, planRequest, pending, this) }
            pending != null && a?.kind != ForgeParser.Kind.BUILD -> { planRequest = "$planRequest. Badlav: $text"; plan = null; ForgeEngine.plan(this, planRequest, this) }
            a?.kind == ForgeParser.Kind.FIX -> { showFix = true; val clip = ForgeCa.clipboard(this); if (clip != null && Forge.looksLikeBuildError(clip)) runFix(clip) else { chat("Friday", "Error yahan paste karo (ya CodeAssist pe jaake bolo \"error theek karo\" — main screen se padh lungi)."); render() } }
            a?.kind == ForgeParser.Kind.UNDO && cur != null -> doUndo(cur)
            a?.kind == ForgeParser.Kind.EXPLAIN && cur != null -> ForgeEngine.explain(this, cur, text, this)
            a?.kind == ForgeParser.Kind.SEND && cur != null -> resend(cur)
            a?.kind == ForgeParser.Kind.LIST -> { tab = "projects"; render() }
            a?.kind == ForgeParser.Kind.CONNECT -> { tab = "ca"; render() }
            a?.kind == ForgeParser.Kind.BUILD || cur == null -> startBuild(a?.idea?.ifBlank { null } ?: text)
            else -> { deliverNext = true; ForgeEngine.edit(this, cur, text, this) }
        }
        render()
    }

    /** v1.41 "📨 Tab se banwao": WhatsApp chat to Tab with the idea + EDITH's plan prefilled; he taps Send. */
    fun tabNow(said: String = "") {
        plan?.let { ForgeHub.pendingPlan = it; ForgeHub.pendingIdea = planRequest }
        val (idea, pl) = ForgeHub.tabIdea(this, said.ifBlank { input?.text?.toString().orEmpty() })
        if (idea.isBlank() && pl == null) { chat("Friday", "Pehle app ka idea likho (ya bolo), phir \"📨 Tab se banwao\" dabao."); render(); return }
        lastTabUrl = TabAsk.url(idea, pl)
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(lastTabUrl))); chat("Friday", "WhatsApp pe Tab ke liye request likh di — wahan Send dabao. Tab bana ke APK bhejega 📨") }
        catch (_: Exception) { chat("Friday", "WhatsApp nahi khula — Tab ko WhatsApp pe (+1 251 276 5320) apna idea bhej do.") }
        render()
    }
    var lastTabUrl: String? = null

    private fun startBuild(request: String) {
        val bare = Stacks.strip(request).ifBlank { request }
        val tp = Forge.matchTemplate(bare, ForgeStore.templatesFor(this, ForgeEngine.stackFor(this, request)))
        val needsAi = tp == null || Forge.extraWishes(bare, tp).isNotEmpty()
        if (needsAi && ForgeEngine.hasKey() && ForgeStore.planFirst) { planRequest = request; ForgeEngine.plan(this, request, this) }
        else { deliverNext = true; ForgeEngine.build(this, request, null, this) }
    }

    private fun runFix(raw: String) { val p = ForgeStore.current(this) ?: run { chat("Friday", "Pehle ek app banao."); render(); return }; deliverNext = true; ForgeEngine.fix(this, p, raw, this) }
    private fun doUndo(p: Forge.Project) { val u = Forge.undo(p, System.currentTimeMillis()); if (u == null) chat("Friday", "Pichla version nahi hai.") else { ForgeStore.save(this, u); chat("Friday", "Pichla version wapas (↩ ${p.versions.last().label})."); resend(u) }; render() }
    private fun resend(p: Forge.Project) { val prev = p.versions.lastOrNull()?.files?.keys ?: emptySet(); val (_, m) = ForgeCa.deliver(this, p, removed = prev - p.files.keys); ForgeStore.save(this, p.copy(sentAt = System.currentTimeMillis())); chat("Friday", m); speak(m); render() }

    // ---------------------------------------------------------------- UI
    fun render() {
        if (!::body.isInitialized) return
        body.removeAllViews(); footer.removeAllViews()
        val inst = installed()
        body.addView(UiKit.appBar(this, "📱 App Builder", { finish() }, UiKit.chip(this, if (inst) "CodeAssist ✅" else "CodeAssist ⚪", if (inst) UiKit.ChipKind.OK else UiKit.ChipKind.WARN)))
        val n = ForgeStore.list(this).size
        body.addView(UiKit.chips(this, listOf(
            tabChip("💬 Banao", "chat"), tabChip("📁 Projects ($n)", "projects"), tabChip("🔗 CodeAssist", "ca"),
            UiKit.chip(this, "🧠 AI Brain", UiKit.ChipKind.NORMAL).apply { setOnClickListener { startActivity(Intent(this@AppForgeActivity, AiBrainActivity::class.java)) } })))
        when (tab) { "projects" -> renderProjects(); "ca" -> renderCa(); else -> renderChat() }
    }

    private fun tabChip(label: String, id: String) = UiKit.chip(this, label, if (tab == id) UiKit.ChipKind.WARN else UiKit.ChipKind.NORMAL).apply { setOnClickListener { tab = id; render() } }

    private fun renderChat() {
        val choice = ForgeStore.stackChoice(this)
        body.addView(stackPicker(choice))
        body.addView(kitPicker(ForgeStore.kitChoice(this)))
        // v1.43: bina AI / bina key coding
        val nk = UiKit.box(this, ok = true)
        nk.addView(UiKit.text(this, "🔑❌ Bina API key ke", 15f, bold = true))
        val nkr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        nkr.addView(UiKit.secondary(this, "🧩 App Mixer") { startActivity(Intent(this@AppForgeActivity, AppMixerActivity::class.java)) }.apply { tag = "open_mixer" }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = UiKit.dp(this@AppForgeActivity, 6) })
        nkr.addView(UiKit.secondary(this, "📚 Code Library") { startActivity(Intent(this@AppForgeActivity, CodeLibraryActivity::class.java)) }.apply { tag = "open_library" }, LinearLayout.LayoutParams(0, -2, 1f))
        nk.addView(nkr)
        nk.addView(UiKit.text(this, "Features tick karo → poora app bina AI ke · 100+ ready snippets offline", 12.5f, UiKit.DIM))
        body.addView(nk, UiKit.lp(this, 8))
        body.addView(UiKit.helper(this, "Bolo ya likho: \"ek calculator app bana\", \"kotlin mein todo app banao\", \"compose mein notes app\", \"is app mein history add karo\", \"error theek karo\". JARVIS ${if (choice == Stacks.AUTO) "khud language chunti hai (simple → Java + XML, modern UI → Compose)" else AppStack.of(choice).label + " project"} likhti hai → .caproj CodeAssist mein Import → tum ▶ Run dabao."))
        val lines = ForgeStore.chat(this).takeLast(8)
        for ((who, t) in lines) body.addView(bubble(who, t), UiKit.lp(this, 6))
        if (status.isNotBlank()) body.addView(UiKit.text(this, "⏳ $status", 14f, UiKit.ACCENT, bold = true), UiKit.lp(this, 8))
        plan?.let { pl ->
            val box = UiKit.box(this, warn = true)
            box.addView(UiKit.text(this, "🧭 Friday ka plan", 16f, bold = true))
            box.addView(UiKit.text(this, pl.text(), 14.5f, UiKit.TEXT))
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(UiKit.primary(this, "✅ Banao") { val p = plan; plan = null; if (p != null) { deliverNext = true; ForgeEngine.build(this, planRequest, p, this) }; render() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = UiKit.dp(this@AppForgeActivity, 6) })
            row.addView(UiKit.secondary(this, "✏️ Badlo") { input?.requestFocus(); input?.hint = "Plan mein kya badlu? (jaise: 3 screen, graph bhi)" }, LinearLayout.LayoutParams(0, -2, 1f))
            box.addView(row)
            body.addView(box)
        }
        if (showFix) body.addView(fixPanel())
        ForgeStore.current(this)?.let { body.addView(projectCard(it, current = true)) }
        body.addView(tabBox(), UiKit.lp(this, 8))
        val tStack = if (choice == Stacks.AUTO) AppStack.JAVA_XML else AppStack.of(choice)
        body.addView(UiKit.section(this, "Ready apps · ${tStack.chip} (CodeAssist se box pe build-check kiye)"))
        if (tStack == AppStack.COMPOSE) body.addView(UiKit.text(this, "🌐 Compose: pehli baar Run pe internet chahiye (CodeAssist ~30 MB libraries ek baar download karta hai), phir offline.", 12.5f, UiKit.DIM))
        if (tStack == AppStack.KOTLIN_XML) body.addView(UiKit.text(this, "Kotlin + XML: bina internet build hota hai (Kotlin stdlib CodeAssist ke andar hai). Java + Kotlin files ek project mein mix bhi chalti hain.", 12.5f, UiKit.DIM))
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tps = ForgeStore.templatesFor(this, tStack)
        tps.chunked(2).forEach { pair ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEach { tp -> row.addView(tplTile(tp), LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = UiKit.dp(this@AppForgeActivity, 6); topMargin = UiKit.dp(this@AppForgeActivity, 6) }) }
            if (pair.size == 1) row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            grid.addView(row)
        }
        body.addView(grid)
        body.addView(UiKit.toggleRow(this, "🧭", "Pehle plan dikhao", "Custom app se pehle screens + features dikhaye", ForgeStore.planFirst) { ForgeStore.planFirst = it })
        body.addView(UiKit.toggleRow(this, "🔁", "Error khud theek karo (3 baar tak)", "Run ke baad CodeAssist ka error khud padh ke fix (Accessibility + folder link chahiye)", ForgeStore.autoFix) { ForgeStore.autoFix = it })
        body.addView(UiKit.toggleRow(this, "🚀", "Bante hi CodeAssist kholo", "OFF = sirf save, tum \"CodeAssist mein bhejo\" bolo", ForgeStore.autoOpen) { ForgeStore.autoOpen = it })
        // footer: input + mic + send
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val ed = UiKit.field(this, if (plan != null) "Haan banao / ya badlav likho…" else "Kya app banau? / kya badlu?", "").apply { isSingleLine = false; maxLines = 3; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES }
        input = ed
        row.addView(ed, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(UiKit.secondary(this, "🎙") { voice() }, LinearLayout.LayoutParams(UiKit.dp(this, 58), -2).apply { marginStart = UiKit.dp(this@AppForgeActivity, 6) })
        row.addView(UiKit.primary(this, "➤") { val t = ed.text.toString(); ed.setText(""); send(t) }, LinearLayout.LayoutParams(UiKit.dp(this, 58), -2).apply { marginStart = UiKit.dp(this@AppForgeActivity, 6) })
        footer.addView(row)
    }

    /** v1.42 language / UI picker: Java + XML (default) · Kotlin + XML · Kotlin + Jetpack Compose · Auto. */
    private fun stackPicker(choice: String): View {
        val box = UiKit.box(this)
        box.addView(UiKit.text(this, "🧩 App ki language / UI", 15f, bold = true))
        box.addView(UiKit.chips(this, Stacks.CHOICES.map { c ->
            UiKit.chip(this, Stacks.choiceShort(c) + (if (c == "java" || c == "kotlin") " + XML" else ""), if (c == choice) UiKit.ChipKind.WARN else UiKit.ChipKind.NORMAL).apply {
                tag = "stack_$c"
                setOnClickListener { ForgeStore.setStackChoice(this@AppForgeActivity, c); chat("Friday", "Ab naye apps: " + Stacks.choiceLabel(c)); render() }
            } }))
        box.addView(UiKit.text(this, when (choice) {
            "kotlin" -> "Kotlin + XML layouts · android.* only · offline build"
            "compose" -> "Kotlin + Jetpack Compose (Material 3) · pehli build pe internet"
            Stacks.AUTO -> "Friday chunegi: simple app → Java + XML, modern / sundar UI → Compose"
            else -> "Java + XML · sabse simple, offline build (pehle jaisa)"
        }, 12.5f, UiKit.DIM))
        return box
    }

    /** v1.44 🎨 Design Kit picker: UI style + colour palette for every new app (and ✨ UI sudhaaro). */
    private fun kitPicker(k: DesignKit.Choice): View {
        val box = UiKit.box(this)
        box.addView(UiKit.text(this, "🎨 App ka design (Friday Design Kit)", 15f, bold = true))
        box.addView(UiKit.chips(this, DesignKit.STYLES.values.map { s ->
            UiKit.chip(this, s.name, if (s.id == k.style) UiKit.ChipKind.WARN else UiKit.ChipKind.NORMAL).apply {
                tag = "kitstyle_${s.id}"
                setOnClickListener { ForgeStore.setKitChoice(this@AppForgeActivity, k.copy(style = s.id)); chat("Friday", "Ab naye apps ka design: " + DesignKit.label(DesignKit.current)); render() }
            } }))
        box.addView(UiKit.chips(this, DesignKit.PALETTES.values.map { p ->
            UiKit.chip(this, p.name, if (p.id == k.palette) UiKit.ChipKind.WARN else UiKit.ChipKind.NORMAL).apply {
                tag = "kitpal_${p.id}"
                setOnClickListener { ForgeStore.setKitChoice(this@AppForgeActivity, k.copy(palette = p.id)); chat("Friday", "Ab naye apps ka design: " + DesignKit.label(DesignKit.current)); render() }
            } }))
        box.addView(UiKit.text(this, "Har app: gradient header, rounded cards + shadow, pill buttons, dark mode auto, animations. Purane app ke liye: ✨ UI sudhaaro", 12.5f, UiKit.DIM))
        return box
    }

    /** v1.44 ✨ UI sudhaaro: ready/mixer app → its new kit version; his own/edited app → kit restyle (+ one AI design round when a key is set). */
    private fun uiSudhaaro(p: Forge.Project) {
        val kit = ForgeStore.kitChoice(this)
        val fresh = try { UiUpgradeAndroid.fresh(this, p) } catch (_: Exception) { null }
        val before = UiLint.score(UiLint.check(p.files, p.stack))
        val o = UiUpgrade.plan(p, fresh, kit)
        val after = UiLint.score(UiLint.check(o.files, p.stack))
        val np = Forge.commit(p, o.files, "✨ UI sudhaaro", System.currentTimeMillis())
        ForgeStore.save(this, np)
        chat("Friday", UiUpgrade.summary(o, before, after, kit))
        val left = UiLint.check(np.files, np.stack)
        if (o.how != "fresh" && left.isNotEmpty() && ForgeEngine.hasKey()) { chat("Friday", "Ab AI se baaki design bhi sudhaar raha hoon…"); deliverNext = true; ForgeEngine.edit(this, np, UiLint.restylePrompt(left, np.stack), this) }
        else resend(np)
        render()
    }

    /** v1.41: "Bada/mushkil app? Tab ko bhej" + who answers now. */
    private fun tabBox(): View {
        val box = UiKit.box(this)
        val ai = FreeAi.ALL.filter { AiBrainActivity.demo?.get(it.id)?.first?.let { s -> s == AiBrainRuntime.Status.READY || s == AiBrainRuntime.Status.UNTESTED } ?: (AiBrainRuntime.slot(this, it, FreeAi.Role.CODE) != null) }
        box.addView(UiKit.text(this, "🧠 Coding AI: " + (if (ai.isEmpty()) "koi key nahi — 🧠 AI Brain mein free key daalo" else ai.joinToString(" → ") { it.name }), 13.5f, UiKit.DIM))
        box.addView(UiKit.text(this, TabAsk.LINE, 14.5f, UiKit.TEXT, bold = true))
        box.addView(UiKit.secondary(this, "📨 Tab se banwao") { tabNow() })
        return box
    }

    private fun bubble(who: String, t: String): View {
        val me = who == "YOU"
        val tv = UiKit.text(this, (if (me) "" else "Friday · ") + t, 14.5f, if (me) UiKit.TEXT else 0xFFE9D5FF.toInt())
        // v1.41: "🧠 Groq · gpt-oss-120b" (answered by) shown small + dim under EDITH's reply
        val by = if (me) -1 else tv.text.indexOf("\n🧠")
        if (by > 0) tv.text = android.text.SpannableString(tv.text).apply {
            setSpan(android.text.style.RelativeSizeSpan(0.78f), by, length, 0)
            setSpan(android.text.style.ForegroundColorSpan(0xFFB39DDB.toInt()), by, length, 0)
        }
        tv.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 8), UiKit.dp(this, 12), UiKit.dp(this, 8))
        tv.background = UiKit.bg(this, if (me) UiKit.SURFACE2 else 0xFF2A1450.toInt(), 16, if (me) UiKit.STROKE2 else 0xFF7C3AED.toInt(), 1f)
        val wrap = LinearLayout(this).apply { gravity = if (me) Gravity.END else Gravity.START }
        wrap.addView(tv, LinearLayout.LayoutParams(-2, -2).apply { if (me) marginStart = UiKit.dp(this@AppForgeActivity, 40) else marginEnd = UiKit.dp(this@AppForgeActivity, 30) })
        return wrap
    }

    private fun tplTile(tp: Forge.Template): View {
        val b = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(UiKit.dp(this@AppForgeActivity, 10), UiKit.dp(this@AppForgeActivity, 8), UiKit.dp(this@AppForgeActivity, 10), UiKit.dp(this@AppForgeActivity, 8)); background = UiKit.bg(this@AppForgeActivity, UiKit.SURFACE, 14, UiKit.STROKE, 1f) }
        b.addView(UiKit.text(this, tp.emoji + "  " + tp.title, 15f, bold = true))
        b.addView(UiKit.text(this, tp.desc, 12f, UiKit.DIM).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
        b.addView(UiKit.text(this, tp.stack.chip, 11f, UiKit.ACCENT))
        b.setOnClickListener { chat("YOU", "${tp.title} app bana (${tp.stack.label})"); deliverNext = true; ForgeEngine.build(this, tp.title + " app", null, this, forced = tp.stack); render() }
        return b
    }

    private fun projectCard(p: Forge.Project, current: Boolean): View {
        val issues = Forge.errors(Forge.validate(p.files, p.pkg, p.stack))
        val box = UiKit.box(this, ok = current && issues.isEmpty())
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(UiKit.text(this, "📱 " + p.name, 17f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(UiKit.chip(this, p.stack.chip, UiKit.ChipKind.NORMAL).apply { tag = "badge_${p.stack.id}" }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = UiKit.dp(this@AppForgeActivity, 6) })
        head.addView(UiKit.chip(this, if (issues.isEmpty()) "✅ checked" else "⚠️ ${issues.size}", if (issues.isEmpty()) UiKit.ChipKind.OK else UiKit.ChipKind.WARN))
        box.addView(head)
        val acts = Forge.activitiesIn(p.files, p.pkg)
        val nKt = p.files.keys.count { it.endsWith(".kt") && !DesignKit.isKitPath(it) }; val nJava = p.files.keys.count { it.endsWith(".java") && !DesignKit.isKitPath(it) }
        box.addView(UiKit.text(this, "${p.pkg} · ${acts.size} screen · " + listOfNotNull(if (nKt > 0) "$nKt Kotlin" else null, if (nJava > 0 || nKt == 0) "$nJava Java" else null).joinToString(" + ") + " · ${p.files.keys.count { it.contains("/res/layout") }} layout" + (if (p.perms.isNotEmpty()) " · 🔐 " + p.perms.joinToString(",") { it.removePrefix("android.permission.") } else ""), 12.5f, UiKit.DIM))
        box.addView(UiKit.text(this, "🎨 " + (DesignKit.choiceIn(p.files)?.let { DesignKit.label(it) } ?: "purana design — ✨ UI sudhaaro dabao"), 12.5f, UiKit.DIM))
        box.addView(UiKit.text(this, (if (p.template != null) "Ready template" else "Friday (Gemini)") + " · v${p.versions.size + 1}" + (if (p.sentAt > 0) " · CodeAssist ko bheja ${ago(p.sentAt)}" else " · abhi CodeAssist ko nahi bheja"), 12.5f, UiKit.DIM))
        if (p.asks.isNotEmpty()) box.addView(UiKit.text(this, "🧠 Yaad: " + p.asks.takeLast(3).joinToString(" → ") { it.take(40) }, 12.5f, UiKit.DIM))
        issues.take(3).forEach { box.addView(UiKit.text(this, it.toString().take(120), 12.5f, UiKit.ERR)) }
        fun row(vararg bs: Pair<String, () -> Unit>) { val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }; bs.forEachIndexed { i, (s, f) -> r.addView(if (bs.size == 1 && current) UiKit.primary(this, s, f) else UiKit.secondary(this, s, f), LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = UiKit.dp(this@AppForgeActivity, 6) }) }; box.addView(r) }
        if (current) {
            row("▶ CodeAssist mein bhejo" to { resend(p) })
            row("🛠 Error theek karo" to { showFix = true; render() }, "↩ Undo" to { doUndo(p) })
            row("✨ UI sudhaaro" to { uiSudhaaro(p) })
            row("📄 Code dekho" to { showCode(p) }, "💡 Samjhao" to { chat("YOU", "ye code samjhao"); ForgeEngine.explain(this, p, "Is app ka code samjhao", this); render() })
        } else {
            row("Kholo" to { ForgeStore.setCurrent(this, p.id); tab = "chat"; render() }, "▶ Bhejo" to { resend(p) })
            row("📤 Zip" to { shareZip(p) }, "✏️ Naam" to { rename(p) }, "🗑 Hatao" to { delete(p) })
        }
        return box
    }

    private fun fixPanel(): View {
        val box = UiKit.box(this, warn = true)
        box.addView(UiKit.text(this, "🛠 Build error theek karo", 16f, bold = true))
        box.addView(UiKit.helper(this, "CodeAssist mein Run pe error aaye: error text copy karke yahan paste karo, ya CodeAssist khula rakh ke bolo \"Friday error theek karo\" (Accessibility ON ho to main screen se padh lungi). Error Friday ko Share bhi kar sakte ho."))
        val ed = EditText(this).apply { hint = "Error yahan paste karo…"; setTextColor(UiKit.TEXT); setHintTextColor(UiKit.DIM); textSize = 13f; typeface = Typeface.MONOSPACE; minLines = 4; maxLines = 8; gravity = Gravity.TOP
            background = UiKit.bg(this@AppForgeActivity, UiKit.BG, 12, UiKit.STROKE2, 1f); setPadding(UiKit.dp(this@AppForgeActivity, 10), UiKit.dp(this@AppForgeActivity, 8), UiKit.dp(this@AppForgeActivity, 10), UiKit.dp(this@AppForgeActivity, 8)) }
        fixBox = ed
        box.addView(ed, UiKit.lp(this, 8))
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        r.addView(UiKit.secondary(this, "📋 Clipboard") { ForgeCa.clipboard(this)?.let { ed.setText(it) } ?: Toast.makeText(this, "Clipboard khali hai", Toast.LENGTH_SHORT).show() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = UiKit.dp(this@AppForgeActivity, 6) })
        r.addView(UiKit.secondary(this, "👁 CodeAssist screen") { val (t, why) = ForgeCa.readScreen(); if (t != null) ed.setText(t) else Toast.makeText(this, why + " CodeAssist mein error khula rakh ke Friday ko voice se bolo.", Toast.LENGTH_LONG).show() }, LinearLayout.LayoutParams(0, -2, 1f))
        box.addView(r)
        box.addView(UiKit.primary(this, "🛠 Theek karo") { val t = ed.text.toString(); if (t.isBlank()) Toast.makeText(this, "Pehle error paste karo", Toast.LENGTH_SHORT).show() else { chat("YOU", "error theek karo"); runFix(t); showFix = false; render() } })
        return box
    }

    private fun renderProjects() {
        val list = ForgeStore.list(this)
        body.addView(UiKit.helper(this, "Har app Friday mein save hai + Documents/JARVIS_Apps mein copy. Kholo → badlav bolo; ▶ Bhejo → CodeAssist; Zip share → kisi ko bhi."))
        if (list.isEmpty()) body.addView(UiKit.text(this, "Abhi koi app nahi. 💬 Banao tab pe bolo: \"ek calculator app bana\".", 15f, UiKit.DIM), UiKit.lp(this, 12))
        val cur = ForgeStore.current(this)?.id
        list.forEach { body.addView(projectCard(it, current = false)) }
    }

    private fun renderCa() {
        val inst = installed(); val lk = linked()
        val box = UiKit.box(this, ok = inst)
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(UiKit.text(this, "🧩  CodeAssist", 17f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(UiKit.chip(this, if (inst) "✅ Installed" else "⚪ Not installed", if (inst) UiKit.ChipKind.OK else UiKit.ChipKind.WARN))
        box.addView(head)
        box.addView(UiKit.text(this, "Phone pe hi Android apps (Java/Kotlin) build karne wala free IDE — by tyron12233 (open source).", 13.5f, UiKit.DIM))
        box.addView(UiKit.text(this, "📦 Pakka rasta: Friday .caproj banata hai → CodeAssist → Import → ▶ Run (Java, Kotlin, Compose — teeno).", 14f, UiKit.TEXT, bold = true))
        box.addView(UiKit.text(this, "📂 Folder link (optional): " + (if (lk) "✅ judi hai — fix seedha CodeAssist ke project mein" else "⚪ nahi — fix ke baad naya .caproj import karo") + ". Android 11+ pe CodeAssist ka folder (Android/data) dusre apps ko nahi dikhta, isliye ye shayad kaam na kare.", 13f, if (lk) UiKit.OK else UiKit.DIM))
        if (!inst) box.addView(UiKit.primary(this, "⬇️ Play Store se install karo") { ForgeCa.playStore(this) })
        else {
            box.addView(UiKit.secondary(this, if (lk) "📂 Folder badlo" else "📂 CodeAssist folder jodo (optional · Android 11+ pe shayad na chale)") { pickTree() })
            if (lk) box.addView(UiKit.secondary(this, "Folder hatao") { ForgeCa.unlink(this); render() })
            box.addView(UiKit.secondary(this, "CodeAssist kholo") { ForgeCa.launch(this) })
        }
        body.addView(box)
        body.addView(UiKit.section(this, "How it works"))
        Forge.steps(ForgeStore.current(this), inst, lk).forEachIndexed { i, s -> body.addView(UiKit.text(this, "${i + 1}. $s", 14.5f, UiKit.TEXT), UiKit.lp(this, 6)) }
        body.addView(UiKit.section(this, "Folder link (optional)"))
        body.addView(UiKit.text(this, "\"Folder jodo\" → picker → \"CodeAssist\" → codeassist → projects → \"Use this folder\" → Allow. Android 11+ (tumhara Android 16) pe CodeAssist ke projects Android/data/com.tyron.code mein hote hain jo picker shayad na dikhaye — tab .caproj Import hi rasta hai, wo hamesha chalta hai.", 14f, UiKit.DIM))
        body.addView(UiKit.section(this, "Imaandari se"))
        body.addView(UiKit.text(this, "• Build/Run button tum dabaoge — CodeAssist kisi aur app ko build start karne nahi deta.\n• Java + XML aur Kotlin + XML apps bina internet build hote hain. Compose apps ki pehli build pe CodeAssist ~30 MB libraries download karta hai (internet ON rakho), phir offline.\n• Friday CodeAssist ka apna package (.caproj) bhejta hai. Pehli baar Android poochega \"Open with\" → CodeAssist chuno.\n• Na khule to: CodeAssist → Import → Documents/JARVIS_Apps/<Naam>.caproj.\n• Import ke baad project CodeAssist ke andar hota hai. Fix ke baad Friday naya .caproj banata hai — dobara Import karo (folder link chale to fix seedha usi project mein).", 13.5f, UiKit.DIM))
    }

    private fun ago(t: Long): String { val m = (System.currentTimeMillis() - t) / 60000; return when { m < 1 -> "abhi"; m < 60 -> "$m min pehle"; m < 1440 -> "${m / 60} ghante pehle"; else -> "${m / 1440} din pehle" } }

    private fun showCode(p: Forge.Project) {
        val keys = p.files.keys.filter { Forge.shortPath(it) != null }.sortedBy { (if (it.endsWith(".java") || it.endsWith(".kt")) "0" else "1") + it }
        AlertDialog.Builder(this).setTitle("📄 ${p.name}").setItems(keys.map { Forge.shortPath(it)!! }.toTypedArray()) { _, i ->
            val tv = TextView(this).apply { text = p.files[keys[i]]; typeface = Typeface.MONOSPACE; textSize = 12f; setTextIsSelectable(true); setPadding(24, 16, 24, 16) }
            val hs = HorizontalScrollView(this).apply { addView(tv) }
            AlertDialog.Builder(this).setTitle(Forge.shortPath(keys[i])).setView(ScrollView(this).apply { addView(hs) }).setPositiveButton("OK", null).show()
        }.setNegativeButton("Band", null).show()
    }

    private fun shareZip(p: Forge.Project) {
        try { val z = ForgeCa.writeCaproj(this, p); startActivity(Intent.createChooser(ForgeCa.intentOf(Forge.shareZipSpec(ShareProvider.uri(z).toString())).apply { type = "application/octet-stream"; flags = Intent.FLAG_GRANT_READ_URI_PERMISSION }, p.name + ".caproj")) }
        catch (e: Exception) { Toast.makeText(this, "Share nahi hua", Toast.LENGTH_SHORT).show() }
    }

    private fun rename(p: Forge.Project) {
        val ed = UiKit.field(this, "Naya naam", p.name)
        AlertDialog.Builder(this).setTitle("App ka naam").setView(ed).setPositiveButton("Save") { _, _ ->
            val nm = ed.text.toString().trim().take(28)
            if (nm.isNotEmpty()) { val files = Forge.normalize(p.files, p.pkg, nm, p.accent, p.perms, p.stack); ForgeStore.save(this, Forge.commit(p.copy(name = nm), files, "rename", System.currentTimeMillis())); render() }
        }.setNegativeButton("Cancel", null).show()
    }

    private fun delete(p: Forge.Project) {
        AlertDialog.Builder(this).setMessage("${p.name} Friday se delete karein? (CodeAssist / Documents wali copy rahegi)").setPositiveButton("Delete") { _, _ -> ForgeStore.delete(this, p.id); render() }.setNegativeButton("Cancel", null).show()
    }

    private fun voice() {
        try { startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN").putExtra(RecognizerIntent.EXTRA_PROMPT, "Friday sun raha hai — kaunsa app?"), REQ_VOICE) } catch (_: Exception) { Toast.makeText(this, "Voice input nahi mila", Toast.LENGTH_SHORT).show() }
    }

    private fun pickTree() { try { startActivityForResult(ForgeCa.linkIntent(), REQ_TREE) } catch (_: Exception) { Toast.makeText(this, "Folder picker nahi khula", Toast.LENGTH_SHORT).show() } }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VOICE && resultCode == RESULT_OK) data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { send(it) }
        if (requestCode == REQ_TREE && resultCode == RESULT_OK) data?.data?.let { u ->
            if (ForgeCa.onLinked(this, u)) { chat("Friday", "CodeAssist folder jud gaya ✅ Ab fix seedha project mein jayenge."); speak("CodeAssist folder jud gaya.") }
            else { Toast.makeText(this, "Ye CodeAssist ka folder nahi hai — picker mein \"CodeAssist\" chuno", Toast.LENGTH_LONG).show() }
            render()
        }
    }
}
