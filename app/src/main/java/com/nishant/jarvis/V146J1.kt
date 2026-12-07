package com.nishant.jarvis

import android.Manifest
import android.app.ActivityManager
import android.app.PendingIntent
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.ContactsContract
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** v1.46 slice: JARVIS phone/assistant (memory, phone control, screen, files, app lock, remote, voice/HUD). */
object V146J1 : V146.Slice {
    private val J = V146T.J; private val S = V146T.S; private val C = V146T.C
    private val H = V146T.H; private val SC = V146T.SC; private val X = V146T.X
    private fun s(n: String, d: String, req: Boolean = false) = V146T.s(n, d, req)
    private fun i(n: String, d: String, req: Boolean = false) = V146T.i(n, d, req)
    private fun b(n: String, d: String) = V146T.b(n, d)
    private fun e(n: String, d: String, vararg v: String) = V146T.e(n, d, *v)
    private fun k(vararg w: String) = w.toList()

    override val TOOLS: List<HfTools.T> = listOf(
        HfTools.T("notif_last", J, "🔔 Last notification", "Read out the newest notification (app, who, what).", emptyList(), S, H, false, "n:notif_last",
            k("last notification", "aakhri notification", "latest notification", "abhi kya notification aayi"), k("last notification padh", "abhi wali notification sunao")),
        HfTools.T("memory_when", J, "🧠 Kab bataya tha", "When did he tell Friday a remembered fact (date + how long ago).", listOf(s("query", "which fact", true)), S, H, false, "n:memory_when",
            k("kab bataya tha", "kab bola tha", "kis din bataya", "when did i tell"), k("maine car ka number kab bataya tha", "mummy ka birthday kab bataya tha")),
        HfTools.T("screen_translate", J, "🌐 Screen translate", "Translate the text on the screen (the same screen just read) into a language.", listOf(s("lang", "target language, default English")), S, H, false, "n:screen_translate",
            k("isko translate karo", "screen translate", "screen ka text translate"), k("isko hindi mein translate karo", "screen ka text english mein batao translate karke")),
        HfTools.T("screen_summary", J, "📰 Screen summary", "Short summary of the text on the screen (the same screen just read).", emptyList(), S, H, false, "n:screen_summary",
            k("isko summarize karo", "screen ka summary", "short mein batao screen"), k("screen ka summary do", "isko summarize karo")),
        HfTools.T("screen_copy", J, "📋 Screen copy", "Copy the text on the screen (the same screen just read) to the clipboard.", emptyList(), S, H, false, "n:screen_copy",
            k("screen ka text copy", "isko copy karo screen", "screen copy"), k("screen ka text copy karo", "jo screen pe likha hai copy kar do")),
        HfTools.T("file_open", J, "📂 File kholo", "Open a file from the last voice file list (1 = newest).", listOf(i("index", "1-based position, -1 = last")), S, X, false, "n:file_open",
            k("pehli wali kholo", "file kholo", "doosri wali kholo"), k("pehli wali kholo", "doosri file kholo")),
        HfTools.T("file_share", J, "📤 File share", "Share a file from the last voice file list to another app/person.", listOf(i("index", "1-based position, -1 = last")), C, X, false, "n:file_share",
            k("file share karo", "pehli wali share karo", "file bhejo"), k("pehli wali share karo", "ye file share karo")),
        HfTools.T("file_delete", J, "🗑️ File delete", "Delete a file from the last voice file list (Android shows its own Allow dialog).", listOf(i("index", "1-based position, -1 = last")), C, H, false, "n:file_delete",
            k("file delete karo", "pehli wali delete karo", "ye file hatao"), k("pehli wali delete karo", "ye file hata do")),
        HfTools.T("short_answers", J, "✂️ Chhota jawab", "Short spoken answers mode (1-2 sentences) on/off.", listOf(b("on", "on/off")), S, H, true, "n:short_answers",
            k("chhota jawab", "short answer", "lambe jawab", "ek line mein"), k("chhote jawab do", "lambe jawab wala mode")),
        HfTools.T("app_lock_schedule", J, "⏰🔒 Lock schedule", "Lock an app during a time window every day (e.g. raat 10 se subah 7 tak Instagram). Unlock = fingerprint/face, never a voice PIN.",
            listOf(s("rule", "his words: time window + app", true)), C, SC, false, "n:app_lock_schedule",
            k("se tak lock", "raat ko lock", "lock schedule", "time pe lock"), k("raat 10 se subah 7 tak instagram lock karo", "youtube ko 11 se 6 tak lock karo")),
        HfTools.T("app_lock_bio", J, "👆 Fingerprint unlock", "Unlock locked apps with fingerprint/face (BiometricPrompt) instead of a PIN — status and on/off.", listOf(b("on", "on/off")), S, SC, false, "n:app_lock_bio",
            k("fingerprint lock", "biometric", "finger se unlock"), k("app lock fingerprint se kholo", "fingerprint wala lock on karo")),
    )

