package com.nishant.jarvis

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager

/** v1.66 ISHA Desk Buddy — Android side: settings, open/close (voice, home card), the optional charging auto-start. */
object DeskBuddyAndroid {
    private const val SP = "jarvis_deskbuddy"
    private const val CH = "deskbuddy"
    private const val NOTIF_ID = 16601
    private fun sp(ctx: Context) = ctx.getSharedPreferences(SP, Context.MODE_PRIVATE)

    fun settings(ctx: Context): DeskBuddy.Settings = sp(ctx).let { DeskBuddy.Settings(it.getBoolean("camera", false), it.getBoolean("charge_auto", false), it.getBoolean("glow", true), it.getBoolean("power_button", true)) }
    fun setGlow(ctx: Context, on: Boolean) { sp(ctx).edit().putBoolean("glow", on).apply() }
    fun setPowerButton(ctx: Context, on: Boolean) { sp(ctx).edit().putBoolean("power_button", on).apply() }

    /** The assistant gesture (power button hold / ASSIST) → ISHA Desk Buddy, awake and listening, when that setting is ON (default). */
    fun fromAssist(ctx: Context): Boolean {
        if (!DeskBuddy.assistOpensBuddy(settings(ctx))) return false
        val cur = try { Prefs.persona } catch (_: Throwable) { Persona.JARVIS }
        if (cur != DeskBuddy.PERSONA && prevPersona == null) prevPersona = cur
        try { Persona.set(DeskBuddy.PERSONA) } catch (_: Throwable) {}
        val i = intent(ctx).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            .putExtra(DeskBuddyActivity.EXTRA_QUIET, true).putExtra(DeskBuddyActivity.EXTRA_LISTEN, true)
        RouteProbe.hit("tool", "desk_buddy_assist")
        return launchOverride?.invoke(i) ?: try { ctx.startActivity(i); true } catch (_: Throwable) { false }
    }
    fun setCamera(ctx: Context, on: Boolean) { sp(ctx).edit().putBoolean("camera", on).apply() }
    fun setChargeAuto(ctx: Context, on: Boolean) { sp(ctx).edit().putBoolean("charge_auto", on).apply(); syncCharge(ctx) }

    /** The persona that was on before Desk Buddy switched to ISHA (restored on exit). */
    @Volatile var prevPersona: String? = null
    @Volatile var lastLine: String = ""
    /** Tests: the screen is not started, only recorded. */
    @Volatile var launchOverride: ((Intent) -> Boolean)? = null

    fun intent(ctx: Context): Intent = Intent(ctx, DeskBuddyActivity::class.java)

    /** "desk buddy chalu karo" / the home card: ISHA takes over (Jiska kaam wahi kare) and the eyes open. */
    fun open(ctx: Context, speak: Boolean = true): Boolean {
        val cur = try { Prefs.persona } catch (_: Throwable) { Persona.JARVIS }
        val handoff = cur != DeskBuddy.PERSONA
        if (handoff) { prevPersona = cur; try { Persona.set(DeskBuddy.PERSONA) } catch (_: Throwable) {} }
        val i = intent(ctx).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(DeskBuddyActivity.EXTRA_QUIET, speak)
        val ok = launchOverride?.invoke(i) ?: try { Actions.launch(i) } catch (_: Throwable) { false }
        lastLine = if (!ok) "Desk Buddy ki screen nahi khul paayi — Friday app khol ke home pe “👀 Friday Desk Buddy” card dabao."
            else (if (handoff) "${PersonaOwner.display(cur)} → Friday. " else "") + "Desk Buddy on 👀 Tap karo ya “Friday” bolo. Band: upar swipe ya back."
        if (speak) try { Assistant.say(lastLine) } catch (_: Throwable) {}
        return ok
    }

    /** "desk buddy band karo": the screen closes; the persona from before comes back. */
    fun close(ctx: Context, speak: Boolean = true): Boolean {
        val a = DeskBuddyActivity.current
        val was = a != null
        try { a?.finish() } catch (_: Throwable) {}
        onClosed()   // persona back now (onDestroy calls it again — a no-op by then)
        lastLine = if (was) "Desk Buddy band. Phone normal." else "Desk Buddy pehle se band hai."
        if (speak) try { Assistant.say(lastLine) } catch (_: Throwable) {}
        return was
    }

    /** Screen gone (swipe / back / voice): put the earlier persona back if ISHA is still the one on. */
    fun onClosed() {
        val p = prevPersona ?: return
        prevPersona = null
        try { if (Prefs.persona == DeskBuddy.PERSONA) Persona.set(p) } catch (_: Throwable) {}
    }

