package com.nishant.jarvis

import android.app.Activity
import android.app.assist.AssistStructure
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Region
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionService
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout

/*
 * JARVIS as the phone's DEFAULT DIGITAL ASSISTANT (Settings -> Apps -> Default apps -> Digital assistant app).
 * v1.5: side-key long press shows ONLY the bottom face (or orb) - no card, no buttons - listens at once, answers with
 * lip sync and fades away; touches outside the face go to the app underneath. Same face as the wake-word overlay.
 */

/** System entry point (must exist for the Digital assistant list). Bound by the system while JARVIS is the default. */
class JarvisVoiceService : VoiceInteractionService() {
    override fun onReady() {
        super.onReady()
        // v1.5: the system keeps this bound (also after boot / swipe-away): try to bring the wake-word loop back.
        try {
            Prefs.init(this)
            if (Prefs.serviceWanted && Prefs.wakeWord && !JarvisService.running && Assistant.hasMic()) JarvisService.start(this, fromBackground = true)
        } catch (_: Throwable) {}
    }
}

class JarvisSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = JarvisSession(this)
}

class JarvisSession(ctx: Context) : VoiceInteractionSession(ctx) {
    private var ui: AssistOverlay? = null
    /** v1.45.1: which look this gesture got (HUD overlay / HUD inside this window / classic character — only when he picked it). */
    var look: OverlayEntry.Look = OverlayEntry.Look.HUD
        private set
    private var hudHost: FrameLayout? = null
    private val main = Handler(Looper.getMainLooper())
    private var waitingAssist = false
    private val hideNow = Runnable { if (look == OverlayEntry.Look.HUD) try { hide() } catch (_: Throwable) {} }

    override fun onCreate() {
        super.onCreate()
        try { Prefs.init(context) } catch (_: Throwable) {}
        window?.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }
    }

    override fun onCreateContentView(): View {
        look = OverlayEntry.lookFor(context)
        return when (look) {
            OverlayEntry.Look.CLASSIC -> { val o = AssistOverlay(context) { hide() }; ui = o; o.root }
            // HUD: an empty, see-through, untouchable window — the HUD itself is the overlay above it
            else -> FrameLayout(context).also { f ->
                f.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                f.setBackgroundColor(Color.TRANSPARENT); f.clipChildren = false; hudHost = f
            }
        }
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        if (try { DeskBuddyAndroid.fromAssist(context) } catch (_: Throwable) { false }) { try { hide() } catch (_: Throwable) {}; return }   // v1.66: power button hold → ISHA Desk Buddy
        KeepAwake.apply(window?.window, Prefs.keepScreenOn)
        if (look == OverlayEntry.Look.CLASSIC) { ui?.onShow(); OverlayEntry.note("assist", look); return }
        // the lock state / permission may have changed since the window was made
        val now = OverlayEntry.lookFor(context).let { if (it == OverlayEntry.Look.CLASSIC) OverlayEntry.Look.HUD_IN_WINDOW else it }
        look = now
        OverlayEntry.logGesture()
        if (look == OverlayEntry.Look.HUD && BottomFace.show(context, listen = true)) {
            OverlayEntry.note("assist", look)
            // keep the empty window only until the screen text arrives ("screen pe kya hai?"), then go away completely
            waitingAssist = showFlags and SHOW_WITH_ASSIST != 0
            main.postDelayed(hideNow, if (waitingAssist) OverlayEntry.ASSIST_WAIT_MS else OverlayEntry.QUICK_HIDE_MS)
            return
        }
        look = OverlayEntry.Look.HUD_IN_WINDOW
        OverlayEntry.note("assist", look)
        hudHost?.let { h -> JarvisHud.showEmbedded(h, listen = true) { try { hide() } catch (_: Throwable) {} } }
    }

    override fun onHide() {
        main.removeCallbacks(hideNow)
        KeepAwake.apply(window?.window, false)
        ui?.onHide()
        if (look == OverlayEntry.Look.HUD_IN_WINDOW) JarvisHud.embeddedHostGone(context)
        super.onHide()
    }

    override fun onDestroy() { main.removeCallbacks(hideNow); ui?.destroy(); if (look == OverlayEntry.Look.HUD_IN_WINDOW) JarvisHud.embeddedHostGone(context); super.onDestroy() }

    /** Only the face / HUD panel is touchable; the rest of the screen keeps working underneath. */
    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        outInsets.contentInsets.set(0, 0, 0, 0)
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        val r: Region? = when (look) {
            OverlayEntry.Look.CLASSIC -> ui?.faceRect()
            OverlayEntry.Look.HUD_IN_WINDOW -> hudHost?.getChildAt(0)?.let { v -> if (v.width == 0) null else { val loc = IntArray(2); v.getLocationInWindow(loc); Region(Rect(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height)) } }
            else -> null
        }
        outInsets.touchableRegion.set(r ?: Region())
    }

    private fun gotScreen() {
        if (look == OverlayEntry.Look.HUD && waitingAssist) { waitingAssist = false; main.removeCallbacks(hideNow); main.postDelayed(hideNow, OverlayEntry.QUICK_HIDE_MS) }
    }

    @Deprecated("old API, still called on some builds")
    override fun onHandleAssist(data: Bundle?, structure: AssistStructure?, content: android.app.assist.AssistContent?) {
        structure?.let { AssistOverlay.rememberScreen(it) }
        gotScreen()
    }

    override fun onHandleAssist(state: AssistState) {
        if (Build.VERSION.SDK_INT >= 29) state.assistStructure?.let { AssistOverlay.rememberScreen(it) }
        gotScreen()
    }
}

