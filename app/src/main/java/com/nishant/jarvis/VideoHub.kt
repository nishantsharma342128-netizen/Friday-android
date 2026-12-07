package com.nishant.jarvis

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.Toast

/**
 * v1.33 "Video Editor" — ONE home entry for what used to be four (Auto edit, Edit Anything, Studio timeline, Meri Videos).
 * One button picks videos; the COUNT decides the editor (pure [VideoHubCore.route], unit-tested):
 *   1 video          → FRIDAY single-video editor (v1.32 Creator Reel default, Cartoon Short on the chip)
 *   2–10 clips/photos → Edit Anything (best scenes → one reel)
 *   more than 10      → first 10 go to Edit Anything, he is told.
 */
object VideoHubCore {
    enum class Editor { SINGLE, MULTI, NONE }
    data class Route(val editor: Editor, val take: Int, val note: String)
    const val MAX_MULTI = 10
    fun route(count: Int, hasImage: Boolean = false): Route = when {
        count <= 0 -> Route(Editor.NONE, 0, "Koi video nahi chuni.")
        count == 1 && !hasImage -> Route(Editor.SINGLE, 1, "1 video → Creator Reel editor (face-first, captions, zoom, music).")
        count == 1 -> Route(Editor.MULTI, 1, "Photo → Edit Anything (photo se reel).")
        count <= MAX_MULTI -> Route(Editor.MULTI, count, "$count clips → Edit Anything: best scenes se ek reel.")
        else -> Route(Editor.MULTI, MAX_MULTI, "$count chuni, pehli $MAX_MULTI Edit Anything mein li (max $MAX_MULTI).")
    }
}

class VideoHubActivity : Activity() {
    companion object { const val REQ_PICK = 3301; const val EXTRA_CARTOON = "cartoon" }
    lateinit var body: LinearLayout; private set
    private var cartoon = false
    /** v1.64: 🎬 Smart Edit (pro) — the next picked video goes to the editor with the Smart Director on. */
    private var smart = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Prefs.init(this)
        val (root, c, foot) = UiKit.screen(this); setContentView(root); Perms.applyInsets(root)
        c.addView(UiKit.appBar(this, "🎬 Video Editor", { finish() }))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; c.addView(body)
        foot.addView(UiKit.primary(this, "🎬  Smart Edit: Video chuno") { smart = !cartoon; pick() })     // v1.64.1: the ONE editor button
        render()
    }

    fun render() {
        val c = body; c.removeAllViews()
        // v1.64.1 (his words: "purana editor hata ke, naya wala Gemini smart edit rehne de"): one editor = 🎬 Smart Edit (the footer button)
        c.addView(UiKit.helper(this, "${SmartEntry.HELP}.\n• 1 video → 🎬 Smart Edit\n• 2–10 videos/photos → Edit Anything (best scenes se ek reel)\nBolke bhi: “meri video edit kar”, “smart edit karo”, “cartoon short bana”."))
        c.addView(UiKit.section(this, "Video kaisi hai?"))
        c.addView(UiKit.chips(this, listOf(
            UiKit.chip(this, (if (!cartoon) "✓ " else "") + "🙂 Mera face (Smart Edit)", if (!cartoon) UiKit.ChipKind.OK else UiKit.ChipKind.NORMAL).apply { isClickable = true; setOnClickListener { cartoon = false; render() } },
            UiKit.chip(this, (if (cartoon) "✓ " else "") + "🎨 Cartoon Short (faceless)", if (cartoon) UiKit.ChipKind.OK else UiKit.ChipKind.NORMAL).apply { isClickable = true; setOnClickListener { cartoon = true; render() } })))
        c.addView(UiKit.section(this, "Aur"))
        val last = try { AutoEditJob.last(this)?.takeIf { java.io.File(it.source).exists() } } catch (_: Throwable) { null }
        if (last != null) c.addView(UiKit.bigCard(this, "🔁", "Pichla edit kholo", "Jahan chhoda tha wahi se: captions, music, hook badlo") { HubRecent.add(this, "video_editor"); startActivity(Intent(this, AutoEditActivity::class.java)) }.apply { layoutParams = UiKit.lp(this@VideoHubActivity, 8) })
        c.addView(UiKit.bigCard(this, "📼", "Meri Videos", "Friday ki bani videos: play, share, YouTube, dobara edit") { startActivity(Intent(this, PowerActivity::class.java).putExtra(PowerActivity.EXTRA_SCREEN, PowerActivity.S_VIDEOS)) }.apply { layoutParams = UiKit.lp(this@VideoHubActivity, 8) })
        // v1.65: THE manual editor — CapCut-style timeline (clips, text, stickers, music, transitions, smart layers)
        c.addView(UiKit.bigCard(this, "🎛️", "Timeline editor", "CapCut jaisa: clips jodo, kaato, text, sticker, music, transition. Smart Edit ka result bhi yahin khulta hai") { startActivity(Intent(this, V165EditorActivity::class.java)) }.apply { layoutParams = UiKit.lp(this@VideoHubActivity, 8) })
        c.addView(UiKit.helper(this, "Pehle ye 4 alag jagah the (Auto edit, Edit Anything, Studio, Meri Videos) — ab sab yahin.").apply { layoutParams = UiKit.lp(this@VideoHubActivity, 14) })
    }

    private fun pick() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("video/*", "image/*")).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        try { startActivityForResult(i, REQ_PICK) } catch (_: Exception) { Toast.makeText(this, "Gallery nahi khul paayi", Toast.LENGTH_SHORT).show() }
    }

    @Deprecated("framework callback")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(req, res, data)
        if (req != REQ_PICK || res != RESULT_OK || data == null) return
        val uris = ArrayList<Uri>()
        data.clipData?.let { cd -> for (k in 0 until cd.itemCount) uris.add(cd.getItemAt(k).uri) } ?: data.data?.let { uris.add(it) }
        open(uris)
    }

    /** Public for tests: send the picked items to the right editor. */
    fun open(uris: List<Uri>): Intent? {
        val img = uris.any { (try { contentResolver.getType(it) } catch (_: Exception) { null } ?: it.toString()).let { t -> t.startsWith("image/") || Regex("\\.(?:jpe?g|png|webp)$", RegexOption.IGNORE_CASE).containsMatchIn(t) } }
        val r = VideoHubCore.route(uris.size, img)
        if (r.editor == VideoHubCore.Editor.NONE) return null
        val use = uris.take(r.take)
        use.forEach { u -> try { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {} }
        val i = if (r.editor == VideoHubCore.Editor.SINGLE)
            Intent(this, AutoEditActivity::class.java).putExtra(AutoEditActivity.EXTRA_SOURCE_URI, use[0].toString()).apply { putExtra(AutoEditActivity.EXTRA_STYLE, if (cartoon) "cartoon short" else SmartEntry.STYLE) }      // v1.64.1: no quick-edit route left
        else Intent(this, MultiEditActivity::class.java).putStringArrayListExtra(MultiEditActivity.EXTRA_URIS, ArrayList(use.map { it.toString() }))
        i.clipData = ClipData.newRawUri("clips", use[0]).apply { use.drop(1).forEach { addItem(ClipData.Item(it)) } }
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        HubRecent.add(this, "video_editor")
        Toast.makeText(this, r.note, Toast.LENGTH_SHORT).show()
        try { startActivity(i) } catch (_: Exception) {}
        return i
    }
}