    override val OVERRIDES: List<HfTools.T> = listOf(
        HfTools.T("files", J, "📁 Files", "Find his files by words: kal ki PDF, last video, WhatsApp images, aaj ki photos, Downloads ki last file — spoken list, then open/share/delete. Blank → the Files screen.",
            listOf(s("query", "his words about the file"), e("action", "what to do with it", "list", "open", "share", "delete")), S, H, false, "n:files_find",
            k("files", "downloads", "kal ki pdf", "last video", "whatsapp images", "aaj ki photos", "downloads ki last file"), k("kal ki pdf dikhao", "downloads ki last file kholo")),
        HfTools.T("voice_settings", J, "🎙️ Awaaz", "Friday voice: change voice; speed dheere/tez/normal is kept per persona (Friday each own theirs).", listOf(s("voice", "voice wish"), e("speed", "slower/faster/normal", "slower", "faster", "normal")), S, H, false, "n:voice_settings",
            k("awaaz badlo", "voice change", "tez bolo", "dheere bolo", "voices"), k("dheere bolo", "jarvis ki awaaz badlo")),
        HfTools.T("device_info", J, "📱 Phone info", "Storage (free/total), RAM, Android version, model of this phone — spoken.", listOf(e("what", "what to tell", "storage", "ram", "all")), S, H, true, "n:device_info",
            k("storage", "ram", "android version", "phone info", "memory kitni", "kitna storage bacha"), k("phone me kitna storage bacha hai", "phone ki info batao")),
        HfTools.T("call", J, "📞 Call", "Phone call to a contact or number. Several contacts with that name → asks which one (1, 2…).", listOf(HfTools.P("contact", "contact", "name or number", true)), C, H, false, "n:call_pick",
            k("call", "phone lagao", "phone karo", "number milao", "कॉल"), k("mummy ko call karo", "rahul ko phone lagao")),
        HfTools.T("memory_remember", J, "🧠 Yaad rakhna", "Remember a fact about him (on-device), sorted into people / dates / preferences / other; birthdays & anniversaries get a yearly reminder.",
            listOf(s("fact", "the fact", true), e("category", "group (auto if blank)", "people", "dates", "preferences", "other")), S, H, false, "n:memory_save",
            k("yaad rakh", "yaad rakhna", "remember", "note kar le"), k("yaad rakhna meri car ka number 1234 hai", "yaad rakh mummy ka birthday 5 may")),
        HfTools.T("memory_recall", J, "🧠 Kya yaad hai", "What Friday remembers about him, grouped by category.", listOf(s("query", "what to look up"), e("category", "group", "people", "dates", "preferences", "other", "all")), S, H, false, "n:memory_list",
            k("kya yaad hai", "mere baare mein", "yaad hai kya"), k("tumhe mere baare mein kya yaad hai", "kya yaad hai")),
    )

    override fun route(t: String, raw: String): HfRouter.Route? = J1Route.route(t, raw)

    override fun native(ctx: Context, name: String, a: Map<String, String>, heard: String): HfResults.R? = when (name) {
        "device_info" -> deviceInfo(ctx)
        "call_pick" -> callPick(ctx, a["contact"].orEmpty().ifBlank { heard })
        "notif_last" -> notifLast()
        "memory_save" -> J1MemStore.save(ctx, a["fact"].orEmpty().ifBlank { heard }, a["category"])
        "memory_when" -> J1Memory.whenText(a["query"].orEmpty().ifBlank { J1Memory.whenQuery(HfText.strip(heard)) }, BrainEngine.memory.all(), System.currentTimeMillis()).let { (t, sp) -> HandsFree.show("memory_when", t, sp) }
        "memory_list" -> J1MemStore.list(ctx, a["category"].orEmpty().ifBlank { J1Memory.categoryWord(HfText.norm(heard)) ?: "all" })
        "screen_translate", "screen_summary", "screen_copy" -> J1ScreenAct.run(ctx, name, a, heard)
        "files_find" -> J1FilesAct.find(ctx, a["query"].orEmpty().ifBlank { heard }, a["action"].orEmpty().ifBlank { "list" }, heard)
        "file_open", "file_share", "file_delete" -> J1FilesAct.act(ctx, name, a["index"]?.toIntOrNull())
        "voice_settings" -> { val sp = a["speed"].orEmpty().let { x -> when { x in setOf("slower", "faster", "normal") -> x; Regex("(?i)dheere|slow|aaram|kam").containsMatchIn(x) -> "slower"; Regex("(?i)tez|fast|zyada|jaldi").containsMatchIn(x) -> "faster"; else -> "" } }
            if (sp.isNotBlank()) J1Voice.change(ctx, sp) else { val ph = listOf("awaaz", a["voice"].orEmpty()).joinToString(" ").trim().let { if (it == "awaaz") heard.ifBlank { "awaaz badlo" } else it }; HandsFree.legacy(ctx, ph); HfResults.R("voice_settings", ph) } }
        "short_answers" -> J1Voice.short(ctx, a["on"]?.let { it != "false" } ?: true)
        "app_lock_schedule" -> J1LockAct.schedule(ctx, a["rule"].orEmpty().ifBlank { heard })
        "app_lock_bio" -> J1LockAct.bio(ctx)
        else -> null
    }

