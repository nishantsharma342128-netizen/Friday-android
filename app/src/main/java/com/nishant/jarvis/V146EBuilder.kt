package com.nishant.jarvis

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.util.Locale

// =============================================================================== v1.46 EDITH: App Builder fully by voice (headless)
/**
 * His words (Oct 31): "EDITH coding bhot advance". `app_build` / `app_edit` used to open the App Builder screen. Now they run the SAME
 * v1.40–v1.44 pipeline (ForgeEngine.build / ForgeEngine.edit → ForgePro contract → chunks → review → checker → repair, Design Kit, undo
 * versions) with a headless [ForgeEngine.Ui]: progress lives in an ongoing notification (Plan → Code → Files → Build check → Done), the
 * finished project is written as .caproj/.zip (+ Documents/JARVIS_Apps) and the notification gets "CodeAssist mein kholo" + "Dekho".
 * The spoken result comes through HandsFree.show at the end. Pure parts ([EdithSteps]) are unit-tested.
 */
object EdithSteps {
    val STEPS = listOf("Plan", "Code", "Files", "Build check", "Done")
    const val PLAN = 0; const val CODE = 1; const val FILES = 2; const val CHECK = 3; const val DONE = 4

    /** Which step a ForgeEngine / ForgePro status line belongs to (null = keep the current step). */
    fun stepOf(status: String): Int? {
        val s = status.lowercase(Locale.ROOT)
        return when {
            Regex("plan|design bana|template .* se shuru|samajh").containsMatchIn(s) -> PLAN
            Regex("review|check kar|galti|theek kar|repair|fix kar|sudhaar").containsMatchIn(s) -> CHECK
            Regex("dobara likh|files?\\b|caproj|zip").containsMatchIn(s) -> FILES
            Regex("likh rahi|likh raha|kar rahi hoon|jod rahi|code").containsMatchIn(s) -> CODE
            else -> null
        }
    }

    /** "▰▰▱▱▱ Code (2/5)" for the notification line. */
    fun bar(step: Int): String { val n = step.coerceIn(0, DONE); return "▰".repeat(n + 1) + "▱".repeat(DONE - n) + " " + STEPS[n] + " (${n + 1}/${STEPS.size})" }

    data class Diff(val added: List<String>, val changed: List<String>, val removed: List<String>) {
        val count get() = added.size + changed.size + removed.size
        val all get() = added + changed + removed
    }
    /** Files that differ between two versions of a project (EDITH-kit files last, they change on every restyle). */
    fun diff(before: Map<String, String>, after: Map<String, String>): Diff {
        fun order(l: List<String>) = l.sortedWith(compareBy<String>({ DesignKit.isKitPath(it) }, { !(it.endsWith(".java") || it.endsWith(".kt")) }, { it }))
        return Diff(order(after.keys.filter { it !in before }), order(after.keys.filter { it in before && before[it] != after[it] }), order(before.keys.filter { it !in after }))
    }
    fun short(path: String) = path.substringAfterLast('/')
    /** "3 file badli: MainActivity.java, activity_main.xml (+1 nayi: LoginActivity.java)". */
    fun summary(d: Diff, max: Int = 4): String {
        if (d.count == 0) return "Koi file nahi badli"
        val parts = ArrayList<String>()
        if (d.changed.isNotEmpty()) parts += "${d.changed.size} file badli: " + d.changed.take(max).joinToString(", ") { short(it) } + more(d.changed.size, max)
        if (d.added.isNotEmpty()) parts += "${d.added.size} nayi: " + d.added.take(max).joinToString(", ") { short(it) } + more(d.added.size, max)
        if (d.removed.isNotEmpty()) parts += "${d.removed.size} hatayi: " + d.removed.take(max).joinToString(", ") { short(it) } + more(d.removed.size, max)
        return parts.joinToString(" · ")
    }
    private fun more(n: Int, max: Int) = if (n > max) " +${n - max}" else ""

