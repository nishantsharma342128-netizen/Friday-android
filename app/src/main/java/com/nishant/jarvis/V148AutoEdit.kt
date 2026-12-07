package com.nishant.jarvis

import android.app.Activity
import android.app.AlertDialog
import android.app.Notification
import android.app.PendingIntent
import android.content.ClipData
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.LinearLayout
import java.io.File

/**
 * v1.48 slice: FRIDAY Auto Edit + InShot (owned by the auto-edit helper; registered in V146.SLICES by the lead).
 *  - "🎬 InShot mein kholo": the exported video straight into InShot (ACTION_SEND video/mp4, read grant, setPackage);
 *    InShot missing → the normal share sheet + a Hinglish note (Play Store button on the result screen).
 *  - "Clean copy bhi banao (InShot ke liye)": a second, cuts-only copy (same cuts, only his voice, NO captions /
 *    stickers / cards / music) at 1080 (720 only if 1080 fails). v1.51: named …_NO_TEXT_InShot.mp4, kept in the app only
 *    (the Gallery gets only the captioned edit), voice mastered to -14 LUFS like the main edit.
 *    Default ON; the setting lives here so the Studio's export gets the same copy through EditRunner.
 *  - voice tool inshot_open (SAFE): "InShot mein khol", "last video inshot mein edit karna hai", "clean wali inshot mein".
 * Public API for the Studio: [openInInShot], [cleanOn] / [setCleanOn], [last].
 */
object V148AutoEdit : V146.Slice {
    const val INSHOT = "com.camerasideas.instashot"
    const val PLAY = "market://details?id=$INSHOT"
    const val PLAY_WEB = "https://play.google.com/store/apps/details?id=$INSHOT"
    private const val PREFS = "v148_autoedit"

    // ---------------------------------------------------------------- settings + last outputs
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun cleanOn(ctx: Context): Boolean = prefs(ctx).getBoolean("clean", true)
    fun setCleanOn(ctx: Context, on: Boolean) { prefs(ctx).edit().putBoolean("clean", on).apply() }

    data class Out(val uri: String?, val file: String?, val at: Long) {
        fun exists() = (file != null && File(file).let { it.isFile && it.length() > 0 }) || uri != null
    }
    fun remember(ctx: Context, clean: Boolean, uri: String?, file: String?) {
        val k = if (clean) "clean" else "full"
        prefs(ctx).edit().putString("${k}_uri", uri ?: "").putString("${k}_file", file ?: "").putLong("${k}_at", System.currentTimeMillis()).apply()
        if (!clean) prefs(ctx).edit().remove("clean_uri").remove("clean_file").remove("clean_at").apply()   // a new full edit: the old clean copy is not its twin
    }
    fun last(ctx: Context, clean: Boolean): Out? {
        val k = if (clean) "clean" else "full"
        val p = prefs(ctx)
        val o = Out(p.getString("${k}_uri", "")?.ifBlank { null }, p.getString("${k}_file", "")?.ifBlank { null }, p.getLong("${k}_at", 0))
        if (o.uri != null || o.file != null) return o
        if (clean) return null
        // before v1.48 nothing was remembered here: the last auto-edit job
        return try { AutoEditJob.last(ctx)?.let { j -> if (j.output != null || j.outputFile != null) Out(j.output, j.outputFile, 0) else null } } catch (_: Throwable) { null }
    }

    /** Gallery (MediaStore) uri first; else our private copy through the read-only file provider. */
    fun uriOf(o: Out): Uri? = o.uri?.let { Uri.parse(it) }?.takeIf { it.scheme == "content" }
        ?: o.file?.let { File(it) }?.takeIf { it.isFile }?.let { PowerPack.fileUri(it) }
        ?: o.uri?.let { Uri.parse(it) }

    // ---------------------------------------------------------------- InShot
    fun installed(ctx: Context): Boolean = try { ctx.packageManager.getPackageInfo(INSHOT, 0); true } catch (_: Throwable) { false }