    // ------------------------------------------------------------------ phone control
    fun deviceInfo(ctx: Context): HfResults.R {
        val st = StatFs(Environment.getDataDirectory().path)
        val mi = ActivityManager.MemoryInfo(); try { (ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi) } catch (_: Throwable) {}
        val (text, spoken) = J1Route.storageText(st.availableBytes, st.totalBytes, mi.availMem, mi.totalMem, "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}", Build.VERSION.RELEASE ?: "?")
        return HandsFree.show("device_info", text, spoken, mapOf("text" to text, "free" to J1Route.gb(st.availableBytes), "total" to J1Route.gb(st.totalBytes)))
    }

    /** Tests swap the contact book. */
    @Volatile var contactsOverride: List<J1Contacts.C>? = null
    fun contacts(ctx: Context): List<J1Contacts.C>? {
        contactsOverride?.let { return it }
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        val out = ArrayList<J1Contacts.C>()
        try { ctx.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use { c ->
            while (c.moveToNext()) { val n = c.getString(0) ?: continue; val num = c.getString(1) ?: continue; out.add(J1Contacts.C(n, num)) } } } catch (_: Throwable) {}
        return out
    }
    /** Hook for tests: what the old chain was handed / which number was dialled. */
    @Volatile var legacySink: ((String) -> Unit)? = null
    private fun legacy(ctx: Context, phrase: String) { legacySink?.invoke(phrase) ?: HandsFree.legacy(ctx, phrase) }

    fun callPick(ctx: Context, q0: String): HfResults.R {
        val q = J1Route.cleanContact(q0)
        val digits = q.replace(" ", "")
        if (digits.length >= 6 && digits.all { it.isDigit() || it == '+' }) { legacy(ctx, "$q ko call karo"); return HfResults.R("call", q) }
        val book = contacts(ctx) ?: run { legacy(ctx, "$q ko call karo"); return HfResults.R("call", q) }   // no permission → the old chain says so
        val m = J1Contacts.match(q, book)
        if (m.size <= 1 || m.map { it.name.lowercase() }.distinct().size == 1 && m.size == 1) { legacy(ctx, "${m.firstOrNull()?.name ?: q} ko call karo"); return HfResults.R("call", m.firstOrNull()?.name ?: q) }
        val question = J1Contacts.question(q, m)
        val r = HandsFree.show("call", question, "${q.replaceFirstChar { it.uppercase() }} naam ke ${m.size} contact mile. " + m.take(3).mapIndexed { i, c -> "${i + 1}: ${c.name}" }.joinToString(", ") + ". Kaunsa?",
            mapOf("choices" to m.joinToString("|") { it.name }))
        J1Hud.choices(m.map { it.name })
        askPick(ctx, q, m, 0)
        return r
    }
    @Volatile var askOverride: ((String, (String) -> Unit) -> Unit)? = null
    private fun ask(q: String, cb: (String) -> Unit) { askOverride?.invoke(q, cb) ?: Assistant.post { try { Assistant.ask(q, cb) } catch (_: Throwable) {} } }
    private fun askPick(ctx: Context, q: String, m: List<J1Contacts.C>, tries: Int) {
        ask(if (tries == 0) "Kaunsa? Pehla, doosra… ya naam bolo." else "Samjha nahi. 1 se ${m.size} mein se number bolo.") { ans ->
            J1Hud.choices(emptyList())
            when (val idx = J1Contacts.pick(ans, m)) {
                null -> if (tries < 1) askPick(ctx, q, m, tries + 1) else HandsFree.show("call", "Theek hai, call nahi kiya.")
                -1 -> HandsFree.show("call", "Theek hai, call nahi kiya.")
                else -> { val c = m[idx]
                    // same exact name twice → only the number tells them apart; else the old chain (its own Haan/Nahi + dial) with the full name
                    if (m.count { it.name.equals(c.name, true) } > 1) legacy(ctx, "${c.number.filter { it.isDigit() || it == '+' }} ko call karo") else legacy(ctx, "${c.name} ko call karo") }
            }
        }
    }