    // ---------------------------------------------------------------- offline edit: colour (works with no AI key)
    val COLORS = linkedMapOf(
        "#2563EB" to listOf("blue", "neela", "nila", "neeli", "nili", "नीला"), "#0EA5E9" to listOf("sky", "aasmani", "asmani", "light blue"),
        "#DC2626" to listOf("red", "laal", "lal", "लाल"), "#16A34A" to listOf("green", "hara", "hari", "हरा"),
        "#CA8A04" to listOf("yellow", "peela", "pila", "peeli", "pili", "पीला"), "#EA580C" to listOf("orange", "narangi", "santri", "kesari"),
        "#7C3AED" to listOf("purple", "baingani", "jamuni", "violet"), "#DB2777" to listOf("pink", "gulabi", "गुलाबी"),
        "#0D9488" to listOf("teal", "firozi"), "#111827" to listOf("black", "kala", "kaala", "काला"), "#92400E" to listOf("brown", "bhura"))
    /** "button ka color blue karo" / "app ka rang laal kar do" / "theme green" → #hex, only when the ask is ONLY a colour change. */
    fun colorOnly(text: String): String? {
        val t = " " + text.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}# ]"), " ").replace(Regex("\\s+"), " ").trim() + " "
        if (!Regex("\\b(?:colou?r|rang|color|theme|accent|button|buttons|header)\\b").containsMatchIn(t)) return null
        if (Regex("\\b(?:add|daalo|dalo|screen|page|login|mode|dark|feature|naya|nayi|jodo|hatao|remove|text|font)\\b").containsMatchIn(t)) return null
        Regex("#[0-9a-f]{6}\\b").find(t)?.let { return it.value.uppercase(Locale.ROOT) }
        val hits = COLORS.entries.filter { (_, w) -> w.any { Regex("(?<![\\p{L}])" + Regex.escape(it) + "(?![\\p{L}])").containsMatchIn(t) } }
        return hits.singleOrNull()?.key
    }
    fun colorName(hex: String) = COLORS[hex]?.first() ?: hex

    /** Palette / UI style words for app_build ("sunset colour", "glass style"). */
    fun palette(text: String, given: String?): String? {
        val g = given?.trim()?.lowercase(Locale.ROOT)
        if (g == "dark") return "mono"
        if (g != null && g in DesignKit.PALETTES) return g
        val t = text.lowercase(Locale.ROOT)
        return DesignKit.PALETTES.keys.firstOrNull { it != "auto" && Regex("\\b$it\\b").containsMatchIn(t) }
    }
    fun uiStyle(text: String, given: String?): String? {
        val g = given?.trim()?.lowercase(Locale.ROOT)
        if (g != null && g in DesignKit.STYLES) return g
        val t = text.lowercase(Locale.ROOT)
        return DesignKit.STYLES.keys.firstOrNull { Regex("\\b$it\\b").containsMatchIn(t) }
    }
    fun stack(text: String, given: String?): AppStack? {
        val g = given?.trim()?.lowercase(Locale.ROOT)
        if (g != null && g != Stacks.AUTO && AppStack.values().any { it.id == g }) return AppStack.of(g)
        val s = Stacks.spoken(text) ?: return null
        return if (s == Stacks.AUTO) null else AppStack.of(s)
    }
}

/** Android side: runs ForgeEngine without a screen, progress in a notification. */
object EdithVoice {
    const val CH = "edith_build"
    const val NOTIF_ID = 4601
    /** Tests: called with the final result (spoken line + data). */
    @Volatile var onFinished: ((HfResults.R) -> Unit)? = null
    @Volatile var lastFinished: HfResults.R? = null
    @Volatile var running = false
    /** Tests: run the done-work on the calling thread even when it is the main looper. */
    @Volatile var inlineForTests = false

    private fun nm(ctx: Context): NotificationManager = ctx.getSystemService(NotificationManager::class.java).also {
        try { it.createNotificationChannel(NotificationChannel(CH, "Friday app builder", NotificationManager.IMPORTANCE_LOW)) } catch (_: Throwable) {}
    }