    fun handleVoice(ctx: Context, text: String): Boolean {
        if (DeskBuddyActivity.current != null && DeskBuddyTasks.isReturn(text)) { RouteProbe.hit("tool", "desk_buddy_back"); DeskBuddyRunner.returnNow(ctx); return true }
        val it = DeskBuddyVoice.parse(text) ?: return false
        when (it) {
            DeskBuddyVoice.Intent.ON -> { RouteProbe.hit("tool", "desk_buddy"); open(ctx) }
            DeskBuddyVoice.Intent.OFF -> { RouteProbe.hit("tool", "desk_buddy_off"); close(ctx) }
        }
        return true
    }

    // ------------------------------------------------------------------ optional: open on charging (OFF by default — his personal phone)
    private var chargeRx: BroadcastReceiver? = null
    fun syncCharge(ctx: Context) {
        val app = ctx.applicationContext
        val on = settings(app).chargeAutoStart
        if (on && chargeRx == null) {
            val r = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { if (i.action == Intent.ACTION_POWER_CONNECTED) onCharging(c.applicationContext) } }
            try { Rx.register(app, r, IntentFilter(Intent.ACTION_POWER_CONNECTED)); chargeRx = r } catch (_: Throwable) {}
        } else if (!on && chargeRx != null) {
            try { app.unregisterReceiver(chargeRx) } catch (_: Throwable) {}
            chargeRx = null
        }
    }
    fun watchingCharge(): Boolean = chargeRx != null

    fun onCharging(ctx: Context) {
        if (!settings(ctx).chargeAutoStart || DeskBuddyActivity.current != null) return
        val screenOn = try { ctx.getSystemService(PowerManager::class.java)?.isInteractive == true } catch (_: Throwable) { false }
        // Android blocks a background screen start unless "display over apps" is on → then a tap-to-open notification instead (never silent)
        if (screenOn && BottomFace.canOverlay(ctx)) { if (open(ctx, speak = false)) return }
        notifyCharge(ctx)
    }

    private fun notifyCharge(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CH, "Friday Desk Buddy", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "Charging pe Desk Buddy (sirf jab tum ON karo)"; setShowBadge(false) })
        val pi = PendingIntent.getActivity(ctx, NOTIF_ID, intent(ctx).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        @Suppress("DEPRECATION")
        val b = (if (Build.VERSION.SDK_INT >= 26) android.app.Notification.Builder(ctx, CH) else android.app.Notification.Builder(ctx))
            .setSmallIcon(R.mipmap.ic_launcher).setContentTitle("👀 Friday Desk Buddy").setContentText("Charging shuru — tap karke Desk Buddy kholo")
            .setAutoCancel(true).setContentIntent(pi)
        try { nm.notify(NOTIF_ID, b.build()) } catch (_: Throwable) {}
    }
}


/**
 * v1.66 Desk Buddy task runner (Android side of [DeskBuddyTasks]). Hooked in Actions.launch: while the buddy screen exists, an Intent for ANOTHER app
 * opens in pop-up bounds; CLOSE_AFTER tasks come back by themselves (signal or timeout), STAY_OPEN tasks wait for "wapas aao" / the ISHA bubble.
 * Pop-up view honouring the bounds is OEM behaviour (Samsung freeform) — untested on his phone; when it opens full screen the buddy is hidden
 * (onStop) and a small floating ISHA-eyes bubble shows instead (needs "display over apps", which JARVIS's bottom face already uses).
 */
object DeskBuddyRunner {
    @Volatile var run: DeskBuddyTasks.Run? = null
    @Volatile var lastBounds: IntArray? = null
    @Volatile var lastKind: DeskBuddyTasks.Kind? = null
    @Volatile var lastLine: String = ""
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    fun active(): Boolean = DeskBuddyActivity.current?.let { !it.isFinishing && !it.isDestroyed } == true

    /** Only launches of another app while the buddy screen exists. */
    fun wants(ctx: Context, i: Intent): Boolean {
        if (!active()) return false
        val target = i.component?.packageName ?: i.`package`
        return target != ctx.packageName && !(target == null && i.action == null && i.data == null)
    }

    fun launch(ctx: Context, i: Intent, start: (Intent, android.os.Bundle?) -> Unit): Boolean {
        var kind = DeskBuddyTasks.classify(i.action, i.dataString, i.component?.packageName ?: i.`package`)
        // a WhatsApp draft he sends himself (auto-send off / Screen Control off) is not ours to close
        if (kind == DeskBuddyTasks.Kind.WA_SEND && !(JarvisAccessibilityService.instance != null && (try { Prefs.autoSendWhatsApp } catch (_: Throwable) { false }))) kind = DeskBuddyTasks.Kind.COMPOSE
        val dm = ctx.resources.displayMetrics
        val b = DeskBuddyTasks.popupBounds(dm.widthPixels, dm.heightPixels)
        val opts = try { android.app.ActivityOptions.makeBasic().setLaunchBounds(android.graphics.Rect(b[0], b[1], b[2], b[3])).toBundle() } catch (_: Throwable) { null }
        start(i, opts)   // throws like a plain startActivity (Actions.launch reports it)
        val r = DeskBuddyTasks.Run(kind, System.currentTimeMillis())
        run = r; lastBounds = b; lastKind = kind
        if (kind.policy == DeskBuddyTasks.Policy.CLOSE_AFTER) main.postDelayed({ if (run === r && r.timedOut(System.currentTimeMillis())) back(ctx, r) }, kind.timeoutMs + 200)
        else main.postDelayed({ if (run === r) { lastLine = DeskBuddyTasks.stayLine(kind); try { Assistant.say(lastLine) } catch (_: Throwable) {} } }, 2500)
        return true
    }