    fun notifLast(): HfResults.R {
        val l = try { JarvisNotifListener.recent() } catch (_: Throwable) { emptyList() }
        if (l.isEmpty()) return HandsFree.show("notif_last", "🔔 Koi notification nahi mili. (Settings → Notification access → Friday on hona chahiye.)", "Koi notification nahi mili. Notification access on hai na?")
        val n = l.maxByOrNull { it.time }!!
        val mins = ((System.currentTimeMillis() - n.time) / 60_000L).coerceAtLeast(0)
        val ago = if (mins < 1) "abhi" else if (mins < 60) "$mins min pehle" else "${mins / 60} ghante pehle"
        val secret = Regex("(?i)\\b(?:otp|password|pin|code|cvv)\\b|\\b\\d{4,8}\\b.*\\b(?:otp|code)\\b").containsMatchIn(n.text + " " + n.title)
        val body = if (secret) "(OTP/code wala message — main zor se nahi padhta, screen pe dekho)" else n.text.take(200)
        return HandsFree.show("notif_last", "🔔 ${n.app} · ${n.title} ($ago)\n$body", "${n.app} se, ${n.title}: ${if (secret) "ek OTP ya code aaya hai, screen pe dekh lo" else n.text.take(160)}.", mapOf("text" to "${n.title}: ${n.text}", "app" to n.app))
    }
}

/** Memory v2 storage: category sidecar next to the v1.16 memory.json (facts themselves untouched → old data safe). */
object J1MemStore {
    private fun file(ctx: Context) = File(File(ctx.filesDir, "brain"), "memory_cat.json")
    @Synchronized fun cats(ctx: Context): MutableMap<Long, String> {
        val f = file(ctx); val m = HashMap<Long, String>()
        try { if (f.exists()) JSONObject(f.readText()).let { o -> o.keys().forEach { k -> m[k.toLong()] = o.getString(k) } } } catch (_: Throwable) {}
        // migration: facts saved before v1.46 get an automatic category once (kept as they are)
        var changed = false
        for (fa in BrainEngine.memory.all()) if (fa.id !in m) { m[fa.id] = J1Memory.classify(fa.text); changed = true }
        if (changed) write(ctx, m)
        return m
    }
    @Synchronized fun write(ctx: Context, m: Map<Long, String>) { try { file(ctx).parentFile?.mkdirs(); file(ctx).writeText(JSONObject().apply { m.forEach { (k, v) -> put(k.toString(), v) } }.toString()) } catch (_: Throwable) {} }
    fun withCats(ctx: Context): List<Pair<LongMemory.Fact, String>> { val m = cats(ctx); return BrainEngine.memory.all().map { it to (m[it.id] ?: J1Memory.classify(it.text)) } }

    fun save(ctx: Context, fact0: String, cat0: String?): HfResults.R {
        val fact = fact0.replace(Regex("(?i)^(?:yaad rakhna|yaad rakh lo|yaad rakh|yaad rakho)\\s*(?:ki\\s+)?"), "").trim()
        if (fact.length < 3) return HandsFree.show("memory_remember", "🧠 Kya yaad rakhun? Bolo: \"yaad rakhna mummy ka birthday 5 may\"")
        if (Regex("(?i)\\b(?:password|pin|otp|cvv|atm)\\b").containsMatchIn(fact)) return HandsFree.show("policy", "🔒 Password / PIN / OTP main yaad nahi rakhta, Boss — ye kahin safe likho.")
        val f = BrainEngine.memory.add(fact)
        val cat = J1Memory.categoryOf(cat0, f.text)
        val m = cats(ctx); m[f.id] = cat; write(ctx, m)
        var extra = ""
        J1Memory.birthday(f.text)?.let { b ->
            val txt = J1Memory.reminderText(b)
            val have = try { HfReminders.all(ctx).any { it.text == txt } } catch (_: Throwable) { false }
            if (!have) try { val at = J1Memory.nextYearly(b.month, b.day, System.currentTimeMillis()); HfReminders.add(ctx, at, txt, "yearly"); extra = "\n⏰ Har saal ${b.day}/${b.month} subah 9 baje yaad dilaunga." } catch (_: Throwable) {}
        }
        return HandsFree.show("memory_remember", "🧠 Yaad rakh liya (${J1Memory.LABEL[cat]}): ${f.text}$extra", "Yaad rakh liya: ${f.text}." + (if (extra.isNotEmpty()) " Har saal us din yaad bhi dila dunga." else ""), mapOf("text" to f.text, "category" to cat))
    }
    fun list(ctx: Context, cat: String): HfResults.R { val (t, sp) = J1Memory.listText(cat, withCats(ctx)); return HandsFree.show("memory_list", t, sp, mapOf("text" to t)) }
    /** The AI brain's memory block for THIS question (hooked into BrainEngine.extra — see PATCHES.md). */
    fun block(q: String): String? = try { val ctx = Assistant.app; J1Memory.relevantBlock(q, withCats(ctx), System.currentTimeMillis()).ifBlank { null } } catch (_: Throwable) { null }
}