/**
 * Pass-through recognizer: choosing an assistant also makes its recognition service the phone's voice input, so this
 * relays to the best other recognizer (Google / Samsung) instead of breaking voice typing for every app.
 */
class JarvisRecognitionService : RecognitionService() {
    private var inner: SpeechRecognizer? = null

    override fun onStartListening(recognizerIntent: Intent?, cb: Callback?) {
        val comp = Recognizers.best(this)
        MicDiag.init(this)
        if (comp == null || cb == null) {   // v0.9.3: said on the orb and in the file, not only as a client error
            MicDiag.fail("passthrough", "mic: recognizer nahi mila", "voice input is Friday, no other recognizer service")
            try { cb?.error(SpeechRecognizer.ERROR_CLIENT) } catch (_: Exception) {}; return
        }
        inner?.destroy()
        val r = SpeechRecognizer.createSpeechRecognizer(this, comp)
        inner = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) { try { cb.readyForSpeech(p ?: Bundle()) } catch (_: Exception) {} }
            override fun onBeginningOfSpeech() { try { cb.beginningOfSpeech() } catch (_: Exception) {} }
            override fun onRmsChanged(v: Float) { try { cb.rmsChanged(v) } catch (_: Exception) {} }
            override fun onBufferReceived(b: ByteArray?) { try { if (b != null) cb.bufferReceived(b) } catch (_: Exception) {} }
            override fun onEndOfSpeech() { try { cb.endOfSpeech() } catch (_: Exception) {} }
            override fun onError(e: Int) { MicDiag.note("passthrough error", "code $e (${VoiceMiss.name(e)})"); try { cb.error(e) } catch (_: Exception) {} }
            override fun onResults(b: Bundle?) { try { cb.results(b ?: Bundle()) } catch (_: Exception) {} }
            override fun onPartialResults(b: Bundle?) { try { cb.partialResults(b ?: Bundle()) } catch (_: Exception) {} }
            override fun onEvent(t: Int, b: Bundle?) {}
        })
        r.startListening(recognizerIntent ?: Intent())
    }

    override fun onStopListening(cb: Callback?) { inner?.stopListening() }
    override fun onCancel(cb: Callback?) { inner?.cancel() }
    override fun onDestroy() { inner?.destroy(); inner = null; super.onDestroy() }
}

object Recognizers {
    /** Best speech recognizer on the phone that is not JARVIS itself (Google first, then Samsung, then any). */
    fun best(ctx: Context): ComponentName? {
        val list = try {
            ctx.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
        } catch (_: Exception) { emptyList() }
        val cands = list.mapNotNull { it.serviceInfo }.filter { it.packageName != ctx.packageName }.map { ComponentName(it.packageName, it.name) }
        return cands.minByOrNull { c ->
            when {
                c.packageName == "com.google.android.googlequicksearchbox" -> 0
                c.packageName == "com.google.android.tts" -> 1
                c.packageName.startsWith("com.google") -> 2
                c.packageName.startsWith("com.samsung") -> 3
                else -> 4
            }
        }
    }

