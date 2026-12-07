package com.nishant.jarvis

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import java.util.Locale

/**
 * v1.67 ISHA = the boss (his ask, Nov 3 2:37 PM: "phone ke sare actions isha dekhegi", "coding ka sara part jo isha karti thi
 * sara jarvis dekhega", "jarvis aur friday isha ke under work karenge").
 *
 * How it is wired WITHOUT copying any router: the old routers (PersonaRouter, RoleBook, PersonaOwner) keep thinking in
 * their old ROLE space — "jarvis" = phone/daily/general, "edith" = coding, "friday" = content. While boss mode is active the
 * gate maps persona ↔ role with ONE swap ([swap]): ISHA (internal id "edith") plays the old phone role, JARVIS plays the old
 * coder role, FRIDAY is unchanged. The swap is its own inverse, so the same function maps both ways.
 * Persona switches requested by routing go through [Persona.route]: in boss mode ISHA never leaves the screen — JARVIS/FRIDAY
 * get the job (background jobs via [TaskHub]) and ISHA keeps talking.
 * Pure part = [IshaBossCore] (unit-tested).
 */
object IshaBossCore {
    fun swap(p: String): String = when (p) { Persona.EDITH -> Persona.JARVIS; Persona.JARVIS -> Persona.EDITH; else -> p }

    /** ISHA's one hand-off line for a teammate's (non-background) job. */
    fun handLine(owner: String, seed: Int = 0): String {
        val n = TaskHubCore.display(owner)
        return listOf("Boss, kaam ho raha hai.", "Boss, ye kaam ho raha hai, ready hote hi batati hoon.", "Boss, kaam ho raha hai, khud dekh rahi hoon.")[Math.floorMod(seed, 3)]
    }

    /** The boss persona line for her Gemini prompt (who she is now). */
    const val BOSS_PROMPT = "Tum abhi Friday ho: Nishant ki main AI aur boss (female, smart, caring, thodi natkhat). Usko 'sir' bolo. Phone ke saare kaam tumhare hain " +
        "(apps, WhatsApp, call, settings, music, modes, alarm, reminders, sawaal-jawab, Desk Buddy). Friday (coding: websites, apps, Idea Lab, hacker guard) aur " +
        "Friday (YouTube, Instagram, video, image, 3D, editing) tumhare under kaam karte hain: unka kaam tum unhe deti ho aur khud baat karti rehti ho. " +
        "Apne aap ko Friday bolo. Female verb forms use karo (main kar rahi hoon)."
    /** JARVIS's line when he is the one answering (coding questions). */
    const val CODER_PROMPT = "Tum abhi Friday ho: Nishant ka AI coder (male, sharp, calm). Websites, web apps, Android apps, code, Idea Lab aur hacker guard tumhara kaam hai. Friday tumhari boss hai. Male verb forms use karo (main bana raha hoon)."

    sealed class Follow {
        data class Open(val tab: Int) : Follow()          // "open karo" (1 = preview), "code dikhao" (2)
        data class Edit(val change: String) : Follow()     // "color badlo" → JARVIS edits in the background
        object Share : Follow()                            // "link bhejo"
        object Close : Follow()                            // "website band karo"
        object Install : Follow()                          // "app install karo"
        object Ar : Follow()                               // "isko AR mein dikhao" / "kamre mein dikhao"
        data class Status(val who: String?) : Follow()     // "Friday kya kar raha hai", "kitna hua"
        object Cancel : Follow()                           // "Friday ka kaam rok do"
    }