    fun progress(ctx: Context, title: String, step: Int, line: String) {
        try {
            val n = Notification.Builder(ctx, CH).setSmallIcon(R.drawable.ic_stat_jarvis).setContentTitle(title)
                .setContentText(EdithSteps.bar(step) + " · " + line.take(80)).setStyle(Notification.BigTextStyle().bigText(EdithSteps.bar(step) + "\n" + line.take(300)))
                .setProgress(EdithSteps.DONE, step, false).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(dekhoIntent(ctx)).build()
            nm(ctx).notify(NOTIF_ID, n)
        } catch (_: Throwable) {}
    }

    fun dekhoIntent(ctx: Context): PendingIntent = PendingIntent.getActivity(ctx, 4602,
        Intent(ctx, AppForgeActivity::class.java).putExtra(AppForgeActivity.EXTRA_ACTION, AppForgeActivity.ACT_PROJECTS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** "CodeAssist mein kholo": the existing hand-off (ForgeCa.deliver wrote .caproj/.zip/Documents) → CodeAssist's own import intent;
     *  linked folder = files already written in place → just launch CodeAssist; not installed → the App Builder's CodeAssist tab (install button). */
    fun codeAssistIntent(ctx: Context, p: Forge.Project, how: ForgeCa.How): PendingIntent {
        val i: Intent = try {
            when {
                how == ForgeCa.How.NOT_INSTALLED || !ForgeCa.installed(ctx) -> Intent(ctx, AppForgeActivity::class.java).putExtra(AppForgeActivity.EXTRA_ACTION, AppForgeActivity.ACT_CA)
                how == ForgeCa.How.IN_PLACE -> ctx.packageManager.getLaunchIntentForPackage(Forge.CA_PKG) ?: Intent(ctx, AppForgeActivity::class.java)
                else -> ForgeCa.intentOf(Caproj.openSpec(ShareProvider.uri(java.io.File(java.io.File(ctx.filesDir, "edith_export"), p.folder + "." + Caproj.EXT)).toString()))
            }
        } catch (_: Throwable) { Intent(ctx, AppForgeActivity::class.java).putExtra(AppForgeActivity.EXTRA_ACTION, AppForgeActivity.ACT_PROJECTS) }
        return PendingIntent.getActivity(ctx, 4603, i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    fun finalNotif(ctx: Context, title: String, text: String, p: Forge.Project?, how: ForgeCa.How?) {
        try {
            val b = Notification.Builder(ctx, CH).setSmallIcon(R.drawable.ic_stat_jarvis).setContentTitle(title).setContentText(text.take(120))
                .setStyle(Notification.BigTextStyle().bigText(text.take(900))).setAutoCancel(true).setOngoing(false).setContentIntent(dekhoIntent(ctx))
            if (p != null && how != null) {
                b.addAction(Notification.Action.Builder(null, "📤 CodeAssist mein kholo", codeAssistIntent(ctx, p, how)).build())
                b.addAction(Notification.Action.Builder(null, "👁 Dekho", dekhoIntent(ctx)).build())
            }
            nm(ctx).notify(NOTIF_ID, b.build())
        } catch (_: Throwable) {}
    }

    private fun finish(r: HfResults.R) { lastFinished = r; running = false; try { onFinished?.invoke(r) } catch (_: Throwable) {} }

    /** Shared "done" handling for build + edit: write files (the existing hand-off, without opening), static build check, notification, speak. */
    private class Headless(val ctx: Context, val tool: String, val title: String, val before: Forge.Project?, val ask: String) : ForgeEngine.Ui {
        var step = EdithSteps.PLAN
        override fun status(s: String) {
            if (s.startsWith("Ek kaam chal raha hai")) return
            EdithSteps.stepOf(s)?.let { if (it > step || it == EdithSteps.CHECK) step = it }
            progress(ctx, title, step, s)
        }
        override fun done(p: Forge.Project?, msg: String, plan: Forge.Plan?, ok: Boolean) {
            val work = Runnable {
                try { complete(p, msg, ok) } catch (e: Throwable) {
                    finalNotif(ctx, "❌ Friday", msg, null, null)
                    finish(HandsFree.show(tool, "❌ $msg", "App nahi ban paya. " + SpeakShort.of(msg, 25)))
                }
            }
            // ForgeEngine posts done() on the main thread (async AI path) → file writing goes to a worker; the template / colour / no-key paths call it inline
            if (!inlineForTests && android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) Thread(work).start() else work.run()
        }
        private fun complete(p: Forge.Project?, msg: String, ok: Boolean) {
            if (p == null || (before != null && p.files == before.files && !ok)) {
                finalNotif(ctx, "⚠️ Friday", msg, null, null)
                finish(HandsFree.show(tool, "⚠️ $msg", SpeakShort.of(msg, 30), mapOf("ok" to "false")))
                return
            }
            progress(ctx, title, EdithSteps.FILES, "${p.folder}.caproj + zip likh rahi hoon…")
            val (how, line) = try { ForgeCa.deliver(ctx, p, open = false) } catch (_: Throwable) { ForgeCa.How.SAVED_ONLY to "" }
            progress(ctx, title, EdithSteps.CHECK, "Build check (Friday checker)…")
            val errs = try { Forge.errors(ForgePro.allIssues(p.files, p.pkg, p.stack)) } catch (_: Throwable) { emptyList() }
            val check = if (errs.isEmpty()) "Build check ✅ 0 error" else "Build check ⚠️ ${errs.size} error: " + errs.take(2).joinToString("; ") { EdithSteps.short(it.path) + " " + it.msg }
            val d = before?.let { EdithSteps.diff(it.files, p.files) }
            val changed = d?.let { EdithSteps.summary(it) }
            val head = if (before == null) "📱 ${p.name} ready (${p.stack.chip})" else "✏️ ${p.name}: \"${ask.take(50)}\" ho gaya"
            val body = buildString {
                append(head).append("\n").append(msg.take(400))
                if (changed != null) append("\n📝 ").append(changed)
                append("\n").append(check)
                if (line.isNotBlank()) append("\n📦 ").append(line)
                append("\n📲 Notification: \"CodeAssist mein kholo\" ya \"Dekho\". Galat laga to bolo \"app undo karo\".")
            }
            finalNotif(ctx, head, (changed?.let { "$it\n" } ?: "") + check + "\nCodeAssist mein kholo → Import → ▶ Run", p, how)
            val spoken = if (before == null) "${p.name} app ready hai, ${p.stack.badge} mein. ${if (errs.isEmpty()) "Check pass." else "${errs.size} error bache hain."} Notification se CodeAssist mein kholo."
                else "Ho gaya. ${changed ?: ""}. ${if (errs.isEmpty()) "Check pass." else "${errs.size} error bache hain."} Undo bhi kar sakte ho."
            finish(HandsFree.show(tool, body, spoken, mapOf("project" to p.name, "title" to p.name, "stack" to p.stack.id, "files_changed" to (d?.all?.joinToString(",") ?: ""),
                "errors" to errs.size.toString(), "ok" to (errs.isEmpty()).toString())))
        }
    }

    /** app_build: request + optional stack/palette/ui_style. Returns the "started" line at once; the final result comes later via HandsFree.show. */
    fun build(ctx: Context, request0: String, stack0: String?, palette0: String?, style0: String?): HfResults.R {
        if (AppCtx.ctx == null) AppCtx.ctx = ctx.applicationContext
        if (ForgeEngine.busy || running) return HandsFree.show("app_build", "⏳ Friday abhi ek app pe kaam kar raha hai — notification mein progress dekho. Khatam hote hi Friday bata degi.", "Friday abhi ek app bana raha hai, thoda ruko.")
        val request = ForgeHub.parse(ctx, request0)?.idea?.takeIf { it.isNotBlank() } ?: request0
        val stack = EdithSteps.stack(request0, stack0)
        val pal = EdithSteps.palette(request0, palette0); val sty = EdithSteps.uiStyle(request0, style0)
        if (pal != null || sty != null) {
            val cur = ForgeStore.kitChoice(ctx)
            ForgeStore.setKitChoice(ctx, DesignKit.choice(pal ?: cur.palette, sty ?: cur.style))
        } else ForgeStore.kitChoice(ctx)
        val st = stack ?: ForgeEngine.stackFor(ctx, request0)
        val title = "📱 Friday: \"${request.take(40)}\" app"
        running = true
        progress(ctx, title, EdithSteps.PLAN, "Plan: ${st.label}" + (if (ForgeEngine.hasKey()) "" else " · ready template (bina AI key)"))
        val ui = Headless(ctx, "app_build", title, null, request0)
        try { ForgeEngine.build(ctx, request0, null, ui, st) } catch (e: Throwable) { running = false; return HandsFree.show("app_build", "❌ App Builder: ${e.message?.take(80)}") }
        if (!running) return lastFinished ?: HfResults.R("app_build", "done")      // template path finished synchronously
        return HandsFree.show("app_build", "📱 Friday \"$request\" app ${st.label} mein bana raha hai — app kholne ki zaroorat nahi. Progress notification mein: Plan → Code → Files → Build check → Done.",
            "Theek hai, Friday ${st.badge} mein app bana raha hai. Ho jaane pe bataunga.", mapOf("stack" to st.id, "status" to "started"))
    }

    /** app_edit on the LAST project: offline colour change, else the AI edit path (undo kept by Forge.commit). */
    fun edit(ctx: Context, change0: String): HfResults.R {
        if (AppCtx.ctx == null) AppCtx.ctx = ctx.applicationContext
        val p = ForgeStore.current(ctx) ?: return HandsFree.show("app_edit", "📱 Abhi koi app project nahi hai. Pehle bolo: \"ek todo app banao\".", "Pehle koi app banwao, phir badlav bolo.")
        if (ForgeEngine.busy || running) return HandsFree.show("app_edit", "⏳ Friday abhi ek app pe kaam kar raha hai — notification dekho.", "Friday abhi busy hai, thoda ruko.")
        val change = change0.trim().ifBlank { "is app ko behtar karo" }
        val title = "✏️ Friday: ${p.name}"
        EdithSteps.colorOnly(change)?.let { hex -> return recolor(ctx, p, hex, change, title) }
        running = true
        progress(ctx, title, EdithSteps.PLAN, "\"${change.take(50)}\" samajh rahi hoon…")
        val ui = Headless(ctx, "app_edit", title, p, change)
        try { ForgeEngine.edit(ctx, p, change, ui) } catch (e: Throwable) { running = false; return HandsFree.show("app_edit", "❌ App badlo: ${e.message?.take(80)}") }
        if (!running) return lastFinished ?: HfResults.R("app_edit", "done")
        return HandsFree.show("app_edit", "✏️ ${p.name} mein \"$change\" kar rahi hoon (screen ki zaroorat nahi). Progress notification mein, khatam hote hi bataungi.",
            "Theek hai, ${p.name} mein kar rahi hoon.", mapOf("project" to p.name, "status" to "started"))
    }

    /** No AI needed: the accent colour lives in res/values/forge_app.xml + the Design Kit values → Forge.normalize rebuilds them. */
    fun recolor(ctx: Context, p: Forge.Project, hex: String, ask: String, title: String): HfResults.R {
        running = true
        val files = Forge.normalize(p.files, p.pkg, p.name, hex, p.perms, p.stack)
        val np = Forge.commit(p.copy(accent = hex), files, ask.take(40), System.currentTimeMillis(), ask)
        ForgeStore.save(ctx, np)
        val ui = Headless(ctx, "app_edit", title, p, ask)
        ui.done(np, "Accent colour ${EdithSteps.colorName(hex)} ($hex) kar diya — buttons, header aur highlights isi rang mein (bina AI).", null, true)
        return lastFinished ?: HfResults.R("app_edit", "colour $hex")
    }
}
