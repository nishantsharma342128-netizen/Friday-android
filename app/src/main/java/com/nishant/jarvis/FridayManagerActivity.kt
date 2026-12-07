package com.nishant.jarvis

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast

/** FRIDAY v1.6: evidence-based idea desk + editable drafts; platform posting stays in the user's hands. */
class FridayManagerActivity : Activity() {
    private lateinit var store: FridayStore
    private lateinit var page: LinearLayout
    private var media: Uri? = null
    private var reviewing: FridayDraft? = null
    private var activeClue: TrendClue? = null
    private var topicCache = ""
    private var refreshing = false
    private var selected = FridayDestination.YOUTUBE_FACE
    private var topicField: EditText? = null
    private var titleField: EditText? = null
    private var descField: EditText? = null
    private var tagsField: EditText? = null
    private var captionField: EditText? = null
    private var hookField: EditText? = null
    private val pickVideo = 91
    private val notificationPermission = 92

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = FridayStore(this)
        val scroll = ScrollView(this).apply { setBackgroundResource(R.drawable.bg_hud) }
        page = Ui.column(this, 18)
        scroll.addView(page)
        setContentView(scroll)
        Perms.applyInsets(scroll)
        dashboard()
    }

    private fun clear() { page.removeAllViews() }
    private fun label(s: String, dim: Boolean = false) { page.addView(Ui.body(this, s, dim, if (dim) 12f else 14f)) }
    private fun heading(s: String) { page.addView(Ui.section(this, s)) }
    private fun button(s: String, click: () -> Unit) { page.addView(Ui.button(this, s) { click() }) }
    private fun toast(s: String) { Toast.makeText(this, s, Toast.LENGTH_LONG).show() }
    private fun field(hint: String, value: String): EditText = Ui.field(this, hint, value).also {
        it.isSingleLine = false; it.minLines = 2; page.addView(it)
    }
    private fun open(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
        catch (_: Exception) { toast("No browser found") }
    }

    private fun dashboard() {
        reviewing = null
        clear()
        page.addView(Ui.title(this, "F.R.I.D.A.Y · CREATOR DESK", 22f))
        label("Three separate destinations. No passwords here, no automatic upload. Review every draft, then tap Post inside YouTube or Instagram.", true)
        button("← Friday") { finish() }
        heading("Discover · India coding/tech")
        label("YouTube autocomplete (gl=IN) shows searches people type. It does NOT establish what is trending or how many views a topic gets. Tap Refresh to retrieve live suggestions.", true)
        button("↻ Refresh public search suggestions") { refresh() }
        val clues = store.clues()
        if (clues.isEmpty()) label("No evidence fetched yet. Refresh with an internet connection.", true)
        clues.take(12).forEach { e ->
            button("${e.topic}\n${e.ageLabel(System.currentTimeMillis())} · search clue") {
                activeClue = e; topicCache = e.topic; topicField?.setText(e.topic)
                openClue(e)
            }
        }
        heading("Create a draft")
        topicField = field("Your coding/tech topic", topicCache.ifBlank { activeClue?.topic ?: "" })
        for (dest in FridayDestination.values()) {
            button("${if (selected == dest) "●" else "○"} ${dest.display}") {
                topicCache = topicField?.text?.toString().orEmpty(); activeClue = activeClue?.takeIf { it.topic == topicCache.trim() }; selected = dest; dashboard()
            }
        }
        button("Create editable SEO draft for ${selected.display}") {
            val topic = topicField?.text?.toString()?.trim().orEmpty()
            if (topic.isEmpty()) { toast("Enter a topic first"); return@button }
            val evidence = activeClue?.takeIf { it.topic.equals(topic, true) && FridayCore.isRecent(it, System.currentTimeMillis()) }
            val draft = FridayCore.generate(topic, selected, evidence)
            store.addDraft(draft)
            review(draft)
        }
        heading("Daily report · on this phone")
        page.addView(Ui.toggle(this, "9 AM IST local notification", "Optional, inexact on Android; latest fetched clues only. No WhatsApp is sent automatically.", store.isDailyEnabled()) { on ->
            store.setDailyEnabled(on)
            FridayAlerts.schedule(this, on)
            if (on && Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), notificationPermission)
            } else toast(if (on) "Daily local alert on; Android battery saver can delay it" else "Daily alert off")
        })
        button("Generate report now") { showReport(store.saveReport(System.currentTimeMillis())) }
        button("Report history (${store.reports().size})") { showHistory() }
        heading("Drafts & analytics")
        store.drafts().take(5).forEach { d -> button("${d.destination.display} · ${d.topic}") { review(d) } }
        label("Owner-only views, retention, subscribers and posting time require official account authorization. This app does not have your OAuth grant; no private stats are shown.", true)
        button("Open YouTube Studio ↗") { open("https://studio.youtube.com/") }
        button("Open Instagram Insights ↗") { open("https://www.instagram.com/accounts/insights/") }
    }

    private fun openClue(e: TrendClue) {
        AlertDialog.Builder(this).setTitle("Search clue · ${e.topic}")
            .setMessage("YouTube autocomplete · India region · ${e.ageLabel(System.currentTimeMillis())}\n\nThis is a suggestion observed when FRIDAY fetched it, not proof of a trend. Check current video results before claiming it is hot.")
            .setPositiveButton("See YouTube results") { _, _ -> open(FridayCore.searchUrl(e.topic)) }
            .setNeutralButton("See source request") { _, _ -> open(e.sourceUrl) }
            .setNegativeButton("Draft idea") { _, _ -> topicField?.setText(e.topic) }
            .show()
    }

    private fun refresh() {
        if (refreshing) return
        refreshing = true
        button("Searching public YouTube suggestions…") { }
        Thread {
            try {
                val result = FridayDiscovery.refresh()
                runOnUiThread { if (!isFinishing) { store.saveClues(result); activeClue = null; refreshing = false; dashboard(); toast("${result.size} observed search clues · not verified trends") } }
            } catch (e: Exception) {
                runOnUiThread { if (!isFinishing) { refreshing = false; dashboard(); toast(e.message ?: "Could not refresh suggestions") } }
            }
        }.start()
    }

    private fun review(d: FridayDraft) {
        reviewing = d
        clear()
        page.addView(Ui.title(this, "REVIEW · ${d.destination.platform}", 23f))
        label("Destination: ${d.destination.display}")
        label("Created ${FridayCore.date(d.madeAt)} IST · ${if (d.sourceTime > 0) "Search clue observed ${FridayCore.date(d.sourceTime)} IST" else "Manual topic; no trend evidence"}", true)
        button("← Creator desk") { dashboard() }
        heading("Hook · edit before publishing")
        hookField = field("First-frame hook", d.hook)
        heading("YouTube title")
        titleField = field("SEO title", d.title)
        heading("YouTube description + hashtags")
        descField = field("Description", d.description)
        heading("YouTube tags")
        tagsField = field("Tags", d.tags)
        heading("Instagram caption + hashtags")
        captionField = field("Caption", d.caption)
        label("These are editable starting points, not validated keywords or performance predictions. Face channel uses a camera hook; faceless uses an on-screen/screen-record hook.", true)
        button("Save edited draft") { reviewing = saved(d); toast("Draft saved on this phone") }
        button("Improve SEO with Gemini (optional key)") {
            val current = saved(d)
            if (Prefs.apiKey.isBlank()) { toast("No Gemini key saved. The offline draft still works; add a key in Friday Settings if you want AI wording.") }
            else Thread {
                try {
                    val revised = FridaySeo.enhance(current)
                    runOnUiThread { if (!isFinishing) { store.addDraft(revised); review(revised); toast("AI suggestion ready. Review every claim before posting.") } }
                } catch (_: Exception) {
                    runOnUiThread { if (!isFinishing) toast("AI unavailable. Offline draft saved unchanged.") }
                }
            }.start()
        }
        button("Choose a video to hand off (optional)") {
            try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/*"), pickVideo) }
            catch (_: Exception) { toast("No video picker found") }
        }
        label(if (media == null) "No video selected. You can still open the app and upload there." else "Video selected for sharing. The destination app still needs you to finish posting.", true)
        button("Review handoff to ${d.destination.display} →") { confirmHandoff(saved(d)) }
        if (d.source.startsWith("https://")) button("Check suggestion source ↗") { open(d.source) }
    }

    private fun saved(d: FridayDraft): FridayDraft {
        val edited = d.copy(title = titleField?.text?.toString().orEmpty().take(100),
            description = descField?.text?.toString().orEmpty(), tags = tagsField?.text?.toString().orEmpty(),
            caption = captionField?.text?.toString().orEmpty(), hook = hookField?.text?.toString().orEmpty())
        store.addDraft(edited)
        return edited
    }

    private fun confirmHandoff(d: FridayDraft) {
        val instructions = if (d.destination.platform == "YouTube")
            "This opens YouTube or YouTube Studio, not an auto-upload. Choose ${d.destination.display} at the upload screen, paste the saved title, description and tags, then tap Publish yourself. If you share a video, check the receiving app selected the correct channel."
        else "This opens Instagram. Select @phone2codee, paste the caption (some share screens ignore shared text), then tap Share/Post yourself."
        AlertDialog.Builder(this).setTitle("Your OK for this handoff?")
            .setMessage("DESTINATION: ${d.destination.display}\n\n${d.title}\n\n$instructions\n\nNo upload happens in Friday.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Copy draft & open app") { _, _ ->
                if (!FridayCore.canHandoff(d, displayed = d.destination, userConfirmed = true)) return@setPositiveButton
                handoff(d)
            }.show()
    }

    private fun handoff(d: FridayDraft) {
        val text = if (d.destination.platform == "YouTube") "${d.title}\n\n${d.description}\n\nTags: ${d.tags}"
            else d.caption
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Friday ${d.destination.display}", text))
        val pkg = if (d.destination.platform == "Instagram") "com.instagram.android" else "com.google.android.youtube"
        val uri = media
        if (uri != null) {
            val intent = Intent(Intent.ACTION_SEND).setType("video/*")
                .putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_TEXT, text)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).setPackage(pkg)
            intent.clipData = ClipData.newRawUri("Friday video", uri)
            try { startActivity(intent); toast("Draft copied. Confirm account and tap Post inside app."); return }
            catch (_: Exception) { /* Browser/app fallback below, without claiming upload. */ }
        }
        if (d.destination.platform == "YouTube") open("https://studio.youtube.com/")
        else {
            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.instagram.com/" )).setPackage(pkg)) }
            catch (_: Exception) { open("https://www.instagram.com/") }
        }
        toast("Draft copied. Select ${d.destination.display} and tap Post there.")
    }

    @Deprecated("Android document picker callback; no media is uploaded by this activity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == pickVideo && resultCode == RESULT_OK) {
            media = data?.data
            val d = reviewing
            if (d != null) review(saved(d))
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        if (requestCode == notificationPermission && results.firstOrNull() != PackageManager.PERMISSION_GRANTED) {
            store.setDailyEnabled(false); FridayAlerts.schedule(this, false)
            toast("Notification permission denied; daily alerts off. Reports remain available here.")
            dashboard()
        }
    }

    private fun showReport(report: String) {
        clear(); page.addView(Ui.title(this, "Friday · DAILY REPORT", 22f))
        button("← Creator desk") { dashboard() }
        label(report)
        button("Share report via WhatsApp (you send)") {
            val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report).setPackage("com.whatsapp")
            try { startActivity(intent) } catch (_: Exception) {
                try { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report), "Share report")) }
                catch (_: Exception) { toast("No sharing app found") }
            }
        }
    }
    private fun showHistory() {
        clear(); page.addView(Ui.title(this, "REPORT HISTORY", 22f))
        button("← Creator desk") { dashboard() }
        val list = store.reports()
        if (list.isEmpty()) label("No reports saved yet")
        list.forEach { s -> button(s.lineSequence().firstOrNull() ?: "Report") { showReport(s) } }
    }
}