/** "isko translate / summary / copy" on the screen text (a11y tree first, OCR only when the tree is empty). */
object J1ScreenAct {
    @Volatile var readOverride: (() -> String)? = null
    @Volatile var aiOverride: ((String, String) -> String?)? = null
    fun fromNodes(l: List<String>): String = l.map { it.trim() }.filter { it.isNotBlank() }.distinct().joinToString("\n")
    fun text(ctx: Context): String {
        if (J1Screen.recent()) return J1Screen.text
        readOverride?.let { return it().also { J1Screen.keep(it) } }
        val a11y = JarvisAccessibilityService.instance
        var t = try { if (a11y != null) fromNodes(ScreenNodes.snapshot(a11y).nodes.map { it.text.ifBlank { it.desc } }) else "" } catch (_: Throwable) { "" }
        if (t.isBlank()) t = AssistOverlay.freshScreen().orEmpty()
        if (t.isBlank() && a11y != null && Build.VERSION.SDK_INT >= 30) {   // OCR only when the tree has nothing (games, images, video)
            val latch = CountDownLatch(1); var ocr = ""
            try { a11y.screenshotWithReason { bmp, _ -> if (bmp == null) latch.countDown() else Thread { try { ocr = ScreenOcr.read(bmp).orEmpty() } catch (_: Throwable) {} finally { try { bmp.recycle() } catch (_: Throwable) {}; latch.countDown() } }.start() } } catch (_: Throwable) { latch.countDown() }
            latch.await(8, TimeUnit.SECONDS); t = ocr
        }
        J1Screen.keep(t); return t
    }
    private fun ai(ctx: Context, sys: String, user: String): String? {
        aiOverride?.let { return it(sys, user) }
        return try { if (Prefs.apiKey.isNotBlank()) Gemini.chat(user, sys, emptyList(), false, BrainEngine.meter).text.trim() else null } catch (_: Throwable) { null } ?: try { HandsFree.freeChat(ctx, sys, user)?.first } catch (_: Throwable) { null }
    }
    fun run(ctx: Context, name: String, a: Map<String, String>, heard: String): HfResults.R {
        val t = text(ctx)
        if (t.isBlank()) return HandsFree.show(name, "🖥️ Screen pe padhne layak text nahi mila. Screen Control (accessibility) on karo, phir \"screen padho\" bolo.", "Screen ka text nahi mila. Screen Control on hai na?")
        val clean = t.lines().filterNot { Regex("(?i)\\b(?:otp|password|cvv)\\b").containsMatchIn(it) }.joinToString("\n")
        return when (name) {
            "screen_copy" -> { HandsFree.copy(ctx, clean); HandsFree.show(name, "📋 Screen ka text copy ho gaya (${clean.length} akshar):\n${clean.take(300)}", "Screen ka text copy kar diya.", mapOf("text" to clean)) }
            "screen_translate" -> { val lang = a["lang"].orEmpty().ifBlank { J1Screen.lang(HfText.norm(heard)) ?: "English" }
                val ans = ai(ctx, "Translate the user's text into $lang. Reply with ONLY the translation.", clean.take(2500))
                if (ans.isNullOrBlank()) HandsFree.show(name, "🌐 Translate ke liye AI chahiye (AI Brain mein koi free key). Screen ka text copy kar diya hai.").also { HandsFree.copy(ctx, clean) }
                else HandsFree.show(name, "🌐 Screen → $lang:\n$ans", J1Short.trim(ans, 2, 240), mapOf("text" to ans)) }
            else -> { val ans = ai(ctx, "Summarize this phone-screen text for Nishant in short Hinglish: max 3 bullet points, skip buttons/menus. Never read out OTPs or passwords.", clean.take(3500))
                val s = ans?.takeIf { it.isNotBlank() } ?: ("(bina AI) " + J1Screen.offlineSummary(clean))
                HandsFree.show(name, "📰 Screen summary:\n$s", J1Short.trim(s.replace(Regex("[•*-]\\s*"), ""), 2, 240), mapOf("text" to s)) }
        }
    }
}