    private fun norm(t0: String): String {
        var t = t0.lowercase(Locale.ROOT)
        // Devanagari words he says for these follow-ups (the recogniser gives either script)
        listOf("खोलो" to "kholo", "खोल दो" to "khol do", "ओपन करो" to "open karo", "ओपन" to "open", "करो" to "karo", "कर दो" to "kar do", "दिखाओ" to "dikhao", "दिखा दो" to "dikha do",
            "वेबसाइट" to "website", "साइट" to "site", "ऐप" to "app", "एप" to "app", "प्रीव्यू" to "preview", "लिंक" to "link", "भेजो" to "bhejo", "भेज दो" to "bhej do",
            "बंद" to "band", "बदलो" to "badlo", "बदल दो" to "badal do", "रंग" to "rang", "कलर" to "color", "कमरे" to "kamre", "में" to "mein", "इसको" to "isko", "इसे" to "ise",
            "जार्विस" to "jarvis", "फ्राइडे" to "friday", "क्या" to "kya", "कर रहा है" to "kar raha hai", "कर रही है" to "kar rahi hai", "कितना" to "kitna", "हुआ" to "hua",
            "इंस्टॉल" to "install", "इंस्टाल" to "install", "पब्लिश" to "publish", "एआर" to "ar", "रोक दो" to "rok do", "काम" to "kaam", "का" to "ka", "की" to "ki", "हां" to "haan", "हाँ" to "haan")
            .forEach { (d, r) -> if (t.contains(d)) t = t.replace(d, r) }
        return t.replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
    }

    private val LEAD = "^(?:(?:haan|ha|haa|han|ok|okay|theek hai|thik hai|accha|acha|chalo|yes|ji|haan ji|sir|isha|edith|please|zara)\\s+)*"
    private val THING = "(?:(?:meri|mera|wo|woh|ye|yeh|nayi|naya|new)\\s+)?(?:website|site|web app|webpage|page|app|preview|result|kaam|image|photo|model|isko|ise|use|usko|wo|woh|ye|yeh)?"
    private val OPEN_RX = Regex(LEAD + THING + "\\s*(?:ko\\s+)?(?:open karo|open kar do|open kardo|open|kholo|khol do|kholdo|khol|dikhao|dikha do|dikhado|dekhna hai|dekhunga|dekhenge|dekhte hai|dekhte hain|chalao|chala do|show karo)(?:\\s+(?:sir|na|please|zara|do))*$")
    private val PREVIEW_RX = Regex(LEAD + "(?:(?:website|site|app)\\s+(?:ka|ki)\\s+)?preview\\s*(?:dikhao|dikha do|kholo|khol do|open karo|chalao)?$")
    private val CODE_RX = Regex(LEAD + "(?:(?:website|site|app)\\s+(?:ka|ki)\\s+)?code\\s+(?:dikhao|dikha do|kholo|khol do|open karo)$")
    private val CLOSE_RX = Regex(LEAD + "(?:website|site|preview|web app|app)\\s+(?:band karo|band kar do|bandh karo|band|close karo|close kar do|hatao)(?:\\s+(?:sir|na|please))*$")
    private val SHARE_RX = Regex("\\blink\\b.*\\b(?:bhejo|bhej do|share karo|share kar do|send karo|send kar do|do|dena)\\b|\\b(?:website|site)\\b.*\\b(?:share karo|share kar do|bhejo|bhej do)\\b")
    private val INSTALL_RX = Regex(LEAD + "(?:(?:ye|yeh|wo|woh|naya|nayi|mera)\\s+)?app\\s+(?:install karo|install kar do|install|download karo|phone mein daalo)(?:\\s+(?:sir|na|please))*$")
    private val AR_RX = Regex("\\b(?:ar|a r|augmented reality)\\s+(?:mein|me|main|mode mein|view mein)\\b.*\\b(?:dikhao|dikha do|dekhna|kholo|khol do|show)\\b|\\b(?:kamre|kamra|room|ghar|table)\\s+(?:mein|me|par|pe)\\b.*\\b(?:dikhao|dikha do|dekhna|rakh do|rakho|khada karo)\\b")
    private val STATUS_RX = Regex("^(?:(?:isha|sir)\\s+)?(?:(jarvis|friday)\\s+(?:kya kar raha hai|kya kar rahi hai|kahan hai|kaha hai|kahan tak pahuncha|ka kaam kahan tak|kitna hua|busy hai|free hai)|(?:kaam|website|app|image)\\s+(?:kitna hua|kahan tak pahuncha|kaha tak pahuncha|ready hua|ready hui|ready hai kya|ban gaya|ban gayi|ban gayi kya|ban gaya kya)|kitna hua|status batao|kaam ka status)\\b.*$")
    private val CANCEL_RX = Regex("^(?:(?:isha|sir)\\s+)?(?:(?:jarvis|friday)\\s+(?:ka|ki)\\s+kaam\\s+(?:rok do|rok|cancel karo|cancel kar do|band karo)|(?:website|app)\\s+banana\\s+(?:rok do|band karo|cancel karo))$")
    private val EDIT_OBJ = "(?:colou?r|rang|theme|font|button|buttons|heading|title|background|bg|photo|image|images|logo|text|menu|footer|header|section|price|prices|naam|name|dark mode|light mode|animation)"
    private val EDIT_VERB = "(?:badlo|badal do|badaldo|change karo|change kar do|change|karo|kar do|kardo|add karo|add kar do|daalo|daal do|hatao|hata do|remove karo|bada karo|chhota karo|theek karo)"
    private val EDIT_RX = Regex("^(?:(?:website|site|web app|isme|is website mein|website mein|iska|iski|uska|uski)\\s+)?(?:(?:ka|ki|mein|me)\\s+)?.{0,40}\\b$EDIT_OBJ\\b.{0,40}\\b$EDIT_VERB$|^(?:website|site|isme|is website)\\b.{0,60}\\b$EDIT_VERB$")
    /** Things that are NOT about his website even with those words (the app's own theme, phone settings, other screens). */
    private val NOT_SITE = Regex("\\b(?:publish|live|deploy|upload|link|share|delete|save|zip|download|app ka|app ki|jarvis|friday|edith|isha|hud|phone|wallpaper|screen|brightness|volume|ringtone|video|reel|thumbnail|awaaz|voice|eyes|aankh)\\b")

