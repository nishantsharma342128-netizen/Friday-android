package com.nishant.jarvis

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import java.util.TimeZone
import java.util.concurrent.Executors

/**
 * v1.66 ISHA Desk Buddy screen. Opt-in only (voice / home card / optional charging toggle), swipe up or back = exit.
 * Screen stays on ONLY while this is open; dims after a minute alone; sleeps after 2 min. Camera (face follow) only when he turned it on,
 * only while this screen is resumed, never under 20 % battery.
 */
class DeskBuddyActivity : Activity(), LifecycleOwner {
    companion object {
        @Volatile var current: DeskBuddyActivity? = null
        const val REQ_CAM = 16602
        /** Opened by voice: the "Desk Buddy on" line was already spoken — no extra greeting. */
        const val EXTRA_QUIET = "quiet"
        /** Opened from the assistant gesture (power button hold): start listening straight away. */
        const val EXTRA_LISTEN = "listen"
    }
    private val registry = LifecycleRegistry(this)
    override fun getLifecycle(): Lifecycle = registry
    private val main = Handler(Looper.getMainLooper())
    lateinit var view: DeskBuddyView
    val brain = DeskBuddy.Brain(System.currentTimeMillis())
    private val eyes = DeskBuddy.Eyes(System.nanoTime())
    private var lastFrame = System.currentTimeMillis()
    @Volatile private var face: Pair<Float, Float>? = null
    @Volatile private var faceAt = 0L
    private var settings = DeskBuddy.Settings()
    var power = DeskBuddy.Power(DeskBuddy.FPS, false, false, null); private set
    private var battery = 100; private var charging = false
    private var info = ""
    private var weather: String? = null
    private var weatherAt = 0L
    private var cameraOn = false
    // v1.66 landscape (his 2:51 PM "agar phone landscape bhi hai to bhi ye sahi chale"): normal + reverse landscape (sensorLandscape — the
    // sensor is used even with auto-rotate off), no restart on rotate (configChanges, so the voice session and the eyes keep going), and the
    // camera analysis follows the display rotation (a 90° ↔ 270° flip sends no configuration change, so a DisplayListener carries it).
    @Volatile var analysisRotation = android.view.Surface.ROTATION_90; private set
    @Volatile var rotationSyncs = 0; private set
    private var analysis: androidx.camera.core.ImageAnalysis? = null
    fun displayRotation(): Int {
        if (Build.VERSION.SDK_INT >= 30) try { this.display?.rotation?.let { return it } } catch (_: Throwable) {}
        return try { @Suppress("DEPRECATION") windowManager.defaultDisplay.rotation } catch (_: Throwable) { android.view.Surface.ROTATION_90 }
    }
    fun syncRotation() {
        analysisRotation = displayRotation(); rotationSyncs++
        try { analysis?.targetRotation = analysisRotation } catch (_: Throwable) {}
        if (::view.isInitialized) { view.requestLayout(); view.invalidate() }
    }
    private val displayL = object : android.hardware.display.DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) {}
        override fun onDisplayRemoved(id: Int) {}
        override fun onDisplayChanged(id: Int) { if (displayRotation() != analysisRotation) syncRotation() }
    }
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) { super.onConfigurationChanged(newConfig); syncRotation() }
    private var provider: androidx.camera.lifecycle.ProcessCameraProvider? = null
    private var detector: com.google.mlkit.vision.face.FaceDetector? = null
    private val analysisExec = Executors.newSingleThreadExecutor()
    @Volatile private var lastDetect = 0L
    private var appliedBrightness = -2f
    private val glowFader = IshaGlow.Fader()
    private val rnd = java.util.Random()
    private var lastGreet: String? = null
    private var lastGreetAt = 0L
    private var teaseAlt = false
    /** Her reply's mood → the eyes (tease → wink / smirk, praise → happy). */
    private val logL: (LogEntry) -> Unit = { e ->
        if (e.who == "Friday" && registry.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            val m = DeskBuddyPersona.replyMood(e.text, teaseAlt)
            if (m == DeskBuddy.Mood.WINK || m == DeskBuddy.Mood.SMIRK) teaseAlt = !teaseAlt
            brain.react(m, System.currentTimeMillis(), (2500L + e.text.length * 55L).coerceAtMost(9000L))
        }
    }

    private val batteryRx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { readBattery(i); applyPower() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = this
        try { Assistant.init(applicationContext) } catch (_: Throwable) {}
        if (try { Prefs.persona } catch (_: Throwable) { "" } != DeskBuddy.PERSONA) {   // opened from a notification: ISHA takes over here too
            if (DeskBuddyAndroid.prevPersona == null) DeskBuddyAndroid.prevPersona = try { Prefs.persona } catch (_: Throwable) { null }
            try { Persona.set(DeskBuddy.PERSONA) } catch (_: Throwable) {}
        }
        // landscape cutout sits on a short edge: draw under it so the eyes stay centred on the whole glass and the glow reaches every corner
        if (Build.VERSION.SDK_INT >= 28) try { window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES } } catch (_: Throwable) {}
        view = DeskBuddyView(this)
        view.contentDescription = "Friday Desk Buddy — tap: baat, double tap: mood, upar swipe: band"
        view.frameSource = { nextFrame() }
        setContentView(view)
        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean { act(DeskBuddy.Gesture.TAP); return true }
            override fun onDoubleTap(e: MotionEvent): Boolean { act(DeskBuddy.Gesture.DOUBLE_TAP); return true }
            override fun onLongPress(e: MotionEvent) { act(DeskBuddy.Gesture.LONG_PRESS) }
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                val s = e1 ?: return false
                val g = DeskBuddy.fling(e2.x - s.x, e2.y - s.y, vy, view.height)
                if (g == DeskBuddy.Gesture.SWIPE_UP) { act(g); return true }
                return false
            }
        })
        view.setOnTouchListener { _, ev -> gd.onTouchEvent(ev) }
        try { Assistant.onLog(logL) } catch (_: Throwable) {}
        try { NotificationGuard.cancelCharge(this) } catch (_: Throwable) {}
        registry.currentState = Lifecycle.State.CREATED
    }

    /** One gesture → one action (pure map in DeskBuddy.action). */
    fun act(g: DeskBuddy.Gesture) {
        val now = System.currentTimeMillis()
        when (DeskBuddy.action(g)) {
            DeskBuddy.Action.TALK -> { val woke = brain.poke(now, DeskBuddy.Poke.TAP); if (!(woke && greet(thenListen = true))) talk() }
            DeskBuddy.Action.CYCLE_MOOD -> brain.cycleMood(now)
            DeskBuddy.Action.EXIT -> finish()
            DeskBuddy.Action.SETTINGS -> { brain.poke(now, DeskBuddy.Poke.TAP); showSettings() }
            DeskBuddy.Action.NOTHING -> {}
        }
    }

    /** A cheeky hello when he wakes her (at most one a minute; never over a live voice turn). Returns true when she spoke. */
    fun greet(thenListen: Boolean): Boolean {
        val now = System.currentTimeMillis()
        val st = try { Assistant.state } catch (_: Throwable) { JState.IDLE }
        if (!DeskBuddyPersona.mayGreet(now, lastGreetAt) || st == JState.SPEAKING || st == JState.LISTENING || st == JState.THINKING) return false
        val g = DeskBuddyPersona.greeting(rnd, lastGreet); lastGreet = g; lastGreetAt = now
        lastGreeting = g
        brain.react(DeskBuddyPersona.replyMood(g) ?: DeskBuddy.Mood.HAPPY, now, 3500L)
        try { if (thenListen) Assistant.say(g) { main.postDelayed({ talk() }, 300) } else Assistant.say(g) } catch (_: Throwable) { return false }
        return true
    }
    @Volatile var lastGreeting: String? = null; private set
    private val camWatch = DeskBuddyPersona.CamWatch()
    private var lastCamLine: String? = null
    /** Camera-aware tease / came-back line (face follow ON only; never over a live voice turn). */
    fun camLine(ev: DeskBuddyPersona.Cam?) {
        if (ev == null || brain.asleep) return
        val st = try { Assistant.state } catch (_: Throwable) { JState.IDLE }
        if (st == JState.SPEAKING || st == JState.LISTENING || st == JState.THINKING) return
        val l = DeskBuddyPersona.pick(if (ev == DeskBuddyPersona.Cam.LOOK_AWAY) DeskBuddyPersona.LOOK_AWAY else DeskBuddyPersona.CAME_BACK, rnd, lastCamLine)
        lastCamLine = l; lastGreetAt = System.currentTimeMillis()
        brain.react(if (ev == DeskBuddyPersona.Cam.LOOK_AWAY) DeskBuddy.Mood.SMIRK else DeskBuddy.Mood.HAPPY, lastGreetAt, 3500L)
        try { Assistant.say(l) } catch (_: Throwable) {}
    }

    private fun talk() {
        try { if (Prefs.persona != DeskBuddy.PERSONA) Persona.set(DeskBuddy.PERSONA) } catch (_: Throwable) {}
        try { Assistant.listenNow(withChirp = true, origin = "manual") } catch (t: Throwable) { toast("Mic nahi khula: ${t.message ?: t.javaClass.simpleName}") }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { finish() }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_LISTEN, false)) { brain.poke(System.currentTimeMillis(), DeskBuddy.Poke.TAP); main.postDelayed({ talk() }, 350) }
    }

    override fun onResume() {
        super.onResume()
        current = this
        registry.currentState = Lifecycle.State.RESUMED
        DeskBuddyGate.open = true
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        immersive()
        settings = DeskBuddyAndroid.settings(this)
        syncRotation()
        try { (getSystemService(Context.DISPLAY_SERVICE) as? android.hardware.display.DisplayManager)?.registerDisplayListener(displayL, main) } catch (_: Throwable) {}
        readBattery(try { Rx.register(applicationContext, null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) } catch (_: Throwable) { null })
        try { Rx.register(this, batteryRx, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) } catch (_: Throwable) {}
        brain.poke(System.currentTimeMillis(), DeskBuddy.Poke.TAP)
        applyPower()
        refreshInfo()
        view.start()
        if (firstResume) { firstResume = false
            if (intent?.getBooleanExtra(EXTRA_LISTEN, false) == true) main.postDelayed({ talk() }, 350)   // power button hold: ISHA awake and listening
            else if (intent?.getBooleanExtra(EXTRA_QUIET, false) != true) greet(thenListen = false) }
    }
    private var firstResume = true

    override fun onStart() {
        super.onStart()
        try { DeskBuddyBubble.hide(this) } catch (_: Throwable) {}
    }

    override fun onStop() {
        super.onStop()
        // a task's app covers the whole screen (pop-up view not honoured) → the small ISHA bubble keeps her there
        if (DeskBuddyRunner.run != null && !isFinishing) try { DeskBuddyBubble.show(this) } catch (_: Throwable) {}
    }

    override fun onPause() {
        super.onPause()
        registry.currentState = Lifecycle.State.STARTED
        DeskBuddyGate.open = false
        view.stop()
        stopCamera()   // camera only while this screen is in front
        try { (getSystemService(Context.DISPLAY_SERVICE) as? android.hardware.display.DisplayManager)?.unregisterDisplayListener(displayL) } catch (_: Throwable) {}
        try { unregisterReceiver(batteryRx) } catch (_: Throwable) {}
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        main.removeCallbacksAndMessages(null)
    }

    override fun onDestroy() {
        registry.currentState = Lifecycle.State.DESTROYED
        if (current === this) current = null
        DeskBuddyGate.open = false
        try { detector?.close() } catch (_: Throwable) {}
        try { Assistant.offLog(logL) } catch (_: Throwable) {}
        analysisExec.shutdown()
        DeskBuddyAndroid.onClosed()
        try { DeskBuddyBubble.hide(this) } catch (_: Throwable) {}
        if (isFinishing) DeskBuddyRunner.run = null
        super.onDestroy()
    }

    private fun immersive() {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                window.insetsController?.let { it.hide(WindowInsets.Type.systemBars()); it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE }
            } else @Suppress("DEPRECATION") { window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY }
        } catch (_: Throwable) {}
    }

    private fun readBattery(i: Intent?) {
        if (i == null) return
        val lvl = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (lvl >= 0 && scale > 0) battery = lvl * 100 / scale
        val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
    }
    /** Tests: feed a battery state directly. */
    fun setBattery(pct: Int, isCharging: Boolean) { battery = pct; charging = isCharging; applyPower() }

    fun camGranted(): Boolean = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    fun cameraActive(): Boolean = cameraOn

    fun applyPower() {
        power = DeskBuddy.power(settings, battery, charging, camGranted())
        view.frameMs = DeskBuddy.frameMs(power, brain.asleep)
        if (power.camera && registry.currentState.isAtLeast(Lifecycle.State.RESUMED)) startCamera() else stopCamera()
    }

    // ------------------------------------------------------------------ frames
    private fun nextFrame(): Pair<DeskBuddy.Frame, DeskBuddyPainter.Hud> {
        val now = System.currentTimeMillis()
        val dt = now - lastFrame; lastFrame = now
        val st = try { Assistant.state } catch (_: Throwable) { JState.IDLE }
        val wasAsleep = brain.asleep
        val mood = brain.tick(now, st)
        if (wasAsleep != brain.asleep) view.frameMs = DeskBuddy.frameMs(power, brain.asleep)
        val f = if (now - faceAt < 1500) face else null
        val mouth = DeskBuddy.mouth(st, BuddyLevel.level, BuddyLevel.age(now), now)
        val listen = if (st == JState.LISTENING) ((try { Assistant.rms } catch (_: Throwable) { 0f }) / 10f).coerceIn(0f, 1f) else 0f
        val frame = eyes.frame(now, dt, mood, f, mouth, brain.dim(now), listen)
        val wb = brain.windowBrightness(now)
        if (wb != appliedBrightness) { appliedBrightness = wb; try { window.attributes = window.attributes.apply { screenBrightness = wb } } catch (_: Throwable) {} }
        if (now - weatherAt > 30_000L) refreshInfo()
        glowFader.set(IshaGlow.mode(try { Prefs.persona } catch (_: Throwable) { "" }, st, settings.glow), now); glowFader.step(now)
        val gm = glowFader.mode.takeIf { it != IshaGlow.Mode.OFF } ?: IshaGlow.Mode.LISTEN
        val glow = glowFader.level * IshaGlow.intensity(gm, now, if (st == JState.SPEAKING) mouth else 0.35f)
        return frame to DeskBuddyPainter.Hud(info, cameraOn, power.warning, hint(), glow, IshaGlow.angle(glowFader.mode, now), resources.displayMetrics.density)
    }

    private fun hint(): String? {
        val wakeOk = try { JarvisService.running && Prefs.wakeWord } catch (_: Throwable) { false }
        return if (!wakeOk) "Tap = baat · “Friday” wake ke liye Friday ka wake word chalu karo" else null
    }

    private fun refreshInfo() {
        val now = System.currentTimeMillis()
        weatherAt = now
        val alarm = try { (getSystemService(Context.ALARM_SERVICE) as AlarmManager).nextAlarmClock?.triggerTime } catch (_: Throwable) { null }
        val rem = try { J2Briefing.reminders(this, now) } catch (_: Throwable) { emptyList() }
        info = DeskBuddy.infoLine(DeskBuddy.clock(now), weather, DeskBuddy.nextLine(rem, alarm, now))
        if (weather == null || now - weatherFetched > 30 * 60_000L) fetchWeather()
    }
    private var weatherFetched = 0L
    private fun fetchWeather() {
        weatherFetched = System.currentTimeMillis()
        Thread {
            val w = try {
                val t = if (!Prefs.lastLat.isNaN()) Triple(Prefs.lastLat, Prefs.lastLon, "") else Prefs.city.takeIf { it.isNotBlank() }?.let { Weather.geocode(it) }
                t?.let { val r = Weather.fetch(it.first, it.second, it.third); DeskBuddy.weatherShort(r.temp, r.code) }
            } catch (_: Throwable) { null }
            if (w != null) main.post { weather = w }
        }.apply { isDaemon = true }.start()
    }

    // ------------------------------------------------------------------ camera (front, ~5 fps face detection, ML Kit via Play services)
    private fun startCamera() {
        if (cameraOn) return
        if (!camGranted()) { power = power.copy(camera = false); return }
        cameraOn = true
        if (detector == null) detector = try {
            com.google.mlkit.vision.face.FaceDetection.getClient(com.google.mlkit.vision.face.FaceDetectorOptions.Builder()
                .setPerformanceMode(com.google.mlkit.vision.face.FaceDetectorOptions.PERFORMANCE_MODE_FAST).setMinFaceSize(0.12f).build())
        } catch (t: Throwable) { cameraFail("face detector nahi bana (${t.message ?: t.javaClass.simpleName})"); return }
        val f = try { androidx.camera.lifecycle.ProcessCameraProvider.getInstance(this) } catch (t: Throwable) { cameraFail(t.message ?: t.javaClass.simpleName); return }
        f.addListener({
            try {
                val p = f.get(); provider = p
                if (!cameraOn || !registry.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@addListener
                val an = androidx.camera.core.ImageAnalysis.Builder().setBackpressureStrategy(androidx.camera.core.ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setTargetResolution(android.util.Size(480, 360)).setTargetRotation(analysisRotation).build()
                analysis = an
                an.setAnalyzer(analysisExec) { img -> analyze(img) }
                val sel = androidx.camera.core.CameraSelector.DEFAULT_FRONT_CAMERA
                if (!p.hasCamera(sel)) { cameraFail("front camera nahi mila"); return@addListener }
                p.unbindAll()
                p.bindToLifecycle(this, sel, an)
            } catch (t: Throwable) { cameraFail(t.message ?: t.javaClass.simpleName) }
        }, if (Build.VERSION.SDK_INT >= 28) mainExecutor else java.util.concurrent.Executor { main.post(it) })
    }

    @androidx.annotation.OptIn(markerClass = [androidx.camera.core.ExperimentalGetImage::class])
    private fun analyze(img: androidx.camera.core.ImageProxy) {
        val now = System.currentTimeMillis()
        val media = img.image
        val d = detector
        if (media == null || d == null || !cameraOn || now - lastDetect < DeskBuddy.faceEveryMs(brain.asleep)) { img.close(); return }
        lastDetect = now
        val rot = img.imageInfo.rotationDegrees
        val w = if (rot % 180 == 0) img.width else img.height
        val h = if (rot % 180 == 0) img.height else img.width
        try {
            d.process(com.google.mlkit.vision.common.InputImage.fromMediaImage(media, rot))
                .addOnSuccessListener { faces ->
                    val big = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
                    val yaw = big?.headEulerAngleY ?: 0f
                    main.post { camLine(camWatch.onFrame(System.currentTimeMillis(), big != null, yaw)) }
                    if (big != null) {
                        val look = DeskBuddy.faceToLook(big.boundingBox.exactCenterX(), big.boundingBox.exactCenterY(), w, h)
                        main.post { face = look; faceAt = System.currentTimeMillis(); if (brain.poke(faceAt, DeskBuddy.Poke.FACE)) { view.frameMs = DeskBuddy.frameMs(power, false); greet(thenListen = false) } }
                    }
                }
                .addOnCompleteListener { img.close() }
        } catch (_: Throwable) { img.close() }
    }

    private fun stopCamera() {
        if (!cameraOn) return
        cameraOn = false
        try { provider?.unbindAll() } catch (_: Throwable) {}
        analysis = null
        face = null
    }

    private fun cameraFail(why: String) {
        cameraOn = false
        main.post { toast("📷 Face follow band: $why") }
    }

    // ------------------------------------------------------------------ settings (long press)
    fun showSettings() {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad / 2, pad, 0) }
        val cam = CheckBox(this).apply { text = "📷 Chehra follow (front camera, sirf jab ye screen khuli ho)"; isChecked = settings.camera }
        val chg = CheckBox(this).apply { text = "🔌 Charging pe apne aap kholo (Friday service chalu honi chahiye)"; isChecked = settings.chargeAutoStart }
        val glw = CheckBox(this).apply { text = "💜 Friday glow (bolte / sunte waqt screen ke corners pe purple light)"; isChecked = settings.glow }
        val pwr = CheckBox(this).apply { text = "⏻ Power button hold → Friday Desk Buddy"; isChecked = settings.powerButton }
        box.addView(cam); box.addView(chg); box.addView(glw); box.addView(pwr)
        box.addView(TextView(this).apply { text = DeskBuddy.POWER_HELP; setPadding(0, pad / 2, 0, 0); textSize = 13f })
        box.addView(TextView(this).apply { text = "Tap = baat · Double tap = mood · Upar swipe / back = band\nBattery 20% se kam: camera band, 30fps."; setPadding(0, pad / 2, 0, 0) })
        // 🎙️ Desk Buddy ki apni awaaz — the same v1.63 picker (▶ samples), its own setting ("deskbuddy"; default Achernar = "soft")
        try { box.addView(V163VoicePicker.build(this, GeminiVoiceCore.DESK)) } catch (_: Throwable) {}
        val scroll = android.widget.ScrollView(this).apply { addView(box) }
        AlertDialog.Builder(this).setTitle("👀 Friday Desk Buddy").setView(scroll)
            .setPositiveButton("Theek hai") { _, _ -> DeskBuddyAndroid.setGlow(this, glw.isChecked); DeskBuddyAndroid.setPowerButton(this, pwr.isChecked); setCameraWanted(cam.isChecked); DeskBuddyAndroid.setChargeAuto(this, chg.isChecked) }
            .setNegativeButton("Band karo") { _, _ -> finish() }.show()
    }

    /** Camera permission is asked ONLY here, when he turns face follow on. */
    fun setCameraWanted(on: Boolean) {
        DeskBuddyAndroid.setCamera(this, on)
        settings = DeskBuddyAndroid.settings(this)
        if (on && !camGranted()) { requestPermissions(arrayOf(Manifest.permission.CAMERA), REQ_CAM); return }
        applyPower()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_CAM) return
        if (grantResults.firstOrNull() != PackageManager.PERMISSION_GRANTED) {
            DeskBuddyAndroid.setCamera(this, false); settings = DeskBuddyAndroid.settings(this)
            toast("📷 Camera permission nahi mili — face follow band rahega")
        }
        applyPower()
    }

    private fun toast(s: String) { try { Toast.makeText(this, s, Toast.LENGTH_LONG).show() } catch (_: Throwable) {} }
}

/** v1.66: while the Desk Buddy screen is in front, only "ISHA" wakes it (Assistant's wake path asks this). */
object DeskBuddyGate {
    @Volatile var open = false
    /** true = this wake must be dropped (Desk Buddy open and the name heard was JARVIS / FRIDAY). */
    fun blocks(persona: String): Boolean = open && !DeskBuddy.wakes(persona)
}

object NotificationGuard {
    fun cancelCharge(ctx: Context) { ctx.getSystemService(android.app.NotificationManager::class.java)?.cancel(16601) }
}