    /** A completion signal from an existing action (today: WhatsApp auto-send clicked / not found). True = Desk Buddy took over the spoken result. */
    fun signal(kind: DeskBuddyTasks.Kind, ok: Boolean): Boolean {
        val r = run ?: return false
        if (r.kind != kind || !r.signal(ok)) return false
        back(Assistant.app, r)
        return true
    }

    /** "wapas aao" / bubble tap: back to the buddy from any running task (music etc. keeps playing in its app). */
    fun returnNow(ctx: Context): Boolean {
        val r = run
        if (r != null) { r.back(); run = null }
        lastLine = "Aa gayi sir 😌 Bataiye?"
        try { Assistant.say(lastLine) } catch (_: Throwable) {}
        return bringFront(ctx)
    }

    private fun back(ctx: Context, r: DeskBuddyTasks.Run) {
        if (run === r) run = null
        lastLine = DeskBuddyTasks.doneLine(r.kind, r.ok)
        bringFront(ctx)
        // she says the result, then listens again (the conversation continues)
        try { Assistant.say(lastLine) { main.postDelayed({ if (DeskBuddyActivity.current != null && Assistant.state == JState.IDLE) Assistant.listenNow(withChirp = false, origin = "manual") }, 400) } } catch (_: Throwable) {}
    }

    /** Desk Buddy to the front (the Screen Control service may start screens from the background). */
    fun bringFront(ctx: Context): Boolean {
        val i = Intent(ctx, DeskBuddyActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(DeskBuddyActivity.EXTRA_QUIET, true)
        return try { val a = JarvisAccessibilityService.instance; if (a != null) a.startActivity(i) else ctx.startActivity(i); true } catch (_: Throwable) { false }
    }
}

/** v1.66: the small floating ISHA eyes while a task's app covers the whole screen (tap = back to Desk Buddy). */
object DeskBuddyBubble {
    private var view: DeskBuddyView? = null
    val showing get() = view != null
    fun show(ctx: Context) {
        if (view != null || !BottomFace.canOverlay(ctx)) return
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as? android.view.WindowManager ?: return
        val d = ctx.resources.displayMetrics.density
        val eyes = DeskBuddy.Eyes(11L); var last = System.currentTimeMillis()
        val v = DeskBuddyView(ctx.applicationContext).apply {
            frameMs = 1000L / 20
            frameSource = { val now = System.currentTimeMillis(); val dt = now - last; last = now
                val st = try { Assistant.state } catch (_: Throwable) { JState.IDLE }
                val mood = when (st) { JState.SPEAKING -> DeskBuddy.Mood.TALKING; JState.LISTENING -> DeskBuddy.Mood.LISTENING; JState.THINKING -> DeskBuddy.Mood.THINKING; else -> DeskBuddy.Mood.NEUTRAL }
                eyes.frame(now, dt, mood, null, DeskBuddy.mouth(st, BuddyLevel.level, BuddyLevel.age(now), now), 1f) to DeskBuddyPainter.Hud() }
            contentDescription = "Friday — tap karke Desk Buddy pe wapas"
            setOnClickListener { DeskBuddyRunner.returnNow(context) }
        }
        val lp = android.view.WindowManager.LayoutParams((150 * d).toInt(), (68 * d).toInt(),
            if (android.os.Build.VERSION.SDK_INT >= 26) android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else @Suppress("DEPRECATION") android.view.WindowManager.LayoutParams.TYPE_PHONE,
            android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, android.graphics.PixelFormat.TRANSLUCENT)
            .apply { gravity = android.view.Gravity.TOP or android.view.Gravity.END; x = (8 * d).toInt(); y = (48 * d).toInt() }
        try { wm.addView(v, lp); view = v; v.start() } catch (_: Throwable) { view = null }
    }
    fun hide(ctx: Context) {
        val v = view ?: return
        view = null; v.stop()
        try { (ctx.getSystemService(Context.WINDOW_SERVICE) as? android.view.WindowManager)?.removeView(v) } catch (_: Throwable) {}
    }
}