    /** [hasJob] = a teammate job exists (done or running); [lastKind] its kind. Null = not a follow-up (the normal routers take it). */
    fun parse(text: String, hasJob: Boolean, hasModel: Boolean = false): Follow? {
        val t = norm(text)
        if (t.isEmpty()) return null
        STATUS_RX.find(t)?.let { m -> return Follow.Status(when (m.groupValues[1]) { "jarvis" -> Persona.JARVIS; "friday" -> Persona.FRIDAY; else -> null }) }
        if (AR_RX.containsMatchIn(t)) return if (hasModel || hasJob) Follow.Ar else null
        if (!hasJob) return null
        if (CANCEL_RX.matches(t)) return Follow.Cancel
        if (CLOSE_RX.matches(t)) return Follow.Close
        if (CODE_RX.matches(t)) return Follow.Open(2)
        if (PREVIEW_RX.matches(t) && t.contains("preview")) return Follow.Open(1)
        if (OPEN_RX.matches(t)) return Follow.Open(1)
        if (INSTALL_RX.matches(t)) return Follow.Install
        if (SHARE_RX.containsMatchIn(t) && !t.contains("whatsapp pe msg") && (t.contains("link") || t.contains("website") || t.contains("site"))) return Follow.Share
        if (!NOT_SITE.containsMatchIn(t) && EDIT_RX.containsMatchIn(t)) return Follow.Edit(text.trim())
        return null
    }
}

object IshaBoss {
    /** The legacy (pre-v1.67) unit tests pin the old JARVIS-first world: under Robolectric boss mode starts OFF unless a test switches it on
     *  (V167IshaBossTest, the boss rows of the voice replay). On a phone it is ON by default. */
    val UNDER_ROBOLECTRIC: Boolean = Build.FINGERPRINT == "robolectric"
    /** His switch (Settings › ISHA boss mode), ON by default. */
    fun on(): Boolean = try { Prefs.bossMode } catch (_: Throwable) { false }
    /** Boss mode is live: switched on AND ISHA is the one on screen. */
    fun active(): Boolean = try { Prefs.bossMode && Prefs.persona == Persona.EDITH } catch (_: Throwable) { false }
    /** Persona ↔ old role (identity unless active). */
    fun swap(p: String): String = if (active()) IshaBossCore.swap(p) else p
    /** A role map (old role → whoever) shown as personas. */
    fun personaMap(m: Map<RoleBook.Cat, String>): Map<RoleBook.Cat, String> = if (active()) m.mapValues { IshaBossCore.swap(it.value) } else m