/** Files by voice on MediaStore (all-files access is already in the manifest; Android 11+ delete = system dialog). */
object J1FilesAct {
    @Volatile var queryOverride: ((J1Files.Q) -> List<J1Files.F>)? = null
    fun query(ctx: Context, q: J1Files.Q): List<J1Files.F> {
        queryOverride?.let { return it(q) }
        val base = MediaStore.Files.getContentUri("external")
        val pathCol = if (Build.VERSION.SDK_INT >= 29) "relative_path" else "_data"     // relative_path is API 29+
        val (sel0, args) = J1Files.selection(q); val sel = sel0.replace("relative_path", pathCol)
        val out = ArrayList<J1Files.F>()
        val proj = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.MIME_TYPE, pathCol, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_ADDED)
        try { ctx.contentResolver.query(base, proj, sel, args.toTypedArray(), MediaStore.MediaColumns.DATE_ADDED + " DESC")?.use { c ->
            while (c.moveToNext() && out.size < (if (q.newestOnly) 1 else 5)) {
                val id = c.getLong(0); val name = c.getString(1) ?: continue
                if (name.startsWith(".")) continue
                out.add(J1Files.F(id, name, c.getString(2) ?: "*/*", c.getString(3) ?: "", c.getLong(4), c.getLong(5) * 1000, ContentUris.withAppendedId(base, id).toString()))
            } } } catch (_: Throwable) {}
        return out
    }
    fun find(ctx: Context, words: String, action: String, heard: String): HfResults.R {
        val q = J1Files.build(words, System.currentTimeMillis())
        val l = query(ctx, q); J1Files.keep(l)
        val (t, sp) = J1Files.listText(q, l, System.currentTimeMillis())
        if (q.kind == "any" && q.from == null && q.folder == null && !q.newestOnly) { HandsFree.legacy(ctx, "files dikhao"); return HfResults.R("files", "files dikhao") }   // plain "meri files" → the Files screen as before
        val r = HandsFree.show("files", t, sp, if (l.isEmpty()) emptyMap() else mapOf("title" to l[0].name, "url" to l[0].uri, "text" to l.joinToString("\n") { it.name }))
        if (l.isNotEmpty() && action in setOf("open", "share", "delete")) HfTools.byId("file_$action")?.let { HandsFree.run(ctx, it, mapOf("index" to "1"), heard) }
        return r
    }
    @Volatile var startOverride: ((Intent) -> Unit)? = null
    private fun start(ctx: Context, i: Intent, title: String) {
        startOverride?.let { it(i); return }
        Assistant.post { try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Throwable) {} }
        try { HfNotif.post(ctx, 33, title, "Tap karke kholo", PendingIntent.getActivity(ctx, 33, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)) } catch (_: Throwable) {}
    }
    fun act(ctx: Context, name: String, idx0: Int?): HfResults.R {
        val l = J1Files.list()
        if (l.isEmpty()) return HandsFree.show(name, "📁 Pehle file dhundo, jaise \"kal ki PDF dikhao\".")
        val idx = when { idx0 == null || idx0 == 0 -> 0; idx0 < 0 -> l.size - 1; else -> (idx0 - 1).coerceIn(0, l.size - 1) }
        val f = l[idx]; val uri = Uri.parse(f.uri)
        return when (name) {
            "file_open" -> { start(ctx, Intent(Intent.ACTION_VIEW).setDataAndType(uri, f.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "📂 ${f.name}"); HandsFree.show(name, "📂 Khol raha hoon: ${f.name}", "Khol raha hoon.") }
            "file_share" -> { val send = Intent(Intent.ACTION_SEND).setType(f.mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                start(ctx, Intent.createChooser(send, "Friday — ${f.name}"), "📤 ${f.name} share karo"); HandsFree.show(name, "📤 Share khol diya: ${f.name} — app chuno.", "Share khol diya.") }
            else -> delete(ctx, f)
        }
    }
    private fun delete(ctx: Context, f: J1Files.F): HfResults.R {
        val uri = Uri.parse(f.uri)
        if (Build.VERSION.SDK_INT >= 30) {
            return try {
                val pi = MediaStore.createDeleteRequest(ctx.contentResolver, listOf(uri))
                try { pi.send() } catch (_: Throwable) {}
                try { HfNotif.post(ctx, 34, "🗑️ ${f.name} delete karna hai?", "Tap karo → Allow", pi) } catch (_: Throwable) {}
                J1Files.keep(J1Files.list().filter { it.id != f.id })
                HandsFree.show("file_delete", "🗑️ Android ka dialog khula: \"${f.name}\" — Allow dabao to delete hogi. (Dialog na dikhe to notification tap karo.)", "Android poochega, Allow dabao to file delete ho jayegi.")
            } catch (e: Throwable) { HandsFree.show("file_delete", "❌ Delete nahi ho paya: ${e.message?.take(60)}") }
        }
        return try { val n = ctx.contentResolver.delete(uri, null, null); HandsFree.show("file_delete", if (n > 0) "🗑️ Delete ho gayi: ${f.name}" else "❌ Delete nahi hui: ${f.name}") }
        catch (e: Throwable) { HandsFree.show("file_delete", "❌ Delete nahi ho paya: ${e.message?.take(60)}") }
    }
}

/** Per-persona speaking speed + "chhota jawab" mode. */
object J1Voice {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("v146_j1", Context.MODE_PRIVATE)
    @Volatile private var cache: Map<String, Float>? = null
    @Volatile private var shortCache: Boolean? = null
    fun factor(ctx: Context?, persona: String): Float {
        val c = cache ?: (ctx?.let { x -> listOf(Persona.JARVIS, Persona.FRIDAY, Persona.EDITH).associateWith { sp(x).getFloat("rate_$it", 1f) } } ?: return 1f).also { cache = it }
        return (c[persona] ?: 1f).coerceIn(0.6f, 1.6f)
    }
    fun reset() { cache = null; shortCache = null }
    fun step(cur: Float, speed: String): Float = when (speed) { "normal" -> 1f; "slower" -> (cur - 0.15f).coerceAtLeast(0.6f); else -> (cur + 0.15f).coerceAtMost(1.6f) }
    fun change(ctx: Context, speed: String): HfResults.R {
        val p = try { Prefs.persona } catch (_: Throwable) { Persona.JARVIS }
        val nv = step(sp(ctx).getFloat("rate_$p", 1f), speed)
        sp(ctx).edit().putFloat("rate_$p", nv).apply(); cache = null
        val who = p.uppercase()
        val pct = (nv * 100).toInt()
        return HandsFree.show("voice_settings", "🎚️ $who ki speed: $pct% (${if (speed == "slower") "dheere" else if (speed == "normal") "normal" else "tez"}). Baaki personas ki speed apni-apni rahegi.",
            if (speed == "slower") "Theek hai, ab dheere bolunga." else if (speed == "normal") "Normal speed pe aa gaya." else "Theek hai, ab thoda tez bolunga.", mapOf("rate" to nv.toString()))
    }
    fun shortOn(ctx: Context?): Boolean = shortCache ?: (ctx?.let { sp(it).getBoolean("short", false) } ?: false).also { if (ctx != null) shortCache = it }
    fun short(ctx: Context, on: Boolean): HfResults.R {
        sp(ctx).edit().putBoolean("short", on).apply(); shortCache = on
        return HandsFree.show("short_answers", if (on) "✂️ Chhota jawab mode ON: 1-2 line mein bolunga." else "📖 Chhota jawab mode OFF: poora jawab dunga.", if (on) "Theek hai, ab chhote jawab dunga." else "Theek hai, ab poore jawab dunga.")
    }
    /** What HandsFree.show speaks: trimmed to 1-2 sentences in "chhota jawab" mode (the screen keeps the full text). */
    fun spoken(s: String): String = if (try { shortOn(Assistant.app) } catch (_: Throwable) { false }) J1Short.trim(s) else s
    /** AI prompt line (hooked into BrainEngine.extra). */
    fun promptLine(): String = if (try { shortOn(Assistant.app) } catch (_: Throwable) { false }) J1Short.PROMPT else ""
}

/** Tiny HUD hook: the current choices ("Rahul — 2 mile") + the last-result card's chips. */
object J1Hud {
    @Volatile var current: List<String> = emptyList(); private set
    @Volatile var listener: ((List<String>) -> Unit)? = null
    fun chips(l: List<String>): List<HudCore.Chip> = l.take(4).mapIndexed { i, n -> HudCore.Chip("${i + 1} · ${n.take(14)}", (i + 1).toString()) }
    /** "Rahul — 2 mile": the names as HUD chips (tap = answers the pending question, like saying "1"/"2"). */
    fun choices(l: List<String>) { current = l; try { listener?.invoke(l) } catch (_: Throwable) {}
        try { Assistant.post { try { JarvisHud.viewForTests?.setChips(chips(l)) } catch (_: Throwable) {} } } catch (_: Throwable) {} }
}

/** App lock: daily schedule windows (checked by the existing a11y lock — PATCHES.md) + fingerprint/face unlock. Never a voice PIN. */
object J1LockAct {
    data class Stored(val pkg: String, val label: String, val fromMin: Int, val toMin: Int)
    private fun sp(ctx: Context) = ctx.getSharedPreferences("v146_j1", Context.MODE_PRIVATE)
    fun rules(ctx: Context): List<Stored> = try { JSONArray(sp(ctx).getString("lock_rules", "[]")).let { a -> (0 until a.length()).map { a.getJSONObject(it).let { o -> Stored(o.getString("pkg"), o.optString("label"), o.getInt("from"), o.getInt("to")) } } } } catch (_: Throwable) { emptyList() }
    private fun save(ctx: Context, l: List<Stored>) = sp(ctx).edit().putString("lock_rules", JSONArray().apply { l.forEach { put(JSONObject().put("pkg", it.pkg).put("label", it.label).put("from", it.fromMin).put("to", it.toMin)) } }.toString()).apply()
    @Volatile var minuteOverride: Int? = null
    /** Called from JarvisAccessibilityService's lock check (PATCHES.md). */
    fun lockedNow(ctx: Context, pkg: String): Boolean {
        val l = rules(ctx).filter { it.pkg == pkg }; if (l.isEmpty()) return false
        val m = minuteOverride ?: Calendar.getInstance().let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
        return l.any { J1Lock.active(J1Lock.Rule(it.label, it.fromMin, it.toMin), m) }
    }
    @Volatile var appsOverride: List<Pair<String, String>>? = null
    /** (label, package) of launcher apps. */
    fun apps(ctx: Context): List<Pair<String, String>> = appsOverride ?: try {
        val pm = ctx.packageManager
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).map { it.loadLabel(pm).toString() to it.activityInfo.packageName }.distinctBy { it.second }
    } catch (_: Throwable) { emptyList() }
    fun findApp(name: String, apps: List<Pair<String, String>>): Pair<String, String>? {
        val n = name.lowercase().replace(Regex("[^a-z0-9 ]"), "").trim(); if (n.isBlank()) return null
        return apps.firstOrNull { it.first.lowercase() == n } ?: apps.filter { it.first.lowercase().replace(Regex("[^a-z0-9 ]"), "").let { l -> l.startsWith(n) || n.startsWith(l) && l.length >= 3 } }.minByOrNull { it.first.length }
    }
    fun schedule(ctx: Context, words: String): HfResults.R {
        val r = J1Lock.parse(words) ?: return HandsFree.show("app_lock_schedule", "⏰🔒 Samjha nahi. Aise bolo: \"raat 10 se subah 7 tak Instagram lock karo\".")
        val app = findApp(r.app, apps(ctx)) ?: return HandsFree.show("app_lock_schedule", "⏰🔒 \"${r.app}\" app phone mein nahi mili.")
        if (app.second == ctx.packageName || app.second in AppLockCore.NEVER) return HandsFree.show("app_lock_schedule", "⏰🔒 ${app.first} ko lock nahi kar sakte (phone/settings/Friday khud).")
        save(ctx, rules(ctx).filter { it.pkg != app.second } + Stored(app.second, app.first, r.fromMin, r.toMin))
        try { Prefs.lockEnabled = true; Prefs.lockBiometric = true } catch (_: Throwable) {}
        val a11y = JarvisAccessibilityService.instance != null
        return HandsFree.show("app_lock_schedule", "⏰🔒 ${app.first}: roz ${J1Lock.hhmm(r.fromMin)} se ${J1Lock.hhmm(r.toMin)} tak lock. Kholne ke liye fingerprint/face (PIN bolke kabhi nahi)." + (if (a11y) "" else "\n⚠️ Screen Control (accessibility) on karo, tabhi lock lagega."),
            "${app.first} roz ${J1Lock.hhmm(r.fromMin)} se ${J1Lock.hhmm(r.toMin)} tak lock rahega. Kholne ke liye fingerprint.", mapOf("pkg" to app.second))
    }
    /** v1.61.3 (audit row 55): REMOVE a lock schedule — one app ("instagram") or all (blank / "sab"). Returns the labels removed. */
    fun unschedule(ctx: Context, app: String): List<String> {
        val all = rules(ctx); if (all.isEmpty()) return emptyList()
        val n = app.lowercase().replace(Regex("[^a-z0-9 ]"), "").trim()
        val gone = if (n.isBlank() || n in setOf("sab", "saare", "sare", "all", "har")) all
            else findApp(n, all.map { it.label to it.pkg }.distinctBy { it.second })?.let { hit -> all.filter { it.pkg == hit.second } } ?: emptyList()
        if (gone.isNotEmpty()) save(ctx, all - gone.toSet())
        return gone.map { it.label.ifBlank { it.pkg } }.distinct()
    }
    fun bio(ctx: Context): HfResults.R {
        val ok = Build.VERSION.SDK_INT >= 28 && try { ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT) || ctx.packageManager.hasSystemFeature("android.hardware.biometrics.face") } catch (_: Throwable) { false }
        try { Prefs.lockBiometric = true } catch (_: Throwable) {}
        return HandsFree.show("app_lock_bio", if (ok) "👆 App lock ab fingerprint/face se khulega (lock screen pe khud poochega). PIN bolke kabhi nahi." else "👆 Fingerprint on kar diya, par is phone pe biometric nahi mila — PIN/passphrase screen pe hi daalo.",
            if (ok) "Theek hai, locked app ab fingerprint se khulegi." else "Is phone pe fingerprint nahi mila.")
    }
}

/** HUD result card: the last result's text + 3 chips (Copy / Share / Dobara) on the orb's HUD window. */
object J1Card {
    private val SKIP = setOf("policy", "chain", "listen_stop", "call", "persona_switch")
    fun chipsFor(r: HfResults.R?): List<HudCore.Chip> {
        if (r == null || r.tool in SKIP || r.text.isBlank() || r.text.length < 12) return emptyList()
        return listOf(HudCore.Chip("📋 Copy", "result copy karo"), HudCore.Chip("📤 Share", "result share karo"), HudCore.Chip("🔁 Dobara", "result dobara bolo"))
    }
    /** Hooked into HandsFree.show (PATCHES.md): main thread. */
    fun onResult(r: HfResults.R) {
        val chips = chipsFor(r); if (chips.isEmpty()) return
        try { JarvisHud.viewForTests?.let { v -> v.replyText(r.text.take(400)); v.setChips(chips) } } catch (_: Throwable) {}
    }
}
