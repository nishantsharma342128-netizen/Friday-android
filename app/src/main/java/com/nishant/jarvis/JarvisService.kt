package com.nishant.jarvis

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import kotlin.math.abs

/** Foreground service (type microphone): keeps the "Jarvis" wake loop, shake trigger and floating orb alive. */
class JarvisService : Service(), SensorEventListener {

    companion object {
        const val CHANNEL = "jarvis_service"
        const val NOTIF_ID = 7
        const val ACTION_LISTEN = "com.nishant.jarvis.action.LISTEN"
        const val ACTION_STOP = "com.nishant.jarvis.action.STOP"
        const val ACTION_REFRESH = "com.nishant.jarvis.action.REFRESH"
        /** v1.45: typed from the notification ("⌨️ Likho", inline reply) — runs headless, the answer comes back in the notification. */
        const val ACTION_TYPED = "com.nishant.jarvis.action.TYPED"
        /** v1.57.2: sent by [MicTrampolineActivity] while it is on screen — (re)promote with real while-in-use mic access. */
        const val ACTION_PROMOTE = "com.nishant.jarvis.action.PROMOTE"
        /** v1.57.2: when the last start was asked for while a JARVIS screen was visible (Android decides at the start call). */
        @Volatile private var askedVisibleAt = 0L
        private fun noteAsk() { if (MicGate.appVisible()) askedVisibleAt = System.currentTimeMillis() }
        internal fun askedWhileVisible(now: Long) = MicGate.appVisible() || (askedVisibleAt > 0 && now - askedVisibleAt < 3000)

        /** v1.57.2: called ONLY from a visible JARVIS activity (the mic trampoline). Starts the service if it was not running (wake word prefs untouched). */
        fun promote(ctx: Context) {
            askedVisibleAt = System.currentTimeMillis()   // the caller is a resumed JARVIS activity
            ctx.startForegroundService(Intent(ctx, JarvisService::class.java).setAction(ACTION_PROMOTE))
        }
        @Volatile var running = false
            private set

        /**
         * Must be called while JARVIS is in the foreground (Android 14+ rule for microphone services). v1.5: also tried
         * from the background (default-assistant / accessibility bind after boot or a Samsung kill); when Android
         * refuses, a one-tap "Start JARVIS" notification is posted instead of failing silently.
         */
        fun start(ctx: Context, fromBackground: Boolean = false): Boolean {
            if (!Assistant.hasMic()) return false
            Prefs.serviceWanted = true
            noteAsk()   // v1.57.2
            return try {
                ctx.startForegroundService(Intent(ctx, JarvisService::class.java))
                true
            } catch (e: Exception) {
                WakeWord.foregroundBlockedAt = System.currentTimeMillis()
                if (!fromBackground) Assistant.addLog("SYS", "Service start nahi hua: ${e.message?.take(80)}")
                postRestartNotification(ctx)
                false
            }
        }

        /** Tap -> MainActivity (foreground) -> service starts with mic allowed. */
        fun postRestartNotification(ctx: Context) {
            try {
                val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
                nm.createNotificationChannel(NotificationChannel("jarvis_boot", "Friday start reminder", NotificationManager.IMPORTANCE_DEFAULT))
                val pi = PendingIntent.getActivity(ctx, 5, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
                val n = Notification.Builder(ctx, "jarvis_boot")
                    .setSmallIcon(R.drawable.ic_stat_jarvis)
                    .setContentTitle("Friday wake word ruk gaya")
                    .setContentText("Tap karo, \"Friday\" wapas sunne lagegi")
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build()
                nm.notify(8, n)
            } catch (_: Exception) {}
        }

        fun stop(ctx: Context) {
            Prefs.serviceWanted = false
            ctx.stopService(Intent(ctx, JarvisService::class.java))
        }

        fun refresh(ctx: Context) {
            if (running) try { ctx.startService(Intent(ctx, JarvisService::class.java).setAction(ACTION_REFRESH)) } catch (_: Exception) {}
        }
    }

    private var sensorManager: SensorManager? = null
    private var lastShake = 0L
    // v1.57.3: the classic orb lives in [FloatingOrb] (one per process), not in this instance — a new service instance can't stack a 2nd one.

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        // v1.5: pre-warm face.html so the bottom face is on screen in well under a second after "Jarvis"/"Friday"
        Assistant.main.post(keepAwakeTick)
        // v1.45: a step that waited for "pehle phone unlock karo" continues the moment he unlocks
        try { Rx.register(this, unlock, android.content.IntentFilter(Intent.ACTION_USER_PRESENT)) } catch (_: Exception) {}
        try { HfHooks.install(this) } catch (_: Throwable) {}
        try { DeskBuddyAndroid.syncCharge(this) } catch (_: Throwable) {}   // v1.66: only when he turned "charging pe auto start" ON (default OFF)
        try { IshaEarbuds.start(this) } catch (_: Throwable) {}   // v2.1: earbud button opens ISHA
    }
    private val unlock = object : android.content.BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { try { HandsFree.onUnlocked() } catch (_: Throwable) {} } }

    /** v1.5: while a task runs and no JARVIS window is on screen, hold the screen on (time-limited). */
    private val keepAwakeTick: Runnable = object : Runnable {
        override fun run() {
            if (!running && !Assistant.serviceActive) { KeepAwake.holdScreen(this@JarvisService, false); return }
            KeepAwake.holdScreen(this@JarvisService, KeepAwake.now() && !BottomFace.showing && AssistOverlay.current == null && WakeLog.screenOn())   // v1.28: never hold/turn a dark screen
            holdCpu(Prefs.wakeWord && WakeLog.screenOffListen)
            Assistant.main.postDelayed(this, 2000)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { Prefs.serviceWanted = false; stopSelf(); return START_NOT_STICKY }
            ACTION_LISTEN -> { MicGate.onPromoted(goForeground(), askedWhileVisible(System.currentTimeMillis()), exempt = true, now = System.currentTimeMillis()); BottomFace.show(this); return START_STICKY }   // v1.57.2: a notification tap is an Android exemption → real mic
            ACTION_PROMOTE -> {   // v1.57.2 mic trampoline: JARVIS is on screen right now
                val now = System.currentTimeMillis()
                val wasRunning = running
                val ok = goForeground()
                MicGate.onPromoted(ok, askedWhileVisible(now), exempt = false, now = now)
                if (!ok) { if (!wasRunning) stopSelf(); return if (wasRunning) START_STICKY else START_NOT_STICKY }
                if (!wasRunning) { markRunning(); applySettings(); Assistant.wakeUpLoop() }
                return START_STICKY
            }
            ACTION_TYPED -> { goForeground(); val t = android.app.RemoteInput.getResultsFromIntent(intent)?.getCharSequence(HfNotif.KEY_TEXT)?.toString()?.trim()
                if (!t.isNullOrBlank()) HfNotif.typed(this, t); (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIF_ID, buildNotification()); return START_STICKY }
            HfWidget.ACTION_TEXT -> { goForeground(); intent.getStringExtra("text")?.let { HfNotif.typed(this, it) }; return START_STICKY }
        }
        val fgOk = goForeground()
        MicGate.onPromoted(fgOk, askedWhileVisible(System.currentTimeMillis()), exempt = false, now = System.currentTimeMillis())   // v1.57.2: background start = mic without sound
        if (!fgOk) {
            // e.g. a START_STICKY restart after One UI killed us: Android 14+ won't give a background restart the mic
            WakeWord.foregroundBlockedAt = System.currentTimeMillis()
            postRestartNotification(this)
            stopSelf(); return START_NOT_STICKY
        }
        markRunning()
        applySettings()
        if (intent?.action != ACTION_REFRESH) Assistant.wakeUpLoop()
        return START_STICKY
    }

    private fun markRunning() { running = true; Assistant.serviceActive = true }

    private fun goForeground(): Boolean {
        return try {
            val n = buildNotification()
            if (Build.VERSION.SDK_INT >= 30) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else startForeground(NOTIF_ID, n)
            true
        } catch (e: Exception) {
            // ForegroundServiceStartNotAllowedException / SecurityException (mic not allowed from background)
            Assistant.addLog("SYS", "Background service blocked: app khol ke wake word on karo.")
            false
        }
    }

    private fun applySettings() {
        // shake
        val sm = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        sensorManager = sm
        sm.unregisterListener(this)
        if (Prefs.shake) sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
        // wake loop
        if (!Prefs.wakeWord) Assistant.pauseWake(true) else Assistant.pauseWake(false)
        // v1.14: double-clap listener
        if (Prefs.clap) ClapListener.start(this) else ClapListener.stop()
        // floating orb — v1.57.3: only ONE JARVIS button. When the HUD edge dot is in use, the classic bubble is not added (his 2-orb screenshot).
        val canOv = Settings.canDrawOverlays(this)
        val hudOn = BottomFace.hudOn()
        hideBubble()   // v0.9.2: the floating bubble and the HUD edge dot are retired; the orb comes only from the assistant gesture or the wake word
        // v1.34: the sleeping JARVIS dot on the screen edge (dim teal = not listening to anything but "Jarvis")
        if (!JarvisHud.expanded) JarvisHud.remove()
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIF_ID, buildNotification())
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // swiped away from recents: keep listening (the foreground service outlives the task)
        super.onTaskRemoved(rootIntent)
    }

    // v1.28: keeps the wake loop running with the screen off (CPU only — the screen stays as it is)
    private var cpu: android.os.PowerManager.WakeLock? = null
    private fun holdCpu(on: Boolean) {
        try {
            if (on) { if (cpu?.isHeld != true) cpu = (getSystemService(POWER_SERVICE) as android.os.PowerManager).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "jarvis:wake").apply { setReferenceCounted(false); acquire(30 * 60_000L) } }
            else { cpu?.let { if (it.isHeld) it.release() }; cpu = null }
        } catch (_: Exception) {}
    }

    override fun onDestroy() {
        // v1.57.3: the orb goes FIRST and every step is its own try — one throwing step can never leave an orphan orb behind
        // (the next service instance would otherwise add a second one).
        step { hideBubble() }
        step { unregisterReceiver(unlock) }
        step { holdCpu(false) }
        step { Assistant.main.removeCallbacks(keepAwakeTick) }
        step { KeepAwake.holdScreen(this, false) }
        step { BottomFace.dismiss() }
        step { JarvisHud.remove() }
        step { FaceWeb.release() }
        running = false
        Assistant.serviceActive = false
        step { MicGate.onServiceGone() }   // v1.57.2: next overlay tap promotes a fresh service
        step { Assistant.stopAllListening() }
        step { Assistant.restoreVolume() }
        step { sensorManager?.unregisterListener(this) }
        step { ClapListener.stop() }
        step { FloatingOrb.removeAll() }   // belt and braces
        super.onDestroy()
    }

    private inline fun step(f: () -> Unit) { try { f() } catch (_: Throwable) {} }

    private fun createChannel() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(CHANNEL, "Friday active", NotificationManager.IMPORTANCE_LOW)
        ch.description = "Shows while Friday listens for \"Friday\""
        ch.setShowBadge(false)
        nm.createNotificationChannel(ch)
    }

    private fun buildNotification(): Notification {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags)
        val listen = PendingIntent.getService(this, 1, Intent(this, JarvisService::class.java).setAction(ACTION_LISTEN), flags)
        val stop = PendingIntent.getService(this, 2, Intent(this, JarvisService::class.java).setAction(ACTION_STOP), flags)
        // v1.45: inline reply needs a MUTABLE PendingIntent (Android fills in the typed text)
        val typed = PendingIntent.getService(this, 3, Intent(this, JarvisService::class.java).setAction(ACTION_TYPED), PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0))
        val text = buildString {
            append(if (Prefs.wakeWord) "Bolo \"Friday\" (Hey Friday)" else "Wake word off")
            if (Prefs.shake) append(" • shake to talk")
        }
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_jarvis)
            .setContentTitle("Friday online")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setColor(HudCore.OVL_GREY)
            .addAction(Notification.Action.Builder(null, "🎙 Listen", listen).build())
            .addAction(Notification.Action.Builder(null, "⌨️ Likho", typed).addRemoteInput(android.app.RemoteInput.Builder(HfNotif.KEY_TEXT).setLabel("Friday ko likho…").build()).build())
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    // ---------------------------------------------------------------- shake
    // v1.34: a real back-and-forth shake (3 alternating peaks of gravity-free acceleration in 0.9 s), not one jolt (phone tossed on the bed)
    private val shakeDetector = ShakeDetector()
    override fun onSensorChanged(e: SensorEvent) {
        if (e.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        shakeDetector.thresholdG = (Prefs.shakeSensitivity - 1f).coerceAtLeast(1.2f)
        val now = System.currentTimeMillis()
        if (shakeDetector.onSample(e.values[0], e.values[1], e.values[2], now)) {
            lastShake = now
            // v1.14: shake runs the chosen action ("wake" only when he switched shake ON — default OFF since v1.34)
            PowerPack.runGesture(this, Prefs.shakeAction, Prefs.shakeArg, "📳 Shake")
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    // ---------------------------------------------------------------- floating orb
    @SuppressLint("ClickableViewAccessibility")
    private fun showBubble() {
        if (FloatingOrb.showing) return   // v1.57.3: process-wide — sees an orb from any earlier service instance too
        val wm = applicationContext.getSystemService(WINDOW_SERVICE) as WindowManager
        val size = (64 * resources.displayMetrics.density).toInt()
        val v = OrbView(this).apply { compact = true; contentDescription = getString(R.string.orb_desc) }
        val lp = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = resources.displayMetrics.widthPixels - size - 16
        lp.y = resources.displayMetrics.heightPixels / 3
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moved = false
        v.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> { downX = ev.rawX; downY = ev.rawY; startX = lp.x; startY = lp.y; moved = false; true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downX; val dy = ev.rawY - downY
                    if (abs(dx) > 12 || abs(dy) > 12) moved = true
                    lp.x = startX + dx.toInt(); lp.y = startY + dy.toInt()
                    try { wm.updateViewLayout(v, lp) } catch (_: Exception) {}
                    true
                }
                MotionEvent.ACTION_UP -> { if (!moved) { v.performClick(); Assistant.listenNow() }; true }
                else -> false
            }
        }
        val added = FloatingOrb.show(object : FloatingOrb.Windows {
            override fun add(v: android.view.View) = wm.addView(v, lp)
            override fun remove(v: android.view.View) = wm.removeViewImmediate(v)
        }, v)
        if (!added) Assistant.addLog("SYS", "Floating orb nahi dikha: overlay permission do.")
    }

    private fun hideBubble() = FloatingOrb.removeAll()
}