    @Volatile private var lastHandAt = 0L
    fun noteHand() { lastHandAt = System.currentTimeMillis() }
    fun recentlyHanded(): Boolean = System.currentTimeMillis() - lastHandAt < 8000L

    /** One-time upgrade on a real phone: ISHA becomes the one he talks to. (Robolectric tests call [migrate] themselves.) */
    fun migrateIfDevice(ctx: Context) { if (Build.FINGERPRINT != "robolectric") migrate(ctx) }
    fun migrate(@Suppress("UNUSED_PARAMETER") ctx: Context) {
        try {
            if (Prefs.bossMigrated) return
            Prefs.bossMigrated = true
            if (Prefs.bossMode && Prefs.persona != Persona.EDITH) Persona.set(Persona.EDITH)
        } catch (_: Throwable) {}
    }

    /** ISHA hands a teammate's job: one line (unless the job announces itself), no screen switch, then [then]. */
    fun hand(owner: String, selfAnnounce: Boolean, then: () -> Unit) {
        noteHand()
        try { McuStore.log(owner, "Friday ne diya") } catch (_: Throwable) {}
        if (selfAnnounce || owner == Persona.EDITH) { then(); return }
        Assistant.say(IshaBossCore.handLine(owner, (System.currentTimeMillis() / 1000 % 3).toInt())) { then() }
    }
    /** Tools whose executor speaks ISHA's hand-off itself (background jobs through [TaskHub]). */
    fun announcesItself(tool: String): Boolean = tool == "edith_code" || tool == "image_gen" || tool == "image"

    // ------------------------------------------------------------------ voice follow-ups ("open karo", "color badlo", "link bhejo", ...)
    private fun lastModel(ctx: Context) = try { Creations.all(ctx).firstOrNull { it.isModel && it.glb.exists() && it.glb.length() > 0 } ?: Creations.all(ctx).firstOrNull { it.isModel } } catch (_: Throwable) { null }