    /** True when the phone's default voice input is JARVIS's own pass-through service. */
    fun defaultIsUs(ctx: Context): Boolean = try {
        val v = android.provider.Settings.Secure.getString(ctx.contentResolver, "voice_recognition_service") ?: ""
        v.startsWith(ctx.packageName + "/")
    } catch (_: Exception) { false }
}

/** Fallback when the phone launches ASSIST / VOICE_COMMAND as an activity. v1.45.1: the HUD (classic character only if he picked it). */
class AssistActivity : Activity() {
    private var ui: AssistOverlay? = null
    /** v0.9.2: the mic starts once for this opening; a later focus return does not start it again. */
    private var listenedOnce = false
    var look: OverlayEntry.Look = OverlayEntry.Look.HUD
        private set
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try { Prefs.init(applicationContext) } catch (_: Throwable) {}
        if (try { DeskBuddyAndroid.fromAssist(this) } catch (_: Throwable) { false }) { finish(); return }   // v1.66: assistant gesture → ISHA Desk Buddy (setting, default ON)
        if (Build.VERSION.SDK_INT >= 27) setShowWhenLocked(true)
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        look = OverlayEntry.lookFor(this)
        when (look) {
            OverlayEntry.Look.CLASSIC -> {
                val o = AssistOverlay(this) { finish() }
                ui = o
                setContentView(o.root)
                o.root.setOnClickListener { finish() }   // activity window covers the screen: tap outside the face closes it
            }
            OverlayEntry.Look.HUD -> {
                OverlayEntry.logGesture()
                if (BottomFace.show(this, listen = true)) { OverlayEntry.note("assist_activity", look); finish(); return }
                look = OverlayEntry.Look.HUD_IN_WINDOW; embed()
            }
            OverlayEntry.Look.HUD_IN_WINDOW -> { OverlayEntry.logGesture(); embed() }
        }
    }
    private fun embed() {
        OverlayEntry.note("assist_activity", look)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.TRANSPARENT); setOnClickListener { finish() } }
        setContentView(root)
        JarvisHud.showEmbedded(root, listen = true) { finish() }
    }
    override fun onResume() { super.onResume(); KeepAwake.apply(window, Prefs.keepScreenOn); ui?.onShow(listen = !listenedOnce); listenedOnce = true }
    override fun onPause() { KeepAwake.apply(window, false); ui?.onHide(); super.onPause() }
    override fun onDestroy() { ui?.destroy(); if (look == OverlayEntry.Look.HUD_IN_WINDOW) JarvisHud.embeddedHostGone(this); super.onDestroy() }
}

/**
 * v1.5: the side-key host of the bottom face: a full-screen transparent root with only the [BottomFaceView] at the
 * bottom-centre (BottomPlacement), bound to the brain by [FacePresenter].
 */
class AssistOverlay(private val ctx: Context, private val dismiss: () -> Unit) {
    companion object {
        @Volatile var screenText: String = ""
        @Volatile var screenAt: Long = 0
        @Volatile var current: AssistOverlay? = null

        fun freshScreen(): String? = screenText.takeIf { it.isNotBlank() && System.currentTimeMillis() - screenAt < 120_000 }

        fun rememberScreen(s: AssistStructure) {
            val sb = StringBuilder()
            fun walk(n: AssistStructure.ViewNode?, depth: Int) {
                if (n == null || depth > 40 || sb.length > 6000) return
                n.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { sb.append(it).append('\n') }
                if (n.text == null) n.contentDescription?.toString()?.trim()?.takeIf { it.length > 2 }?.let { sb.append(it).append('\n') }
                for (i in 0 until n.childCount) walk(n.getChildAt(i), depth + 1)
            }
            for (i in 0 until s.windowNodeCount) walk(s.getWindowNodeAt(i).rootViewNode, 0)
            screenText = sb.toString(); screenAt = System.currentTimeMillis()
        }

        /** Close the face (a screen of the full app opened, "bas" / "band karo", ...): session host and overlay host. */
        fun close() {
            current?.let { o -> o.main.post { o.fadeOut() } }
            if (BottomFace.showing) BottomFace.dismiss()
        }
    }

    private val main = Handler(Looper.getMainLooper())
    val root: FrameLayout = FrameLayout(ctx)
    val face: BottomFaceView
    private val presenter: FacePresenter
    private var shown = false
    private var box: BottomPlacement.Box? = null

