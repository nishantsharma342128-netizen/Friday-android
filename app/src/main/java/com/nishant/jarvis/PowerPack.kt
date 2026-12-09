package com.nishant.jarvis

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.OpenableColumns
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Base64
import android.view.KeyEvent
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Calendar
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * v1.14 Power Pack — Android glue: greeting, gesture runner, clap listener, multi-step runner, screen analysis (Gemini vision),
 * wallpaper, health reminders, notification feed, DND / media keys, call confirmation and the extra voice commands.
 */
object PowerPack {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var app: Context
    fun init(ctx: Context) { app = ctx.applicationContext }
    private fun say(s: String, then: (() -> Unit)? = null) = Assistant.say(s, then = then)
    private val boss get() = if (Prefs.callBoss) "Boss" else Prefs.userName.ifBlank { "Boss" }

    // ------------------------------------------------------------------ greeting
    fun greetingText(cal: Calendar = Calendar.getInstance(), longGap: Boolean = false): String =
        if (Masti.active && (Prefs.greetText.isBlank() || Prefs.greetText == Greeting.DEFAULT_TEMPLATE))   // v1.14.1 Masti mode (persona's own flavour)
            Greeting.greet(cal.get(Calendar.HOUR_OF_DAY)) + "! " + Masti.pick(Prefs.persona, if (longGap) Masti.Ev.LONG_GAP else Masti.Ev.GREET, boss)
        else Greeting.text(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), Prefs.userName, Prefs.callBoss, Persona.name, Prefs.greetText,
            java.text.SimpleDateFormat("EEEE", Locale.ENGLISH).format(cal.time))

    // ------------------------------------------------------------------ multi-step
    @Volatile var chainRunning = false

    /** Handles "Instagram kholo aur screenshot lo" style chains. Returns true if it took the text. */
    fun tryChain(text: String): Boolean {
        if (chainRunning) return false
        val steps = MultiStep.split(text, chainParse)
        if (steps != null) { runChain(steps); return true }
        // Gemini split only when it really looks like ≥2 actions and at least one piece is a known command (saves his free quota)
        val anyKnown = text.split(Regex("\\s+(?:aur|phir|fir|then|and)\\s+|,")).any { MultiStep.actionable(CommandParser.parse(it)) }
        if (anyKnown && MultiStep.looksChained(text) && Prefs.apiKey.isNotBlank()) {
            Assistant.thinking(true)
            thread(name = "chain-split") {
                val list = try { MultiStep.parseGeminiList(com.nishant.jarvis.os.KarenAi.raw("powerpack", "You split phone-assistant commands. Output JSON only.", MultiStep.geminiPrompt(text), EdithGen.models("auto"), 300, 0.1, null)) } catch (_: Exception) { emptyList() }
                val st = list.map { MultiStep.Step(it, CommandParser.parse(it)) }.filter { MultiStep.actionable(it.cmd) }
                main.post {
                    Assistant.thinking(false)
                    if (st.size >= 2) runChain(st.take(6)) else Actions.execute(CommandParser.parse(text), text)
                }
            }
            return true
        }
        return false
    }

    /** v1.61.1: each chain run has its own number; a cancelled (superseded) chain's pending steps see a newer number and stop. */
    @Volatile private var chainGen = 0
    /** v1.61.1: a newer multi-step ask arrived — stop this chain without a word (its pending callbacks become no-ops). */
    fun cancelForNew() {
        if (!chainRunning) return
        chainGen++; chainRunning = false; Assistant.quiet = false; SmartHands.endTask(); chainListener?.invoke(lastChain, lastChain.size)
    }

    fun runChain(steps: List<MultiStep.Step>) {
        val g = ++chainGen
        chainRunning = true
        Assistant.addLog("SYS", "⚡ ${steps.size} steps:\n" + MultiStep.describe(steps))
        lastChain = steps
        SmartHands.beginTask(chain = true)   // v1.61: fresh step history for this task
        chainListener?.invoke(steps, -1)
        say("Theek hai $boss, ${steps.size} kaam ek ke baad ek.") { if (g == chainGen) step(steps, 0, g) }
    }
    /** Shown on the chat screen as a step list (index = running step, -1 = starting, size = done). */
    var chainListener: ((List<MultiStep.Step>, Int) -> Unit)? = null
    var lastChain: List<MultiStep.Step> = emptyList()

    private fun step(steps: List<MultiStep.Step>, i: Int, g: Int = chainGen) {
        if (g != chainGen) return   // v1.61.1: superseded by a newer ask
        if (i >= steps.size) { chainRunning = false; SmartHands.endTask(); chainListener?.invoke(steps, steps.size); Assistant.addLog("SYS", "✓ Sab steps ho gaye"); return }
        val s = steps[i]
        chainListener?.invoke(steps, i)
        Assistant.addLog("SYS", "▶ Step ${i + 1}/${steps.size}: ${s.text}")
        Assistant.quiet = i < steps.size - 1           // only the last step speaks
        // auto-router per step: "EDITH se portfolio banwao aur FRIDAY se reel edit karwao" switches persona between steps
        if (Prefs.autoRoute) {
            val d = PersonaRouter.decide(s.text, Prefs.persona, chainParse)
            if (d.persona != Prefs.persona && d.cmd !is Cmd.Persona) { Assistant.addLog("SYS", "🔀 Step ${i + 1} → ${d.persona.uppercase(Locale.ROOT)}"); Persona.route(d.persona) }
        }
        val before = if (PhoneSense.screenStep(s.cmd)) SmartHands.screenNow() else null   // v1.61: screen before, to verify after
        if (PhoneSense.screenStep(s.cmd)) SmartHands.last = null
        try { Actions.execute(s.cmd, s.text) } catch (_: Exception) {}
        if (MultiStep.endsChain(s.cmd) || !Assistant.quiet && i < steps.size - 1 && Assistant.pendingFollowUp != null) {
            Assistant.quiet = false; chainRunning = false; SmartHands.endTask()
            if (i < steps.size - 1) Assistant.addLog("SYS", "Baaki steps baad mein (ye kaam lamba hai) — phir bolna: " + steps.drop(i + 1).joinToString(" aur ") { it.text })
            return
        }
        main.postDelayed({
            if (g != chainGen) return@postDelayed
            // v1.61: verify the step really happened (app opened / tap / type), recover once (back → reopen app), else stop with one line
            SmartHands.afterChainStep(s.cmd, s.text, i + 1, before) { ok, line ->
                if (g != chainGen) return@afterChainStep
                Assistant.quiet = false
                if (ok) step(steps, i + 1, g)
                else {
                    chainRunning = false; SmartHands.endTask(); chainListener?.invoke(steps, steps.size)
                    Assistant.addLog("SYS", "⛔ " + (line ?: "") + "\n" + SmartHands.mem.summary())
                    say((line ?: "Atak gaya.") + if (i < steps.size - 1) " Baaki ${steps.size - i - 1} step roke." else "")
                }
            }
        }, MultiStep.waitAfter(s.cmd))
    }

    // ------------------------------------------------------------------ smart auto-router
    private val chainParse: (String) -> Cmd = { t -> PersonaRouter.chainParse(t) { CommandParser.parse(it) } }

    /** Routes a single command to the right persona (hand-off line in the current voice, then the new persona does it). */
    fun tryRoute(text: String): Boolean {
        if (PersonaGate.settled()) {   // v1.54: the owner already took it (owner map) — it does it, no second bounce
            val p: (String) -> Cmd = { CommandParser.parse(it) }
            Actions.execute(RoleBook.cmdFor(Prefs.persona, text, p(text), p), text); return true
        }
        if (McuStore.strict) return McuHooks.route(text)   // v1.21: his rule — each persona only does its allotted work
        if (!Prefs.autoRoute) return false
        val d = PersonaRouter.decide(text, Prefs.persona, BrainEngine.inChat(Prefs.persona)) { CommandParser.parse(it) }
        if (d.cmd is Cmd.Persona) return false
        try { Assistant.routeStage = "router ${d.persona} · ${d.cmd::class.java.simpleName}"; Assistant.trace("2 route", "persona router → ${d.persona} · ${d.cmd::class.java.simpleName}" + (if (d.ambiguous) " (Gemini se poochega)" else "")) } catch (_: Throwable) {}   // v1.49.2 trace
        if (PersonaGate.KAREN_ONLY) { Actions.execute(d.cmd, d.text); return true }   // v1.68: one assistant — no persona router / hand-off
        if (d.ambiguous && Prefs.apiKey.isNotBlank()) {
            Assistant.thinking(true)
            thread(name = "route") {
                val who = try { PersonaRouter.parseGemini(com.nishant.jarvis.os.KarenAi.raw("powerpack", "Answer with one word.", PersonaRouter.geminiPrompt(text), ROUTER_MODELS, 20, 0.0, null)) } catch (_: Exception) { null } ?: Persona.JARVIS
                main.post { Assistant.thinking(false); handoff(d.copy(persona = who)) }
            }
            return true
        }
        if (d.persona == Prefs.persona) { Actions.execute(d.cmd, d.text); return true }   // d.cmd may be the router's better reading ("code likho" = EDITH, not typing)
        handoff(d); return true
    }
    /** Cheapest free models first (the router question is tiny; flash-lite has the biggest free quota). */
    val ROUTER_MODELS = listOf("gemini-3.1-flash-lite", "gemini-flash-lite-latest", "gemini-3.5-flash-lite", "gemini-flash-latest")

    fun handoff(d: PersonaRouter.Decision) {
        if (d.persona == Prefs.persona) { Actions.execute(d.cmd, d.text); return }
        Assistant.addLog("SYS", "🔀 Auto-route → ${d.persona.uppercase(Locale.ROOT)} (${d.reason})")
        say(PersonaRouter.handoffLine(d.persona, boss, Prefs.persona, Masti.enabled(Prefs.persona))) {
            Persona.route(d.persona)
            Actions.execute(d.cmd, d.text)
        }
    }

    // ------------------------------------------------------------------ gestures
    fun runGesture(ctx: Context, id: String, arg: String, source: String) {
        if (id == "none") return
        // v1.36: who asked — the clap / shake gesture he turned on, or the "test" button
        val src = when { source.contains("clap", true) -> ActionSource.CLAP; source.contains("shake", true) -> ActionSource.SHAKE; else -> ActionSource.BUTTON }
        ActionTrigger.begin(src, source)
        if (GestureActions.toCmd(id, arg) == null) try { ActionLog.add(ActionLog.Entry(System.currentTimeMillis(), src, GestureActions.summary(id, arg), source)) } catch (_: Throwable) {}
        Assistant.addLog("SYS", "$source → " + GestureActions.summary(id, arg))
        GestureActions.toCmd(id, arg)?.let { Actions.execute(it, GestureActions.get(id).label); return }
        when (id) {
            "wake" -> {
                // v1.34: every non-voice wake is logged with its source, so the Wake test screen shows WHO woke JARVIS
                try { WakeLog.add(WakeGate.Event(System.currentTimeMillis(), source, Persona.JARVIS, 1.0, WakeGate.Verdict.ACCEPT, "$source se jaga (ye gesture ON hai — Settings mein band kar sakte ho)", 0f, WakeLog.mediaActive(), WakeLog.screenOn())) } catch (_: Throwable) {}
                if (Assistant.overlayActive || !isAppForeground()) BottomFace.show(ctx) else Assistant.listenNow()
            }
            "music_toggle" -> mediaKey(ctx, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            "music_next" -> mediaKey(ctx, KeyEvent.KEYCODE_MEDIA_NEXT)
            "music_prev" -> mediaKey(ctx, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            "dnd" -> toggleDnd(ctx)
            "camera" -> Actions.launch(Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
            "selfie" -> Actions.launch(Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).putExtra("android.intent.extras.CAMERA_FACING", 1).putExtra("android.intent.extras.LENS_FACING_FRONT", 1).putExtra("android.intent.extra.USE_FRONT_CAMERA", true))
            "read_notifs" -> readNotifications()
            "dashboard" -> openScreen(ctx, PowerActivity.S_DASH)
            "screen_ai" -> analyzeScreen("Screen pe kya hai, short mein batao.")
            "wallpaper" -> wallpaper(ctx, "random")
            else -> Assistant.addLog("SYS", "Action set nahi hai.")
        }
    }
    fun isAppForeground(): Boolean = MainActivityVisible.visible

    fun mediaKey(ctx: Context, code: Int) {
        val am = ctx.getSystemService(AudioManager::class.java) ?: return
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code)); am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    fun toggleDnd(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (!nm.isNotificationPolicyAccessGranted) {
            say("DND ke liye ek permission chahiye, list mein Karen on karo.")
            Actions.launch(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)); return
        }
        val on = nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
        nm.setInterruptionFilter(if (on) NotificationManager.INTERRUPTION_FILTER_ALL else NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        say(if (on) "Do Not Disturb band kar diya." else "Do Not Disturb on, ab koi disturb nahi karega.")
        try { RiskUi.result(if (on) "✅ DND OFF" else "✅ DND ON", RiskUndo.offer("DND") { toggleDnd(ctx) }) } catch (_: Throwable) {}   // v1.53 Undo
    }

    fun openScreen(ctx: Context, screen: String, extra: String = "") {
        Actions.launch(Intent(ctx, PowerActivity::class.java).putExtra(PowerActivity.EXTRA_SCREEN, screen).putExtra(PowerActivity.EXTRA_ARG, extra))
    }

    // ------------------------------------------------------------------ call confirmation (his ask: confirm before calling)
    fun isYes(a: String): Boolean = WaSend.isYes(a) || Regex("^(?:haan |ha |han |yes |ok )?(?:call )?(?:karo|kar do|kardo|lagao|laga do|call karo)$").matches(a.lowercase(Locale.ROOT).trim())
    fun confirmCall(who: String, whatsapp: Boolean, video: Boolean, go: () -> Unit) {
        // v1.53: RiskPolicy decides — Kam (default) calls a saved contact straight away; Normal / Har baar ask like before
        val act = RiskPolicy.Act.CALL_SAVED
        if (chainRunning || !RiskPolicy.shouldAsk(act, oldWouldAsk = Prefs.confirmCalls)) { go(); return }
        RiskAsk.ask("$who ko ${if (whatsapp) "WhatsApp ${if (video) "video " else ""}" else ""}call karun?", act, go, { say("Theek hai, call nahi kiya.") })
    }

    // ------------------------------------------------------------------ notifications feed
    fun readNotifications() {
        if (!JarvisNotifListener.enabled(app)) {
            say("Notifications padhne ke liye Notification access on karna hoga. List mein Karen on karo.")
            Actions.launch(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)); return
        }
        val list = JarvisNotifListener.recent().take(5)
        if (list.isEmpty()) { say("Koi nayi notification nahi hai, $boss."); return }
        say("${list.size} notifications: " + list.joinToString(". ") { n -> n.app + (if (n.title.isNotBlank()) ", " + n.title else "") + (if (n.text.isNotBlank()) ": " + n.text.take(80) else "") })
    }

    // ------------------------------------------------------------------ 7. screen analysis
    /** v1.37: every "screen dekh / screen par kya hai" goes through [ScreenReader] (offline text → OCR → Gemini vision, with fallbacks). */
    fun analyzeScreen(question: String) {
        val ask = ScreenReadParser.parse(question) ?: ScreenReadParser.Ask(ScreenReadParser.Kind.WHAT, question)
        ScreenReader.run(JarvisApp.ctx ?: Assistant.app, ask)
    }

    fun jpeg(b: Bitmap, maxSide: Int = 1024): ByteArray {
        val s = maxSide.toFloat() / maxOf(b.width, b.height)
        val sc = if (s < 1f) Bitmap.createScaledBitmap(b, (b.width * s).toInt(), (b.height * s).toInt(), true) else b
        return ByteArrayOutputStream().also { sc.compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
    }

    fun visionBody(question: String, jpg: ByteArray, sysOverride: String? = null, maxTokens: Int = 400): JSONObject {
        val sys = sysOverride?.let { it + (if (Prefs.callBoss) " User ko 'Boss' bolo." else "") } ?: ("Tum ${Persona.name} ho, ek Hinglish phone assistant. User ne apni phone screen ka screenshot bheja hai. Short, helpful Hinglish (Roman) mein 2-4 sentences mein jawab do, jaise dost bolta hai. " +
            (if (Prefs.callBoss) "User ko 'Boss' bolo. " else "") + "Markdown mat use karo.")
        return JSONObject()
            .put("system_instruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", sys))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray()
                .put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", Base64.encodeToString(jpg, Base64.NO_WRAP))))
                .put(JSONObject().put("text", question)))))
            .put("generationConfig", JSONObject().put("maxOutputTokens", maxTokens).put("temperature", 0.5))
    }

    /** Gemini vision through the same free-model walk EDITH uses (429 → next model). Blocking. */
    fun vision(question: String, jpg: ByteArray, sys: String? = null, maxTokens: Int = 400): String {
        val key = Prefs.apiKey
        var last: Exception = NetError(0, "failed"); var quota = false
        for (m in EdithGen.models("auto")) {
            try {
                val r = Net.postJson("https://generativelanguage.googleapis.com/v1beta/models/$m:generateContent", visionBody(question, jpg, sys, maxTokens), mapOf("x-goog-api-key" to key), 60_000)
                val parts = JSONObject(r).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
                val t = (0 until parts.length()).joinToString("") { parts.getJSONObject(it).optString("text") }.trim()
                if (t.isNotBlank()) return t
            } catch (e: NetError) { last = e; if (e.code == 401 || e.code == 403) throw e; if (e.code == 429) quota = true } catch (e: Exception) { last = e }
        }
        if (quota) throw NetError(429, "quota")
        throw last
    }

    // ------------------------------------------------------------------ wallpaper
    fun wallpaper(ctx: Context, source: String, which: Int = WallpaperManager.FLAG_SYSTEM, done: ((Boolean, String) -> Unit)? = null) {
        say(if (source == "gradient") "Naya HUD wallpaper bana raha hoon." else "Naya wallpaper la raha hoon.")
        thread(name = "wallpaper") {
            val r = try {
                val dm = ctx.resources.displayMetrics
                val w = dm.widthPixels.coerceIn(720, 1440); val h = dm.heightPixels.coerceIn(1280, 3200)
                // v1.31: no more random picsum stock photo — "random" = a fresh AI wallpaper on the wallpaper screen (his words decide the picture)
                if (source != "gradient") { main.post { try { ctx.startActivity(Intent(ctx, WallpaperActivity::class.java).putExtra(WallpaperActivity.EXTRA_PROMPT, "wallpaper badlo").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {} }
                    return@thread }
                val bmp = gradientWallpaper(w, h, System.currentTimeMillis())
                WallpaperManager.getInstance(ctx).setBitmap(bmp, null, true, which)
                true to "Wallpaper badal diya, $boss. Pasand na aaye to bolo 'wallpaper badlo'."
            } catch (e: Exception) { false to (if (source == "gradient") "Wallpaper set nahi ho paya." else "Internet se photo nahi aayi, HUD wallpaper try karo.") }
            main.post { done?.invoke(r.first, r.second); say(r.second) }
        }
    }

    /** Offline wallpaper: persona colours + random hue, soft glow and HUD rings. */
    fun gradientWallpaper(w: Int, h: Int, seed: Long): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val rnd = java.util.Random(seed)
        val hsv = floatArrayOf(rnd.nextFloat() * 360f, 0.85f, 0.55f)
        val c1 = Color.HSVToColor(hsv); hsv[0] = (hsv[0] + 40f + rnd.nextFloat() * 60f) % 360f; hsv[2] = 0.18f
        val c2 = Color.HSVToColor(hsv)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), intArrayOf(Color.rgb(3, 6, 14), c2, Color.rgb(2, 4, 10)), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        val cx = w * (0.3f + rnd.nextFloat() * 0.4f); val cy = h * (0.35f + rnd.nextFloat() * 0.3f)
        p.shader = RadialGradient(cx, cy, w * 0.9f, intArrayOf(Color.argb(150, Color.red(c1), Color.green(c1), Color.blue(c1)), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
        for (k in 0 until 7) {
            val rr = w * (0.12f + k * 0.07f)
            p.color = Color.argb(60 + rnd.nextInt(80), Color.red(c1), Color.green(c1), Color.blue(c1)); p.strokeWidth = w * (0.002f + rnd.nextFloat() * 0.006f)
            val st = rnd.nextFloat() * 360f
            c.drawArc(cx - rr, cy - rr, cx + rr, cy + rr, st, 60f + rnd.nextFloat() * 200f, false, p)
        }
        return b
    }

    // ------------------------------------------------------------------ 8. health reminders
    fun reminderText(kind: String): String = when (kind) {
        "water" -> "Boss, paani peene ka time. Ek glass paani pi lo 💧"
        "eyes" -> "Eye break! 20 second ke liye 20 feet door dekho, aankhon ko aaram do 👀"
        "posture" -> "Posture check! Kamar seedhi, kandhe relax, gardan upar 🧘"
        else -> Prefs.remindCustom.ifBlank { "Reminder!" }
    }.let { if (Prefs.callBoss) it else it.replace("Boss, ", "") }
    fun minutesFor(kind: String) = when (kind) { "water" -> Prefs.remindWater; "eyes" -> Prefs.remindEyes; "posture" -> Prefs.remindPosture; else -> Prefs.remindCustomMin }
    fun setMinutes(kind: String, m: Int) { when (kind) { "water" -> Prefs.remindWater = m; "eyes" -> Prefs.remindEyes = m; "posture" -> Prefs.remindPosture = m; else -> Prefs.remindCustomMin = m } }

    fun scheduleReminders(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        for ((i, kind) in listOf("water", "eyes", "posture", "custom").withIndex()) {
            val pi = PendingIntent.getBroadcast(ctx, 700 + i, Intent(ctx, ReminderReceiver::class.java).putExtra("kind", kind), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            am.cancel(pi)
            val m = minutesFor(kind)
            if (m > 0) am.setInexactRepeating(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + m * 60_000L, m * 60_000L, pi)
        }
    }
    fun inQuietHours(hour: Int, start: Int = Prefs.quietStart, end: Int = Prefs.quietEnd): Boolean =
        if (start == end) false else if (start < end) hour in start until end else hour >= start || hour < end

    fun postReminder(ctx: Context, kind: String) {
        Prefs.init(ctx)
        if (inQuietHours(Calendar.getInstance().get(Calendar.HOUR_OF_DAY))) return
        val text = reminderText(kind)
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel("jarvis_health", "Health reminders", NotificationManager.IMPORTANCE_DEFAULT))
        val pi = PendingIntent.getActivity(ctx, 710, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        val n = android.app.Notification.Builder(ctx, "jarvis_health").setSmallIcon(R.drawable.ic_stat_jarvis).setContentTitle("Karen reminder")
            .setContentText(text).setStyle(android.app.Notification.BigTextStyle().bigText(text)).setContentIntent(pi).setAutoCancel(true).build()
        try { nm.notify(720 + kind.hashCode() % 20, n) } catch (_: SecurityException) {}
        if (Prefs.remindSpeak && JarvisService.running) main.post { try { Assistant.say(text) } catch (_: Exception) {} }
    }

    // ------------------------------------------------------------------ files
    data class FileItem(val file: File, val modified: Long, val size: Long)
    fun allFilesAccess(): Boolean = Build.VERSION.SDK_INT < 30 || try { Environment.isExternalStorageManager() } catch (_: Exception) { false }
    fun roots(): List<File> {
        val ext = Environment.getExternalStorageDirectory()
        return listOf(Environment.DIRECTORY_DOWNLOADS, Environment.DIRECTORY_DOCUMENTS, Environment.DIRECTORY_DCIM, Environment.DIRECTORY_PICTURES, Environment.DIRECTORY_MOVIES, Environment.DIRECTORY_MUSIC)
            .map { File(ext, it) }
    }
    fun recentDownloads(limit: Int = 40): List<FileItem> = listFiles(listOf(File(Environment.getExternalStorageDirectory(), Environment.DIRECTORY_DOWNLOADS)), "", limit)
    fun search(q: String, limit: Int = 60): List<FileItem> = listFiles(roots(), q, limit)
    fun listFiles(dirs: List<File>, q: String, limit: Int): List<FileItem> {
        val out = ArrayList<FileItem>()
        val words = AppLockCore.norm(q).split(" ").filter { it.isNotBlank() && it !in setOf("file", "files", "wali", "wala", "ki", "ka", "ko", "dhundo", "kholo") }
        val ext = mapOf("pdf" to listOf("pdf"), "photo" to listOf("jpg", "jpeg", "png", "webp"), "video" to listOf("mp4", "mkv", "mov"), "apk" to listOf("apk"), "song" to listOf("mp3", "m4a"))
        fun visit(d: File, depth: Int) {
            if (depth > 4 || out.size > 2000) return
            val list = try { d.listFiles() } catch (_: Exception) { null } ?: return
            for (f in list) {
                if (f.name.startsWith(".")) continue
                if (f.isDirectory) visit(f, depth + 1)
                else {
                    val n = f.name.lowercase(Locale.ROOT)
                    val ok = words.all { w -> n.contains(w) || ext[w]?.any { e -> n.endsWith(".$e") } == true }
                    if (ok) out.add(FileItem(f, f.lastModified(), f.length()))
                }
            }
        }
        dirs.forEach { visit(it, 0) }
        return out.sortedByDescending { it.modified }.take(limit)
    }
    /** Private exports (filesDir/autoedit) go through the same read-only provider. */
    fun fileUriPrivate(f: File): Uri = fileUri(f)
    fun fileUri(f: File): Uri = Uri.parse("content://${AnyFileProvider.AUTHORITY}/" + Uri.encode(f.absolutePath))
    fun mime(name: String): String = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase(Locale.ROOT)) ?: "*/*"
    fun openFile(ctx: Context, f: File): Boolean = Actions.launch(Intent(Intent.ACTION_VIEW).setDataAndType(fileUri(f), mime(f.name)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    fun shareFile(ctx: Context, f: File) {
        val i = Intent(Intent.ACTION_SEND).setType(mime(f.name)).putExtra(Intent.EXTRA_STREAM, fileUri(f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        Actions.launch(Intent.createChooser(i, f.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
    fun size(b: Long): String = when { b > 1L shl 30 -> "%.1f GB".format(b / 1073741824.0); b > 1L shl 20 -> "%.1f MB".format(b / 1048576.0); b > 1024 -> "${b / 1024} KB"; else -> "$b B" }

    // ------------------------------------------------------------------ extra voice commands
    fun execute(c: Cmd.Power) {
        val ctx = app
        when (c.op) {
            "dashboard" -> { openScreen(ctx, PowerActivity.S_DASH); say("Ye raha live dashboard, $boss.") }
            "power" -> { openScreen(ctx, PowerActivity.S_HUB); say("Karen Power Pack.") }
            "screen_ai", "screen_read" -> analyzeScreen(c.arg.ifBlank { "Screen pe kya hai, short mein batao." })
            "wallpaper" -> wallpaper(ctx, c.arg.ifBlank { "random" })
            "read_notifs" -> readNotifications()
            "dnd" -> toggleDnd(ctx)
            "music" -> mediaKey(ctx, when (c.arg) { "next" -> KeyEvent.KEYCODE_MEDIA_NEXT; "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS; "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE; "play" -> KeyEvent.KEYCODE_MEDIA_PLAY; else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE }).also {
                if (c.arg == "pause" || c.arg == "play") Assistant.addLog("Karen", if (c.arg == "pause") "⏸️ Pause kiya." else "▶️ Play kiya.")
                Assistant.resumeWake() }
            "ringer" -> PhoneToggles.ringer(ctx, c.arg)
            "sms" -> PhoneToggles.sms(ctx, c.arg.substringBefore("\t"), c.arg.substringAfter("\t", ""))
            "camera" -> PhoneToggles.camera(ctx, c.arg == "selfie")
            "rotate" -> PhoneToggles.rotate(ctx, c.arg != "off")
            "battery_saver" -> PhoneToggles.batterySaver(ctx, c.arg != "off")
            "lock_unschedule" -> PhoneToggles.unscheduleLock(ctx, c.arg)
            "files" -> {
                if (c.arg == "latest") {
                    val f = recentDownloads(1).firstOrNull()
                    if (!allFilesAccess()) { openScreen(ctx, PowerActivity.S_FILES); say("Files ke liye 'All files access' on karna hoga.") }
                    else if (f == null) say("Downloads khaali hai.") else { say("${f.file.name} khol raha hoon."); openFile(ctx, f.file) }
                } else { openScreen(ctx, PowerActivity.S_FILES, c.arg); say(if (c.arg.isBlank()) "Ye rahe aapke files." else "\"${c.arg}\" dhund raha hoon.") }
            }
            "remind" -> {
                val kind = c.arg.substringBefore(":"); val m = c.arg.substringAfter(":", "0").toIntOrNull() ?: 0
                if (kind == "off") { listOf("water", "eyes", "posture", "custom").forEach { setMinutes(it, 0) }; scheduleReminders(ctx); say("Saare health reminders band kar diye.") }
                else { setMinutes(kind, m); scheduleReminders(ctx); say(if (m > 0) "Done, har $m minute ${when (kind) { "water" -> "paani"; "eyes" -> "eye break"; "posture" -> "posture"; else -> "" }} reminder milega." else "Reminder band kar diya.") }
            }
            "applock" -> { openScreen(ctx, PowerActivity.S_LOCK, c.arg); say("App lock settings khol di.") }
            "hud" -> {
                val st = if (c.arg == "next") HudStyles.ALL[(HudStyles.index(Prefs.hudStyle) + 1) % HudStyles.ALL.size] else HudStyles.ALL.firstOrNull { AppLockCore.norm(it.name).contains(c.arg) || it.id == c.arg } ?: HudStyles.ALL[(HudStyles.index(Prefs.hudStyle) + 1) % HudStyles.ALL.size]
                Prefs.hudStyle = st.id; say("HUD style: ${st.name}.")
            }
            "char" -> {
                val on = c.arg != "off"
                Prefs.characterMode = on; if (on) { Prefs.faceMode = true; Assistant.faceModeListener?.invoke(true) }
                faceRefresh?.invoke()
                say(if (on) "Character mode on. Ab main poori dikhungi!".let { if (Persona.isFemale) it else "Character mode on. Ab main poora dikhunga!" } else "Character mode band, chehra wapas.")
            }
            "videos" -> { openScreen(ctx, PowerActivity.S_VIDEOS); say("Ye rahi aapki saari edited videos, $boss.") }
            "gestures" -> { openScreen(ctx, PowerActivity.S_GEST); say("Clap aur shake ke actions yahan set karo.") }
            "voices" -> { openScreen(ctx, PowerActivity.S_VOICES, c.arg); say(if (c.arg in GeminiVoiceCore.PERSONAS) "${GeminiVoiceCore.label(c.arg)} ki awaazein — ▶ dabake suno, Chuno se lagao." else "Ye rahi saari awaazein.") }
            else -> if (!PhoneV08.run(c)) Assistant.resumeWake()   // v0.8.0 phone_* actions
        }
    }
    /** MainActivity sets this so voice "character mode on" swaps the view live. */
    var faceRefresh: (() -> Unit)? = null
}

/** Tracks whether the chat/home screen is on top (gesture "wake" → listen there, else the bottom face). */
object MainActivityVisible { @Volatile var visible = false }

/** v1.14 voice commands for the Power Pack (precise phrases only, so old commands keep working). */
object PowerParser {
    private fun r(s: String) = Regex(s)
    fun parse(t0: String): Cmd? {
        val t = t0.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
            .replace(Regex("^(?:(?:hey|ok|okay|jarvis|friday|edith|please|zara)\\s+)+"), "")
        if (t.isBlank()) return null
        PhoneV08.parse(t)?.let { return it }   // v0.8.0 phone actions first (flash blink, navigate, next event, settings pages)
        fun m(re: String) = Regex(re).containsMatchIn(t)
        return when {
            m("\\bpower pack\\b") -> Cmd.Power("power")
            m("\\b(?:meri|mere|my|edited|edit ki hui|saari|sari) (?:videos?|vdo)\\b") && m("\\b(?:dikhao|kholo|kahan|kaha|open|dekho|list)\\b") -> Cmd.Power("videos")
            m("\\bdashboard\\b") || m("\\bphone ki (?:health|condition|halat|status)\\b") || m("\\b(?:ram|storage|rom) (?:kitni|kitna|kitne|check|dikhao)\\b") -> Cmd.Power("dashboard")
            m("\\bscreen\\b") && m("\\b(?:dekh|dekho|dekhke|dekhkar|analy[sz]e|analysis|samjha|samjhao|explain|kya dikh)") -> Cmd.Power("screen_ai", t0.trim())
            m("\\b(?:ye|is) (?:screen|page) (?:pe|par) kya\\b") -> Cmd.Power("screen_ai", t0.trim())
            m("\\bwallpaper\\b") && m("\\b(?:badlo|badal|change|lagao|laga|set|naya|nayi|new|do|de)\\b") -> Cmd.Power("wallpaper", if (m("\\b(?:hud|gradient|offline|jarvis)\\b")) "gradient" else "random")
            m("\\bnotification[s]? (?:padho|padh|sunao|batao|read)") || m("\\b(?:padho|sunao) notification") -> Cmd.Power("read_notifs")
            // v2.3.1 (V162 floor): bare "phone silent karo" = Do Not Disturb (the brief's spec); ringer words still mean ringer
            r("^phone (?:silent|saylent|sailent)(?: (?:karo|kar do|kardo|kar de|kijiye))?$").matches(t) -> Cmd.Power("dnd")
            // v1.61.3 (audit row 16): phone silent / vibrate / normal ringer (the DND-access grant flow is the same one DND uses)
            t.split(" ").size <= 7 && m("\\b(?:silent|saylent|sailent|vibrate|vibration|vibrat|vibreshan|ringer|ring mode|ringtone mode)\\b") && !m("\\b(?:video|reel|clip|editing|music|gaana|gana|song)\\b") ->
                Cmd.Power("ringer", when {
                    m("\\b(?:vibrate|vibration|vibrat|vibreshan)\\b") && !m("\\b(?:band|off|hatao|bandh)\\b") -> "vibrate"
                    m("\\b(?:normal|general|ring wala)\\b") || m("\\b(?:band|off|hatao|bandh|unsilent|hata do)\\b") -> "normal"
                    m("\\bsilent|saylent|sailent\\b") -> "silent"
                    else -> "normal" })
            m("\\b(?:dnd|do not disturb)\\b") -> Cmd.Power("dnd")
            // v1.61.3 (audit row 44): bare "pause karo" / "play karo" / "resume" = the phone's media keys
            r("^(?:pause|resume|unpause|play|playback)(?: (?:karo|kar do|kardo|kar de|kijiye|it|music|gaana|song|video))?$").matches(t) -> Cmd.Power("music", if (t.startsWith("pause")) "pause" else "play")
            r("^(?:video|music|gaana|gana|song) (?:pause|resume|play)(?: karo| kar do)?$").matches(t) -> Cmd.Power("music", if (m("pause")) "pause" else "play")
            // v1.61.3 (audit row 58): selfie / photo = the phone's camera (he presses the shutter)
            m("\\b(?:selfie|selfi|selfy|selfee)\\b") && !m("\\b(?:banao|bana|generate|edit|bhejo|dikhao|wallpaper)\\b") -> Cmd.Power("camera", "selfie")
            m("\\b(?:photo|foto|pic|picture|tasveer|tasvir)\\b") && m("\\b(?:khincho|kheencho|khicho|khich|khinch|khichlo|click karo|click kar do|le lo|lelo|lo|lena|kheech|kheecho|kheench)\\b") && !m("\\b(?:banao|bana|generate|edit|bhejo|dikhao|screen|is|isme|ismein|kya|ai)\\b") -> Cmd.Power("camera", "photo")
            // v1.61.3 (audit row 59): auto-rotate / battery saver (Android lets an app open these, not always flip them — the line says which)
            m("\\b(?:auto ?rotate|auto ?rotation|rotation|screen rotate|rotate)\\b") && t.split(" ").size <= 7 && !m("\\b(?:video|photo|image|clip|reel|pic|isko|ise|model|3d)\\b") -> Cmd.Power("rotate", if (m("\\b(?:off|band|bandh|hatao|lock)\\b")) "off" else "on")
            m("\\b(?:battery saver|power saver|power saving|battery saving|battery save|low power mode|battery bachao)\\b") && t.split(" ").size <= 7 -> Cmd.Power("battery_saver", if (m("\\b(?:off|band|bandh|hatao)\\b")) "off" else "on")
            // v1.61.3 (audit row 55): REMOVE a lock schedule ("instagram lock schedule hatao", "lock schedule band karo", "instagram ka lock hatao")
            m("\\block\\b") && m("\\b(?:hatao|hata do|hatado|band karo|band kar do|bandh karo|remove|cancel|delete|mitao|khatam|off)\\b") && (m("\\bschedule\\b") || m("\\b(?:ka|ki|se) lock\\b")) && !m("\\b(?:phone|screen|mobile|device)\\b") ->
                Cmd.Power("lock_unschedule", t.replace(Regex("\\b(?:ka|ki|ke|se|lock|schedule|schedules|sab|saare|sare|all|hatao|hata|do|dena|band|bandh|karo|kar|remove|cancel|delete|mitao|khatam|off|app|wala|wali|time|timing)\\b"), " ").replace(Regex("\\s+"), " ").trim())
            r("^(?:music|gaana|gana|song)s? (?:play|pause|roko|rok do|band karo|chalao|resume|start|stop)(?: karo| kar do)?$").matches(t) -> Cmd.Power("music", "toggle")
            r("^(?:agla|next) (?:gaana|gana|song)(?: chalao| lagao| bajao)?$").matches(t) || r("^(?:gaana|song) (?:next|agla)(?: karo)?$").matches(t) -> Cmd.Power("music", "next")
            r("^(?:pichla|previous|pehle wala) (?:gaana|gana|song)(?: chalao| lagao| bajao)?$").matches(t) -> Cmd.Power("music", "prev")
            m("\\b(?:latest|last|naya|nayi|recent) download(?:s)? (?:kholo|khol do|open)") -> Cmd.Power("files", "latest")
            m("\\b(?:downloads?|file manager|files|folder) (?:dikhao|kholo|khol do|open|dekho)\\b") || m("\\brecent downloads\\b") -> Cmd.Power("files")
            m("\\b(?:file|files|pdf|photo|video|apk|document) (?:dhundo|dhoondo|search karo|find)\\b") -> Cmd.Power("files", t.replace(Regex("\\b(?:dhundo|dhoondo|search karo|find|mera|meri|mere|wali|wala)\\b"), " ").replace(Regex("\\s+"), " ").trim())
            m("\\b(?:reminder[s]?|reminders) (?:band|off|hatao)") -> Cmd.Power("remind", "off")
            m("\\b(?:paani|pani|water)\\b") && m("\\breminder\\b") -> Cmd.Power("remind", "water:" + minutes(t, 60))
            m("\\b(?:aankh|aankhon|eye|eyes)\\b") && m("\\b(?:reminder|break)\\b") && m("\\b(?:reminder|lagao|set|har)\\b") -> Cmd.Power("remind", "eyes:" + minutes(t, 20))
            m("\\bposture\\b") && m("\\breminder\\b") -> Cmd.Power("remind", "posture:" + minutes(t, 45))
            m("\\bapp ?lock\\b") || (m("\\block (?:laga|lagao|kar do|karo)\\b") && !m("\\b(?:phone|screen|mobile|device|display)\\b")) -> Cmd.Power("applock", t.substringBefore(" lock").substringBefore(" ko").trim().takeIf { it.split(" ").size <= 3 && it != "app" } ?: "")
            m("\\bhud\\b") && m("\\b(?:badlo|change|next|style|agla)\\b") -> Cmd.Power("hud", t.substringAfter("style ", "next").trim().ifBlank { "next" })
            m("\\b(?:character|full body|cartoon)(?: mode)?\\b") && m("\\b(?:on|chalu|dikhao|lagao|start|band|off|hatao)\\b") -> Cmd.Power("char", if (m("\\b(?:band|off|hatao)\\b")) "off" else "on")
            m("\\b(?:clap|taali|shake) (?:action|setting|settings|set)") || m("\\bgesture[s]?\\b") -> Cmd.Power("gestures")
            m("\\b(?:saari|sari|all|30) (?:voices|awaaz|awaazein|awaje)\\b") || m("\\bvoice[s]? (?:list|dikhao)\\b") -> Cmd.Power("voices")
            else -> null
        }
    }
    fun minutes(t: String, def: Int): Int {
        Regex("(\\d+)\\s*(?:min|minute|minutes|mins)").find(t)?.let { return it.groupValues[1].toInt().coerceIn(15, 600) }
        Regex("(\\d+)\\s*(?:ghante|ghanta|hour|hours|hr)").find(t)?.let { return (it.groupValues[1].toInt() * 60).coerceIn(15, 600) }
        if (Regex("\\b(?:har ghante|every hour|hourly)\\b").containsMatchIn(t)) return 60
        return def
    }
}

/** Double-clap listener (only while the JARVIS service runs and Prefs.clap is on; pauses while JARVIS listens/speaks). */
object ClapListener {
    @Volatile private var running = false
    private var th: Thread? = null
    fun start(ctx: Context) {
        if (running) return
        if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        running = true
        val appCtx = ctx.applicationContext
        th = thread(name = "clap", isDaemon = true) { loop(appCtx) }
    }
    fun stop() { running = false; th = null }

    @android.annotation.SuppressLint("MissingPermission")
    private fun loop(ctx: Context) {
        val rate = 16000; val frame = 320
        val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(frame * 4)
        val det = ClapDetector(Prefs.clapSensitivity)
        val buf = ShortArray(frame)
        var rec: AudioRecord? = null
        val main = Handler(Looper.getMainLooper())
        try {
            while (running) {
                // v1.36: also quiet while the wake flow is not sleeping, while anyone talks (wake recognizer RMS / words) and 1.5 s around our own sounds
                val now = System.currentTimeMillis()
                val sleeping = try { Assistant.wakeMachine.state == WakeMachine.S.SLEEP } catch (_: Throwable) { true }
                val busy = !ClapGate.mayListen(Assistant.state, sleeping, now - Assistant.lastSpeechAt, now - Assistant.lastOwnSoundAt)
                if (busy) { det.hold(SystemClock.uptimeMillis() + ClapGate.QUIET_AFTER_SPEECH_MS) }
                if (busy) { rec?.let { try { it.stop(); it.release() } catch (_: Exception) {} }; rec = null; SystemClock.sleep(400); continue }
                if (rec == null) {
                    rec = try { AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf).takeIf { it.state == AudioRecord.STATE_INITIALIZED }?.also { it.startRecording() } } catch (_: Exception) { null }
                    if (rec == null) { SystemClock.sleep(2000); continue }
                }
                val n = rec.read(buf, 0, frame)
                if (n <= 0) { SystemClock.sleep(50); continue }
                var peak = 0; var zc = 0
                for (i in 0 until n) { val v = abs(buf[i].toInt()); if (v > peak) peak = v; if (i > 0 && (buf[i] >= 0) != (buf[i - 1] >= 0)) zc++ }
                det.sensitivity = Prefs.clapSensitivity
                if (det.feed(peak, SystemClock.uptimeMillis(), zc / n.toFloat())) {
                    main.post {
                        // v1.36: last check on the main thread — nobody spoke and JARVIS made no sound in the last 1.5 s
                        val t = System.currentTimeMillis()
                        val sl = try { Assistant.wakeMachine.state == WakeMachine.S.SLEEP } catch (_: Throwable) { true }
                        if (ClapGate.mayListen(Assistant.state, sl, t - Assistant.lastSpeechAt, t - Assistant.lastOwnSoundAt)) PowerPack.runGesture(ctx, Prefs.clapAction, Prefs.clapArg, "👏 Double clap")
                        else Assistant.addLog("SYS", "👏 Taali jaisa suna par awaaz/baat chal rahi thi — ignore kiya")
                    }
                }
            }
        } finally { rec?.let { try { it.stop(); it.release() } catch (_: Exception) {} } }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) { PowerPack.postReminder(ctx, intent.getStringExtra("kind") ?: "water") }
}

/** Notification feed for the dashboard + "notifications padho" (needs Notification access, granted by him in Settings). */
class JarvisNotifListener : NotificationListenerService() {
    override fun onListenerDisconnected() { RemoteTracker.detach(this); super.onListenerDisconnected() }
    data class N(val app: String, val pkg: String, val title: String, val text: String, val time: Long)
    companion object {
        private val items = ArrayList<N>()
        fun recent(): List<N> = synchronized(items) { items.toList() }
        fun enabled(ctx: Context): Boolean = (Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: "").contains(ctx.packageName)
        var listener: (() -> Unit)? = null
        fun add(n: N) = synchronized(items) { items.removeAll { it.pkg == n.pkg && it.title == n.title }; items.add(0, n); while (items.size > 40) items.removeAt(items.size - 1) }
    }
    private var loadingExisting = false
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName || sbn.isOngoing) return
        if ((sbn.packageName == "com.whatsapp" || sbn.packageName == "com.whatsapp.w4b") && !sbn.notification.flags.and(android.app.Notification.FLAG_GROUP_SUMMARY).equals(android.app.Notification.FLAG_GROUP_SUMMARY)) {
            val text = RemoteWhatsApp.text(sbn.notification)
            val title = sbn.notification.extras.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString().orEmpty()
            try { V146J2Wa.onPosted(sbn.packageName, title, text, sbn.postTime) } catch (_: Throwable) {}   // v1.46: WhatsApp read-out ring buffer
            if (!loadingExisting && !sbn.notification.extras.getBoolean(android.app.Notification.EXTRA_IS_GROUP_CONVERSATION, false) && sbn.postTime >= System.currentTimeMillis() - 5 * 60_000L && title.isNotBlank() && text.isNotBlank()) RemoteEngine.incoming(this, RemoteEngine.Source("whatsapp", sbn.key, RemoteWhatsApp.number(sbn.notification), RemoteWhatsApp.quickReply(sbn.notification), sbn.key), text, "wa:${sbn.key}:${sbn.postTime}:${text.hashCode()}")
            if (!loadingExisting && sbn.postTime >= System.currentTimeMillis() - 2 * 60_000L && title.isNotBlank() && text.isNotBlank()) RemoteBusy.receive(this, sbn, title, text)
        }
        val ex = sbn.notification.extras
        val title = ex.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString() ?: ""
        val text = ex.getCharSequence(android.app.Notification.EXTRA_TEXT)?.toString() ?: ""
        if (title.isBlank() && text.isBlank()) return
        val label = try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString() } catch (_: Exception) { sbn.packageName }
        add(N(label, sbn.packageName, title, text, sbn.postTime))
        Handler(Looper.getMainLooper()).post { listener?.invoke() }
    }
    override fun onListenerConnected() {
        RemoteTracker.attach(this)
        loadingExisting = true
        try { activeNotifications?.sortedBy { it.postTime }?.forEach { onNotificationPosted(it) } } catch (_: Exception) {} finally { loadingExisting = false }
    }
}

/** Read-only provider so "file kholo / share karo" can hand any file from shared storage to other apps. */
class AnyFileProvider : ContentProvider() {
    companion object { const val AUTHORITY = "com.nishant.jarvis.anyfile" }
    private fun file(uri: Uri): File? {
        val path = Uri.decode(uri.encodedPath?.removePrefix("/") ?: return null)
        val f = File(path).canonicalFile
        val ctx = context ?: return null
        val roots = listOf(Environment.getExternalStorageDirectory().canonicalPath, File(ctx.filesDir, "autoedit").canonicalPath, File(ctx.cacheDir, "autoedit").canonicalPath)
        return if (roots.any { f.path.startsWith(it + "/") } && f.isFile) f else null
    }
    override fun onCreate() = true
    override fun getType(uri: Uri): String = file(uri)?.let { PowerPack.mime(it.name) } ?: "application/octet-stream"
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? = file(uri)?.let { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
        val f = file(uri) ?: return null
        return MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply { addRow(arrayOf<Any>(f.name, f.length())) }
    }
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