    /** The exact intent InShot gets (it registers ACTION_SEND for video files). */
    fun inshotIntent(uri: Uri): Intent = Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri)
        .setPackage(INSHOT).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        .also { it.clipData = ClipData.newRawUri("video", uri) }

    fun shareChooser(uri: Uri, title: String = "Video kis app mein kholu?"): Intent {
        val send = Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            .also { it.clipData = ClipData.newRawUri("video", uri) }
        return Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    enum class Opened { INSHOT, CHOOSER, NONE }
    const val NOT_INSTALLED = "InShot phone mein nahi mila. Play Store se InShot install karo — abhi share sheet khol di, kisi aur editor (CapCut) mein bhi khol sakte ho."

    /** Opens [uri] in InShot; InShot missing / refusing → the normal share chooser. */
    fun open(ctx: Context, uri: Uri): Opened {
        if (installed(ctx)) {
            try { ctx.startActivity(inshotIntent(uri)); return Opened.INSHOT } catch (_: ActivityNotFoundException) { } catch (_: SecurityException) { }
            try { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4").setPackage(INSHOT).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)); return Opened.INSHOT } catch (_: Throwable) { }
        }
        return try { ctx.startActivity(shareChooser(uri)); Opened.CHOOSER } catch (_: Throwable) { Opened.NONE }
    }
    /** For the Studio's Export screen. */
    fun openInInShot(ctx: Context, file: File): Opened = open(ctx, uriOf(Out(null, file.absolutePath, 0)) ?: Uri.fromFile(file))
    fun openPlayStore(ctx: Context) {
        try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PLAY)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (_: Throwable) { try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PLAY_WEB)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Throwable) { } }
    }

    // ---------------------------------------------------------------- clean copy (cuts only, his voice, 1080 → 720)
    /** v1.51: the mastered voice track (-14 LUFS; v1.50 used the raw phone audio = -20.7 LUFS), raw audio only as the last try. */
    fun cleanLadder(): List<ExportStage> = listOf(
        ExportStage("C1-clean1080", 1080, OverlayLevel.NONE, grade = false, zoom = false, speed = false, audio = AudioRoute.TRACK),
        ExportStage("C2-clean720", 720, OverlayLevel.NONE, grade = false, zoom = false, speed = false, audio = AudioRoute.TRACK),
        ExportStage("C3-clean720src", 720, OverlayLevel.NONE, grade = false, zoom = false, speed = false, audio = AudioRoute.SOURCE))
    fun wantClean(ctx: Context, pro: ProOptions, basic: Boolean) = !basic && cleanOn(ctx) && !CartoonShort.isOn(pro)
    /** Same cuts, no thumbnail tail, nothing drawn. */
    fun cleanEdl(e: ProEdl): ProEdl = e.copy(tail = null, outMs = e.mainMs, stickers = emptyList(), cards = emptyList(), layers = emptyList(), broll = emptyList(),
        transitions = emptyList(), sfx = emptyList(), punches = emptyList(), hook = null, endCard = null)
    fun cleanPrep(p: ProEngine.Prepared): ProEngine.Prepared =
        ProEngine.Prepared(cleanEdl(p.edl), null, p.voiceGainDb, p.rgb, p.brollDir, null, p.avatar, p.notes)
    /** v1.51: "FRIDAY_…_clean.mp4" read like the finished edit; the name now says what it is. */
    fun cleanName(base: String) = FinalCheck.cleanName(base)
    fun resultNote(cleanOk: Boolean?, side: Int) = when (cleanOk) {
        true -> " Bina-text copy (InShot ke liye) app mein: ${side}p. Share karne ke liye Gallery wali captions video use karo."
        false -> " Clean copy nahi ban payi (full edit safe hai)."
        null -> ""
    }

    /** Edit Anything 720 retry: the before/after freeze frames scaled to the 720 canvas. */
    fun scaleFreeze(freeze: Map<Int, android.graphics.Bitmap>, w: Int, h: Int): Map<Int, android.graphics.Bitmap> = freeze.mapValues { (_, b) ->
        if (b.width == w && b.height == h) b else try { android.graphics.Bitmap.createScaledBitmap(b, w, h, true) } catch (_: Throwable) { b } }

    // ---------------------------------------------------------------- result screen + done notification
    fun resultViews(act: Activity, body: LinearLayout, full: Out?) {
        body.addView(UiKit.section(act, "InShot mein edit karo"))
        val clean = last(act, true)?.takeIf { it.exists() }
        body.addView(UiKit.primary(act, "🎬  InShot mein kholo") { openFrom(act, full) })
        if (clean != null) body.addView(UiKit.ghost(act, "🧼  Bina-text copy (NO TEXT) InShot mein") { openFrom(act, clean) }.apply { tag = "v148CleanInShot" })
        body.addView(UiKit.toggleRow(act, "🧼", "Clean copy bhi banao (InShot ke liye)", "Same cuts, sirf aapki awaaz — text/sticker InShot mein khud daalo", cleanOn(act)) { on -> setCleanOn(act, on) }.apply { tag = "v148CleanToggle" })
    }

    fun openFrom(act: Activity, o: Out?) {
        val uri = o?.let(::uriOf) ?: run { Assistant.say("Pehle edit poora hone do."); return }
        when (open(act, uri)) {
            Opened.INSHOT -> Assistant.say("InShot khul raha hai, wahan apne hisaab se touch-up karo.")
            Opened.CHOOSER -> { Assistant.say("InShot nahi mila, share sheet khol di.")
                try { AlertDialog.Builder(act).setTitle("InShot nahi mila").setMessage(NOT_INSTALLED).setPositiveButton("Play Store se lo") { _, _ -> openPlayStore(act) }.setNegativeButton("Theek hai", null).show() } catch (_: Throwable) { } }
            Opened.NONE -> Assistant.say("Video kholne wala koi app nahi mila.")
        }
    }

    /** "InShot mein kholo" action for the done notification (InShot directly when installed, else the share sheet). */
    @Suppress("DEPRECATION")
    fun notifAction(ctx: Context, output: String?): Notification.Action? {
        val uri = output?.let { Uri.parse(it) } ?: return null
        val i = if (installed(ctx)) inshotIntent(uri) else shareChooser(uri)
        val pi = PendingIntent.getActivity(ctx, 13, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Action.Builder(null, "InShot mein kholo", pi).build()
    }

    // ---------------------------------------------------------------- voice tool
    override val TOOLS: List<HfTools.T> = listOf(
        HfTools.T("inshot_open", V146T.F, "🎬 InShot mein kholo", "Opens his last FRIDAY auto-edit export directly in the InShot app for manual touch-up (or its clean cuts-only copy without captions/stickers when he says clean / bina text). InShot missing: opens the share sheet and says to install InShot. Only opens apps on his phone; nothing is posted.",
            listOf(V146T.e("copy", "which export", "full", "clean")), V146T.S, V146T.X, false, "n:inshot_open",
            V146T.k("inshot mein", "inshot me", "inshot pe", "in shot mein", "inshot mein khol", "inshot mein edit", "clean copy inshot"),
            V146T.k("last video inshot mein khol do", "clean wali video inshot mein edit karna hai"), listOf("file")),
    )
    override val OVERRIDES: List<HfTools.T> = emptyList()

    private val APP = Regex("\\b(?:inshot|in shot|inshort app|insot|inshott|इनशॉट)\\b")
    private val IN_IT = Regex("\\b(?:inshot|in shot|insot|inshott|इनशॉट) (?:mein|me|mai|main|pe|par|se|wali|wala)\\b|\\b(?:mein|me|mai|pe|par) (?:inshot|in shot)\\b")
    private val VID = Regex("\\b(?:video|videos|edit|edited|export|reel|reels|clip|short|shorts|clean|copy|friday|last|latest|abhi wali|abhi wala|wo wali|ye wali|bina text)\\b")
    private val OPEN = Regex("\\b(?:khol|kholo|khol do|khol de|kholna|open|bhej|bhejo|bhej do|daal|daalo|daal do|dalo|edit|edit karna|edit karo|edit karunga|le jao|le chalo|import|chalao)\\b")
    private val NOT = Regex("\\b(?:kaise|kya hai|kya hota|download|install|update|uninstall|tutorial|sikhao|seekho|review|vs|ya capcut|better)\\b")
    private val CLEAN = Regex("\\b(?:clean|bina text|bina sticker|bina caption|sirf cuts|cuts only|plain|without text|text ke bina|no text)\\b")

    override fun route(t: String, raw: String): HfRouter.Route? {
        if (!APP.containsMatchIn(t) || NOT.containsMatchIn(t)) return null
        // "inshot kholo" alone = just open the app (app_open keeps it); "… inshot mein khol / edit" = the last edit into InShot
        if (!(IN_IT.containsMatchIn(t) && (OPEN.containsMatchIn(t) || VID.containsMatchIn(t)) || VID.containsMatchIn(t) && OPEN.containsMatchIn(t))) return null
        return V146T.r("inshot_open", if (CLEAN.containsMatchIn(t)) mapOf("copy" to "clean") else emptyMap(), "v1.48 inshot")
    }

    override fun native(ctx: Context, name: String, a: Map<String, String>, heard: String): HfResults.R? {
        if (name != "inshot_open") return null
        val wantClean = a["copy"] == "clean" || CLEAN.containsMatchIn(heard.lowercase())
        val clean = if (wantClean) last(ctx, true)?.takeIf { it.exists() } else null
        val o = clean ?: last(ctx, false)?.takeIf { it.exists() }
            ?: return HandsFree.show("inshot_open", "🎬 Abhi koi Friday edit nahi mili. Pehle \"auto edit kar\" bolo, phir \"InShot mein khol\".", "Pehle ek auto edit karo.")
        val uri = uriOf(o) ?: return HandsFree.show("inshot_open", "❌ Video file nahi mili.", "Video file nahi mili.")
        val note = if (wantClean && clean == null) " (clean copy nahi thi, full edit bheja)" else ""
        val which = if (clean != null) "clean copy (bina text)" else "last edit"
        return when (open(ctx, uri)) {
            Opened.INSHOT -> HandsFree.show("inshot_open", "🎬 InShot mein $which khol di$note.", "InShot mein khol diya.", mapOf("file" to uri.toString()))
            Opened.CHOOSER -> HandsFree.show("inshot_open", "📤 $NOT_INSTALLED", "InShot nahi mila, share sheet khol di.", mapOf("file" to uri.toString()))
            Opened.NONE -> HandsFree.show("inshot_open", "❌ Video kholne wala koi app nahi mila.", "Koi app nahi mila.")
        }
    }
}