    init {
        root.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        root.setBackgroundColor(Color.TRANSPARENT)
        root.clipChildren = false
        face = BottomFaceView(ctx, onTap = { }, onSwipeDown = { userDismiss() })   // v0.9.2: a tap on the orb never starts the mic
        presenter = FacePresenter(face) { fadeOut() }
        val dm = ctx.resources.displayMetrics
        val look = face.effective(OverlayRoute.current())
        val b = BottomPlacement.compute(dm.widthPixels, dm.heightPixels, 0, dm.density, look)
        box = b
        root.addView(face, FrameLayout.LayoutParams(b.width, b.height, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = b.bottomMargin })
        face.onVisualChanged = { vis ->   // v1.14.1: face ↔ character while up → resize
            main.post {
                val w = if (root.width > 0) root.width else dm.widthPixels; val h = if (root.height > 0) root.height else dm.heightPixels
                val nav = box?.let { it.bottomMargin - (BottomPlacement.MARGIN_DP * dm.density).toInt() } ?: 0
                val nb = BottomPlacement.compute(w, h, nav.coerceAtLeast(0), dm.density, vis); box = nb
                face.layoutParams = (face.layoutParams as FrameLayout.LayoutParams).apply { width = nb.width; height = nb.height; bottomMargin = nb.bottomMargin }
            }
        }
        // the session window may or may not draw behind the nav bar: lift the face by the inset we actually get
        root.setOnApplyWindowInsetsListener { v, insets ->
            @Suppress("DEPRECATION")
            val nav = if (Build.VERSION.SDK_INT >= 30) insets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom else insets.systemWindowInsetBottom
            val w = if (v.width > 0) v.width else dm.widthPixels
            val h = if (v.height > 0) v.height else dm.heightPixels
            val nb = BottomPlacement.compute(w, h, nav, dm.density, face.effective(OverlayRoute.current()))
            box = nb
            face.layoutParams = (face.layoutParams as FrameLayout.LayoutParams).apply { width = nb.width; height = nb.height; bottomMargin = nb.bottomMargin }
            insets
        }
    }

    /** Screen rect of the face (for the session's touchable region). */
    fun faceRect(): Region? {
        if (face.width == 0) return null
        val loc = IntArray(2)
        face.getLocationInWindow(loc)
        return Region(Rect(loc[0], loc[1], loc[0] + face.width, loc[1] + face.height))
    }

    private fun relisten() {
        if (Assistant.state == JState.SPEAKING) Assistant.stopSpeaking()
        Assistant.listenNow(withChirp = true)
    }

    private fun userDismiss() {
        Assistant.stopSpeaking(); Assistant.stopAllListening(); Assistant.resumeWake(400)
        fadeOut()
    }

    private fun fadeOut() {
        if (!shown) { dismiss(); return }
        face.animate().alpha(0f).translationY(face.height * 0.2f).setDuration(DismissRules.FADE_MS).withEndAction { dismiss() }.start()
    }

    fun onShow(listen: Boolean = true) {
        if (shown) return
        shown = true
        current = this
        if (BottomFace.showing) BottomFace.dismiss()          // never two faces
        BottomFace.sessionShown { relisten() }   // a wake word heard during the session re-listens (explicit: wake word)
        face.animate().cancel(); face.alpha = 0f; face.translationY = (box?.height ?: 300) * 0.15f
        presenter.bind()
        face.animate().alpha(1f).translationY(0f).setDuration(180).start()
        // v1.34: logged so a corner-swipe / side-key launch is never mistaken for a wake-word false trigger
        try { WakeLog.add(WakeGate.Event(System.currentTimeMillis(), "side key / assistant gesture", Persona.name.lowercase(java.util.Locale.ROOT), 1.0, WakeGate.Verdict.ACCEPT, "phone ke assistant button/gesture se khula (wake word nahi)", 0f, WakeLog.mediaActive(), WakeLog.screenOn())) } catch (_: Throwable) {}
        // v0.9.2: the gesture that opened the orb (power long press / app) starts the mic once; a plain tap on the orb does not.
        if (listen) Assistant.listenNow(withChirp = true)
    }

    fun onHide() {
        if (!shown) return
        shown = false
        if (current === this) current = null
        BottomFace.sessionShown(null)
        presenter.unbind()
        Assistant.overlayActive = false
    }

    fun destroy() { onHide() }
}