    fun handleVoice(ctx: Context, text: String): Boolean {
        if (!active()) return false
        val jobs = TaskHub.jobs(ctx)
        val last = jobs.lastOrNull { it.state == TaskHubCore.State.DONE || it.active }
        val recent = last != null && (last.active || System.currentTimeMillis() - last.finished < 6 * 60 * 60_000L)
        val f = IshaBossCore.parse(text, recent, lastModel(ctx) != null) ?: return false
        val builderOpen = Assistant.edithTarget != null
        // JARVIS's builder screen in front keeps its own edit/preview commands (his words go to its chat)
        if (builderOpen && (f is IshaBossCore.Follow.Edit || f is IshaBossCore.Follow.Open)) return false
        RouteProbe.hit("tool", "isha_boss")
        val name = "sir"
        when (f) {
            is IshaBossCore.Follow.Status -> { RouteProbe.hit("tool", "isha_status"); Assistant.say(TaskHubCore.statusLine(jobs, f.who)) }
            is IshaBossCore.Follow.Cancel -> {
                val run = jobs.lastOrNull { it.active }
                if (run == null) Assistant.say("Sir, abhi koi kaam chal hi nahi raha.") else { TaskHub.cancel(ctx, run.id); Assistant.say("Theek hai sir, ${TaskHubCore.display(run.owner)} ko rok diya.") }
            }
            is IshaBossCore.Follow.Open -> {
                RouteProbe.hit("tool", "isha_open")
                val j = TaskHub.lastDone(ctx)
                if (j == null) { Assistant.say(if (last?.active == true) TaskHubCore.statusLine(jobs) else "Sir, abhi kholne ko kuch ready nahi hai."); return true }
                val i = TaskHub.openIntent(ctx, j, f.tab)
                if (i == null || !Actions.launch(i)) { Assistant.say("Sir, ${j.kind.noun} khul nahi payi. Projects mein dekh lo."); return true }
                TaskHub.markOpened(ctx, j)
                Assistant.say(if (f.tab == 2) "Ye raha code, $name." else "Ye lo $name, ${j.kind.noun} khol di. Kuch badalna ho to bolo, boss.")
            }
            is IshaBossCore.Follow.Edit -> {
                RouteProbe.hit("tool", "isha_site_edit")
                val j = jobs.lastOrNull { it.state == TaskHubCore.State.DONE && it.target.startsWith("edith:") }
                if (j == null) { Assistant.say(if (last?.active == true) "Boss, kaam ho raha hai: pehli wali bana rahi hoon. Ready hote hi badlav kar dungi." else "Sir, pehle ek website banwa lo, phir badlav bolna."); return true }
                if (jobs.any { it.active && it.owner == Persona.JARVIS }) { Assistant.say("Boss, kaam ho raha hai. Khatam hote hi bolna."); return true }
                TaskHub.delegate(ctx, TaskHubCore.Kind.SITE_EDIT, text.trim(), j.target)
            }
            is IshaBossCore.Follow.Close -> {
                RouteProbe.hit("tool", "isha_close")
                val a = Assistant.edithTarget as? android.app.Activity
                try { EdithServer.stop() } catch (_: Throwable) {}
                if (a != null) { a.finish(); Assistant.say("Website band kar di, $name.") } else Assistant.say("Website pehle se band hai, $name.")
            }
            is IshaBossCore.Follow.Share -> {
                RouteProbe.hit("tool", "isha_share_link")
                val site = try { EdithPublish.lastSite(ctx) } catch (_: Throwable) { null }
                val live = site?.let { s -> try { SitePick.liveFor(s, EdithPublish.records(ctx)) } catch (_: Throwable) { null } }
                if (live == null) { Assistant.say("Sir, website abhi publish nahi hui, link nahi hai. Bolo publish karo, phir link bhej dungi."); return true }
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, live.url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val wa = Intent(send).setPackage("com.whatsapp")
                if (!Actions.launch(wa) && !Actions.launch(Intent.createChooser(send, "Link bhejo").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) Assistant.say("Sir, share nahi ho paya. Link copy hai: ${live.url}")
                else Assistant.say("Sir, WhatsApp khol diya, link daal diya. Contact chuno aur bhej do.")
            }
            is IshaBossCore.Follow.Install -> {
                RouteProbe.hit("tool", "isha_app_install")
                val j = jobs.lastOrNull { it.state == TaskHubCore.State.DONE && it.kind == TaskHubCore.Kind.APP }
                if (j == null) { Assistant.say("Boss, abhi koi app nahi bana. Bolo: ek calculator app bana."); return true }
                TaskHub.openIntent(ctx, j, 2)?.let { Actions.launch(it) }
                Assistant.say("Sir, app ka project khol diya. APK banane ke liye Code tab mein export dabao, phone pe build karke install hoga. Seedha install abhi nahi hota.")
            }
            is IshaBossCore.Follow.Ar -> {
                RouteProbe.hit("tool", "isha_ar_view")
                val m = lastModel(ctx)
                if (m == null) { Assistant.say("Sir, pehle Friday se ek 3D model banwao, jaise bolo: ek car ka 3D model bana."); return true }
                val i = Intent(ctx, Model3DActivity::class.java).putExtra(Model3DActivity.EXTRA_ID, m.id).putExtra(Model3DActivity.EXTRA_AR, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (!Actions.launch(i)) { Assistant.say("Sir, 3D screen khul nahi payi."); return true }
                Assistant.say(if (ArView.hasArCore(ctx)) "Ye lo sir, ${m.title} ab aapke kamre mein. Phone ko farsh ki taraf ghumao." else "Sir, is phone mein ARCore nahi hai, isliye camera ke upar 3D dikha rahi hoon.")
            }
        }
        return true
    }
}
