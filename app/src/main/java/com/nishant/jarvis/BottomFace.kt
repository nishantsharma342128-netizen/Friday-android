package com.nishant.jarvis

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * v1.5: the minimal BOTTOM FACE assistant. Saying "Jarvis" / "Friday" (wake loop in JarvisService) or long-pressing
 * the side key (JarvisSession) shows ONLY the hologram face (or the orb, if he chose orb mode) at the bottom-centre
 * of the screen: transparent, no card, no buttons, no text (an optional 1-line caption is OFF by default).
 * Tap = listen again, swipe down = dismiss, auto fade after the reply + 4 s quiet, "bas" / "band karo" = dismiss.
 */

/** Where the face sits: bottom-centre, ~38% of the screen width, above the navigation bar. Pure. */
object BottomPlacement {
    const val WIDTH_FRACTION = 0.38f
    const val MIN_FRACTION = 0.35f
    const val MAX_FRACTION = 0.40f
    const val HEIGHT_RATIO = 1.12f
    const val MARGIN_DP = 14

    data class Box(val width: Int, val height: Int, val x: Int, val bottomMargin: Int) {
        fun top(screenH: Int) = screenH - bottomMargin - height
        fun bottom(screenH: Int) = screenH - bottomMargin
    }

    /** v1.14.1 full-body character overlay: ~50% of the screen height, bottom-anchored, width from the 1:2 art + HUD room. */
    const val CHAR_HEIGHT_FRACTION = 0.50f
    fun computeCharacter(screenW: Int, screenH: Int, navBarPx: Int, density: Float): Box {
        val margin = navBarPx.coerceAtLeast(0) + (MARGIN_DP * density).roundToInt()
        val h = (screenH * CHAR_HEIGHT_FRACTION).roundToInt().coerceAtMost(screenH - margin)
        val w = (h * 0.62f).roundToInt().coerceAtMost((screenW * 0.92f).roundToInt())
        return Box(w, h, (screenW - w) / 2, margin)
    }
    fun compute(screenW: Int, screenH: Int, navBarPx: Int, density: Float, visual: OverlayRoute.Visual): Box =
        if (visual == OverlayRoute.Visual.CHARACTER) computeCharacter(screenW, screenH, navBarPx, density) else compute(screenW, screenH, navBarPx, density)

    fun compute(screenW: Int, screenH: Int, navBarPx: Int, density: Float): Box {
        val ref = if (screenW > screenH) screenH else screenW          // landscape: size from the short side
        val w = (ref * WIDTH_FRACTION).roundToInt()
            .coerceIn((ref * MIN_FRACTION).roundToInt(), (ref * MAX_FRACTION).roundToInt())
        val h = (w * HEIGHT_RATIO).roundToInt().coerceAtMost((screenH * 0.45f).roundToInt())
        val margin = navBarPx.coerceAtLeast(0) + (MARGIN_DP * density).roundToInt()
        return Box(w, h, (screenW - w) / 2, margin)
    }
}

/** Name -> persona -> what the overlay shows. Pure. */
object OverlayRoute {
    /** v1.14.1: CHARACTER = the full-body 2D character (Overlay look: Character, the default); FACE = "purana face". */
    enum class Visual { FACE, ORB, CHARACTER }
    data class Route(val persona: String, val visual: Visual)

    /** v0.8.2 (Nishant, 4:17 PM): the overlay is ONE plain orb at the bottom centre. The face, eyes, character and backdrop are not drawn. */
    fun visual(orbChosen: Boolean, character: Boolean): Visual = Visual.ORB

    fun route(hit: WakeWord.Hit?, currentPersona: String, orbChosen: Boolean, character: Boolean = false): Route =
        Route(hit?.persona ?: currentPersona, visual(orbChosen, character))

    fun route(spoken: String, currentPersona: String, orbChosen: Boolean, character: Boolean = false): Route? =
        WakeWord.detectOne(spoken)?.let { route(it, currentPersona, orbChosen, character) }

    /** The live route from settings (persona said / current, Overlay look). */
    fun current(): Route = route(null as WakeWord.Hit?, Prefs.persona, Prefs.assistOrb, Prefs.characterMode)

    /** [main, glow, light] colours: JARVIS cyan, FRIDAY orange/magenta. */
    // v0.8.1: plain white / grey for every persona on the overlay (was orange/magenta, purple/cyan, cyan/teal)
    fun palette(persona: String): IntArray = intArrayOf(HudCore.OVL_GREY, HudCore.OVL_MID, HudCore.OVL_LIGHT)
}

/** When the bottom face goes away. Pure. */
object DismissRules {
    const val IDLE_MS = 4000L
    const val FADE_MS = 220L
    const val NOTHING_HEARD_MS = 9000L

    enum class Gesture { NONE, TAP, SWIPE_DOWN }

    fun isIdle(s: JState) = s == JState.IDLE || s == JState.WAKE

    fun shouldAutoDismiss(s: JState, idleForMs: Long, followUpPending: Boolean): Boolean =
        isIdle(s) && !followUpPending && idleForMs >= IDLE_MS

    private val STOP = Regex(
        "^(?:bas|bas karo|bas kar|bas kar do|bas ho gaya|bas bas|band karo|band kar do|band kardo|band kar|band ho jao|" +
            "chup|chup karo|chup raho|chup ho jao|stop|stop it|ruk jao|ruko|chale jao|chalo bye|bye|ok bye|okay bye|bye bye|" +
            "theek hai bas|thik hai bas|ok bas|okay bas|rehne do|rahne do|cancel|dismiss|close|close karo|go away|enough|" +
            "bas karo yaar|thank you bas|thanks bas|shukriya bas)$"
    )

    /** "bas", "band karo", "Jarvis bas", "बस", ... (whole utterance only, so "band karo wifi" is a command). */
    fun isStop(text: String): Boolean {
        var t = text.lowercase(Locale.ROOT).replace("बस", " bas ").replace("बंद करो", " band karo ").replace("बंद", " band ")
            .replace("रुको", " ruko ").replace("चुप", " chup ")
        t = TextUtil.transliterate(t).lowercase(Locale.ROOT).replace(Regex("[^a-z0-9\\s]"), " ").replace(Regex("\\s+"), " ").trim()
        val words = t.split(" ").toMutableList()
        while (words.isNotEmpty() && (WakeWord.strongName(words[0]) != null || words[0] in setOf("hey", "ok", "okay", "please", "bhai", "yaar", "ab"))) words.removeAt(0)
        while (words.isNotEmpty() && words.last() in setOf("please", "bhai", "yaar", "na", "ji", "boss", "abhi")) words.removeAt(words.size - 1)
        return STOP.matches(words.joinToString(" "))
    }

    /** Touch on the face: a short still touch is a tap; a mostly-vertical downward drag > 48 dp is a swipe. */
    fun gesture(dx: Float, dy: Float, durationMs: Long, density: Float): Gesture {
        val swipe = 48 * density
        val slop = 14 * density
        return when {
            dy > swipe && dy > 1.4f * abs(dx) -> Gesture.SWIPE_DOWN
            abs(dx) < slop && abs(dy) < slop && durationMs < 500 -> Gesture.TAP
            else -> Gesture.NONE
        }
    }
}

/**
 * Canvas-drawn hologram face: drawn instantly (no WebView start-up), shown while face.html loads and kept when it
 * can't. Glow, head outline with scanlines, eyes that blink, a mouth that opens with speech.
 */
class NativeFaceView(ctx: Context) : View(ctx) {
    var persona: String = Persona.JARVIS
        set(v) { field = v; invalidate() }
    var jstate: JState = JState.IDLE
        set(v) { field = v; invalidate() }
    /** 0..1 lip opening from the lip-sync timeline (-1 = derive from [jstate]). */
    var mouthLevel: Float = -1f
    /** For deterministic rendering in tests/previews. */
    var fixedTimeMs: Long? = null
    private val t0 = System.currentTimeMillis()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()

    private fun withA(c: Int, a: Int) = Color.argb(a.coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))

    fun mouthOpen(tSec: Float): Float {
        if (mouthLevel >= 0f) return mouthLevel.coerceIn(0f, 1f)
        return if (jstate == JState.SPEAKING) (0.15f + 0.75f * abs(sin(tSec * 12.7f)) * (0.55f + 0.45f * abs(sin(tSec * 4.1f)))) else 0.04f
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0 || h <= 0) return
        val t = ((fixedTimeMs ?: (System.currentTimeMillis() - t0)) / 1000f)
        val pal = OverlayRoute.palette(persona)
        val main = pal[0]; val glow = pal[1]; val light = pal[2]
        val cx = w / 2f
        val headW = w * 0.54f
        val headH = h * 0.66f
        val cy = h * 0.47f
        val listening = jstate == JState.LISTENING
        val pulse = 0.5f + 0.5f * sin(t * (if (listening) 6f else 2.2f))

        // soft glow behind the head
        p.style = Paint.Style.FILL
        p.shader = null; p.color = withA(HudCore.OVL_DEEP, (40 + 20 * pulse).toInt())
        c.drawCircle(cx, cy, w * 0.5f, p)   // v0.8.1: flat grey disc, no coloured glow

        // head volume (dark translucent) + scanlines
        rect.set(cx - headW / 2, cy - headH / 2, cx + headW / 2, cy + headH / 2)
        path.reset()
        // egg-shaped head: wider forehead, narrower chin
        path.moveTo(cx, rect.top)
        path.cubicTo(rect.right + headW * 0.04f, rect.top, rect.right + headW * 0.02f, cy + headH * 0.12f, cx + headW * 0.2f, rect.bottom - headH * 0.04f)
        path.quadTo(cx, rect.bottom + headH * 0.03f, cx - headW * 0.2f, rect.bottom - headH * 0.04f)
        path.cubicTo(rect.left - headW * 0.02f, cy + headH * 0.12f, rect.left - headW * 0.04f, rect.top, cx, rect.top)
        path.close()
        p.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, withA(main, 70), withA(glow, 30), Shader.TileMode.CLAMP)
        c.drawPath(path, p)
        p.shader = null
        c.save()
        c.clipPath(path)
        p.color = withA(light, 34)
        p.strokeWidth = (h / 160f).coerceAtLeast(1f)
        val gap = h / 42f
        val scroll = (t * gap * 1.5f) % gap
        var y = rect.top + scroll
        while (y < rect.bottom) { c.drawLine(rect.left, y, rect.right, y, p); y += gap }
        c.restore()

        // outline
        p.style = Paint.Style.STROKE
        p.strokeWidth = w * 0.012f
        p.color = withA(main, 235)
        p.clearShadowLayer()   // v0.8.1: no neon shadow glow on the outline
        c.drawPath(path, p)
        p.clearShadowLayer()

        // eyes (blink every ~3.7 s)
        val blinkPhase = (t % 3.7f)
        val blink = if (blinkPhase < 0.12f) (1f - abs(blinkPhase - 0.06f) / 0.06f) else 0f
        val eyeY = cy - headH * 0.06f
        val eyeDx = headW * 0.2f
        val eyeW = headW * 0.17f
        val eyeH = headH * 0.055f * (1f - 0.9f * blink)
        p.style = Paint.Style.FILL
        p.color = withA(light, 255)
        p.clearShadowLayer()   // v0.8.1: no neon shadow glow on the eyes
        for (s in intArrayOf(-1, 1)) {
            val ex = cx + s * eyeDx
            rect.set(ex - eyeW / 2, eyeY - eyeH / 2, ex + eyeW / 2, eyeY + eyeH / 2)
            c.drawOval(rect, p)
        }
        // brows
        p.style = Paint.Style.STROKE; p.strokeWidth = w * 0.01f; p.color = withA(main, 200)
        for (s in intArrayOf(-1, 1)) {
            val ex = cx + s * eyeDx
            c.drawLine(ex - eyeW * 0.55f, eyeY - headH * 0.075f - s * 0f, ex + eyeW * 0.55f, eyeY - headH * 0.085f, p)
        }
        // nose bridge
        p.strokeWidth = w * 0.007f; p.color = withA(main, 140)
        c.drawLine(cx, eyeY + headH * 0.03f, cx - headW * 0.03f, cy + headH * 0.13f, p)
        c.drawLine(cx - headW * 0.03f, cy + headH * 0.13f, cx + headW * 0.04f, cy + headH * 0.14f, p)

        // mouth
        val open = mouthOpen(t)
        val my = cy + headH * 0.26f
        val mw = headW * (0.30f - 0.05f * open)
        val mh = headH * 0.012f + headH * 0.11f * open
        p.style = Paint.Style.FILL
        p.color = withA(light, 245)
        rect.set(cx - mw / 2, my - mh / 2, cx + mw / 2, my + mh / 2)
        c.drawRoundRect(rect, mh, mh, p)
        if (open > 0.12f) {
            p.color = withA(Color.BLACK, 120)
            rect.inset(mw * 0.12f, mh * 0.28f)
            c.drawRoundRect(rect, mh, mh, p)
        }
        p.clearShadowLayer()

        // HUD arc under the chin (spins faster while listening/thinking)
        val spin = t * (when (jstate) { JState.LISTENING -> 160f; JState.THINKING -> 260f; else -> 40f })
        p.style = Paint.Style.STROKE; p.strokeWidth = w * 0.008f
        val r = w * 0.44f
        rect.set(cx - r, cy - r, cx + r, cy + r)
        p.color = withA(main, (90 + 90 * pulse).toInt())
        for (k in 0 until 3) c.drawArc(rect, spin + k * 120f, 50f, false, p)
        p.color = withA(glow, 70)
        val r2 = w * 0.47f
        rect.set(cx - r2, cy - r2, cx + r2, cy + r2)
        c.drawArc(rect, -spin * 0.6f, 300f, false, p)

        if (isAttachedToWindow && fixedTimeMs == null) postInvalidateOnAnimation()
    }
}

/** The pre-warmed face.html WebView (created once in JarvisService so the face appears in well under a second). */
object FaceWeb {
    private const val TAG = "Friday"
    private var web: WebView? = null
    @Volatile var ready = false
        private set
    private val main = Handler(Looper.getMainLooper())
    private val readyListeners = ArrayList<() -> Unit>()

    @SuppressLint("SetJavaScriptEnabled")
    fun get(ctx: Context): WebView? {
        web?.let { return it }
        return try {
            val w = WebView(ctx.applicationContext)
            w.setBackgroundColor(Color.TRANSPARENT)
            w.settings.apply {
                javaScriptEnabled = true
                allowFileAccess = true
                @Suppress("DEPRECATION")
                allowFileAccessFromFileURLs = true
                mediaPlaybackRequiresUserGesture = false
            }
            w.isVerticalScrollBarEnabled = false; w.isHorizontalScrollBarEnabled = false
            w.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            }
            w.addJavascriptInterface(Bridge(), "JarvisFace")
            w.loadUrl("file:///android_asset/face.html")
            web = w
            w
        } catch (e: Throwable) {
            Log.w(TAG, "face web: ${e.message}")   // no WebView provider: the native face stays
            null
        }
    }

    fun prewarm(ctx: Context) { main.post { get(ctx) } }

    fun onReady(l: () -> Unit) { if (ready) l() else readyListeners.add(l) }

    fun js(code: String) {
        val w = web ?: return
        if (!ready) return
        try { w.evaluateJavascript(code, null) } catch (_: Exception) {}
    }

    fun tint(persona: String) {
        val h = Persona.hueFor(persona)
        js("document.documentElement.style.filter='" + (if (h == 0) "none" else "hue-rotate(${h}deg) saturate(1.25)") + "'")
    }

    fun release() {
        val w = web ?: return
        (w.parent as? ViewGroup)?.removeView(w)
        try { w.destroy() } catch (_: Exception) {}
        web = null; ready = false; readyListeners.clear()
    }

    private class Bridge {
        @JavascriptInterface fun onReady() {
            main.post {
                ready = true
                js("FACE.show(true)")
                val l = readyListeners.toList(); readyListeners.clear(); l.forEach { it() }
            }
        }
        @JavascriptInterface fun onMode(mode: String) {}
        @JavascriptInterface fun onTap() {}
    }
}

/** The face container: native face (instant) -> face.html cross-fade, or the orb; optional 1-line caption. */
@SuppressLint("ViewConstructor")
class BottomFaceView(ctx: Context, private val onTap: () -> Unit, private val onSwipeDown: () -> Unit) : FrameLayout(ctx) {
    /** v0.9.2 (Nishant, 5:16 PM): the overlay is ONE plain breathing orb. No face, character, HUD card, chips, caption or web face. */
    val orb = OrbView(ctx).apply { compact = true; plain = true; visibility = VISIBLE }
    /** Called when the look changes so the host window can resize (kept for the hosts; the look no longer changes). */
    var onVisualChanged: ((OverlayRoute.Visual) -> Unit)? = null
    var visual = OverlayRoute.Visual.ORB
        private set
    var persona = Persona.JARVIS
        private set
    /** v0.9.2: no caption is drawn; kept hidden (not in the view tree) for the existing test hooks. */
    val caption = TextView(ctx).apply { visibility = GONE }
    private val density = ctx.resources.displayMetrics.density

    init {
        clipChildren = false
        setBackgroundColor(Color.TRANSPARENT)
        addView(orb, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        contentDescription = "Friday"
    }

    /** The look actually drawn: always the orb. */
    fun effective(route: OverlayRoute.Route): OverlayRoute.Visual = OverlayRoute.Visual.ORB

    fun apply(route: OverlayRoute.Route) {
        persona = route.persona
        visual = OverlayRoute.Visual.ORB
        orb.visibility = VISIBLE
        orb.invalidate()
    }

    fun state(s: JState) { orb.invalidate() }

    // ---- gestures: the whole orb area is one touch target (a tap listens again, a swipe down closes)
    private var downX = 0f; private var downY = 0f; private var downT = 0L
    override fun onInterceptTouchEvent(ev: MotionEvent?): Boolean = true

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = ev.rawX; downY = ev.rawY; downT = ev.eventTime }
            MotionEvent.ACTION_MOVE -> { val dy = ev.rawY - downY; translationY = if (dy > 0) dy * 0.6f else 0f }
            MotionEvent.ACTION_UP -> {
                val g = DismissRules.gesture(ev.rawX - downX, ev.rawY - downY, ev.eventTime - downT, density)
                when (g) {
                    DismissRules.Gesture.TAP -> { translationY = 0f; performClick(); onTap() }
                    DismissRules.Gesture.SWIPE_DOWN -> onSwipeDown()
                    DismissRules.Gesture.NONE -> animate().translationY(0f).setDuration(150).start()
                }
            }
            MotionEvent.ACTION_CANCEL -> animate().translationY(0f).setDuration(150).start()
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()
}

/**
 * Binds a [BottomFaceView] to the brain while it is on screen (state, lips, persona, orb/face voice switch,
 * auto-dismiss). Shared by the overlay window (wake word) and the side-key session.
 */
class FacePresenter(private val view: BottomFaceView, private val dismiss: () -> Unit) : Assistant.Lips {
    companion object { const val ORB_IDLE_MS = 20_000L }
    private val main = Handler(Looper.getMainLooper())
    private var bound = false
    private var prevLips: Assistant.Lips? = null
    private var prevFaceMode: ((Boolean) -> Unit)? = null
    private var prevPersona: ((String) -> Unit)? = null
    var idleSince = 0L
        private set

    private val idleCheck = object : Runnable {
        override fun run() {
            if (!bound) return
            val idleFor = System.currentTimeMillis() - idleSince
            // v0.9.2: the orb does not listen on its own, so it stays longer before it leaves (swipe down closes it at once)
            if (DismissRules.isIdle(Assistant.state) && idleFor >= ORB_IDLE_MS && Assistant.pendingFollowUp == null) dismiss()
            else if (DismissRules.isIdle(Assistant.state)) main.postDelayed(this, (ORB_IDLE_MS - idleFor).coerceAtLeast(200))
        }
    }

    private val stateL: (JState) -> Unit = { s -> main.post { onState(s) } }
    private val faceModeL: (Boolean) -> Unit = { on -> main.post { Prefs.assistOrb = !on; view.apply(route()) } }   // character mode on/off also lands here
    private val personaL: (String) -> Unit = { main.post { view.apply(route()); prevPersona?.invoke(it) } }

    fun route() = OverlayRoute.current()

    private fun onState(s: JState) {
        view.state(s)
        main.removeCallbacks(idleCheck)
        if (DismissRules.isIdle(s)) { idleSince = System.currentTimeMillis(); main.postDelayed(idleCheck, ORB_IDLE_MS) }
    }

    fun bind() {
        if (bound) return
        bound = true
        view.apply(route())
        Assistant.onState(stateL)
        prevLips = Assistant.lips; Assistant.lips = this
        prevFaceMode = Assistant.faceModeListener; Assistant.faceModeListener = faceModeL
        prevPersona = Persona.listener.takeIf { it !== personaL }; Persona.listener = personaL
        Assistant.overlayActive = true
        onState(Assistant.state)
    }

    fun unbind() {
        if (!bound) return
        bound = false
        main.removeCallbacks(idleCheck)
        Assistant.offState(stateL)
        if (Assistant.lips === this) Assistant.lips = prevLips
        if (Assistant.faceModeListener === faceModeL) Assistant.faceModeListener = prevFaceMode
        if (Persona.listener === personaL) Persona.listener = prevPersona
        prevLips = null; prevFaceMode = null; prevPersona = null
    }

    override fun lipStart() { prevLips?.lipStart() }
    override fun lipWords(json: String, replace: Boolean) { view.orb.lipWords(json); prevLips?.lipWords(json, replace) }
    override fun lipStop() { view.orb.lipStop(); prevLips?.lipStop() }
}

/**
 * Host for the wake-word path: a TYPE_APPLICATION_OVERLAY window (needs "Display over other apps") over whatever is
 * on screen. When the side-key session is already showing the face, a wake just re-listens there.
 */
object BottomFace {
    private const val TAG = "Friday"
    private val main = Handler(Looper.getMainLooper())
    private var view: BottomFaceView? = null
    private var presenter: FacePresenter? = null
    private var sessionHost: (() -> Unit)? = null
    @Volatile var lastShowMs = 0L
        private set

    val showing: Boolean get() = view != null || JarvisHud.expanded
    /** v1.34: the new JARVIS HUD is the wake overlay unless he picked the classic character / face. */
    fun hudOn(): Boolean = try { Prefs.overlayStyle != "classic" } catch (_: Throwable) { true }   // v1.45.1: HUD unless he picked classic (sounds only since v0.9.2)
    /** The session (side key) registers here while its face is on screen; value = "listen again" there. */
    fun sessionShown(relisten: (() -> Unit)?) { sessionHost = relisten }

    /** Wake word heard (partial or final). Switches persona to the name said and shows that face at once. */
    fun onWake(hit: WakeWord.Hit, listen: Boolean = false) {
        WakeWord.noteWake(hit)
        Persona.route(hit.persona)
        show(Assistant.app, listen)
    }

    fun canOverlay(ctx: Context) = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(ctx)

    fun navBarPx(ctx: Context, wm: WindowManager): Int {
        return try {
            if (Build.VERSION.SDK_INT >= 30) wm.currentWindowMetrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom
            else {
                val id = ctx.resources.getIdentifier("navigation_bar_height", "dimen", "android")
                if (id > 0) ctx.resources.getDimensionPixelSize(id) else 0
            }
        } catch (_: Exception) { 0 }
    }

    /** v1.37: invisible for the instant of a screen-read screenshot. */
    fun captureHide(hide: Boolean) { try { view?.visibility = if (hide) android.view.View.INVISIBLE else android.view.View.VISIBLE } catch (_: Exception) {} }

    /** Show the bottom face (overlay window). Returns false when the overlay permission is missing. */
    fun show(ctx: Context, listen: Boolean = true): Boolean {
        val t0 = System.currentTimeMillis()
        if (AssistOverlay.current != null) sessionHost?.let { relisten -> if (listen) relisten(); return true }
        if (JarvisHud.ENABLED && hudOn()) { OverlayEntry.note("overlay", OverlayEntry.Look.HUD); return JarvisHud.show(ctx, listen) }   // v0.9.2: the orb is the overlay
        OverlayEntry.note("overlay", OverlayEntry.Look.CLASSIC)
        val existing = view
        if (existing != null) {
            existing.animate().cancel(); existing.alpha = 1f; existing.translationY = 0f
            existing.apply(presenter?.route() ?: OverlayRoute.current())
            if (listen) Assistant.listenNow(withChirp = true)
            return true
        }
        if (!canOverlay(ctx)) {
            WakeWord.overlayFailures++
            Assistant.addLog("SYS", "Face dikhane ke liye \"Display over other apps\" permission chahiye (Settings → Wake word test).")
            if (listen) Assistant.listenNow(withChirp = true)
            return false
        }
        val app = ctx.applicationContext
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val dm = app.resources.displayMetrics
        val (sw, sh) = if (Build.VERSION.SDK_INT >= 30) wm.currentWindowMetrics.bounds.let { it.width() to it.height() } else dm.widthPixels to dm.heightPixels
        val nav = navBarPx(app, wm)
        val v = BottomFaceView(app, onTap = { }, onSwipeDown = { dismiss(byUser = true) })   // v0.9.2: a tap on the orb never starts the mic
        val look = v.effective(OverlayRoute.current())
        val box = BottomPlacement.compute(sw, sh, nav, dm.density, look)
        // v1.14.1: face ↔ character switch while up (settings / "face mode") → resize the window to the new look
        v.onVisualChanged = { vis ->
            main.post {
                if (view === v) try {
                    val nb = BottomPlacement.compute(sw, sh, nav, dm.density, vis)
                    (v.layoutParams as? WindowManager.LayoutParams)?.let { lp -> lp.width = nb.width; lp.height = nb.height; lp.y = nb.bottomMargin; wm.updateViewLayout(v, lp) }
                } catch (_: Exception) {}
            }
        }
        val lp = WindowManager.LayoutParams(
            box.width, box.height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        lp.y = box.bottomMargin
        if (Build.VERSION.SDK_INT >= 30) lp.fitInsetsTypes = 0   // y is measured from the screen edge; nav bar added above
        lp.title = "Friday face"
        lp.flags = KeepAwake.flags(lp.flags, Prefs.keepScreenOn)   // screen stays on while the face is up (task running)
        lp.windowAnimations = 0
        return try {
            v.alpha = 0f; v.translationY = box.height * 0.15f
            wm.addView(v, lp)
            view = v
            val p = FacePresenter(v) { dismiss() }
            presenter = p
            p.bind()
            v.animate().alpha(1f).translationY(0f).setDuration(180).start()
            lastShowMs = System.currentTimeMillis() - t0
            if (listen) Assistant.listenNow(withChirp = true)
            true
        } catch (e: Exception) {
            WakeWord.overlayFailures++
            Log.w(TAG, "bottom face: ${e.message}")
            Assistant.addLog("SYS", "Face overlay nahi dikha: ${e.message?.take(60)}")
            if (listen) Assistant.listenNow(withChirp = true)
            false
        }
    }

    private fun relisten() {
        if (Assistant.state == JState.SPEAKING) Assistant.stopSpeaking()
        Assistant.listenNow(withChirp = true)
    }

    /** Quick fade + remove. byUser = swipe / "bas": also stop talking and listening. */
    fun dismiss(byUser: Boolean = false) {
        if (Looper.myLooper() == Looper.getMainLooper()) doDismiss(byUser) else main.post { doDismiss(byUser) }
    }

    private fun doDismiss(byUser: Boolean) {
        if (JarvisHud.expanded) JarvisHud.collapse(byUser)
        run {
            val v = view ?: return
            val p = presenter
            view = null; presenter = null
            p?.unbind()
            if (sessionHost == null) Assistant.overlayActive = false
            if (byUser) { Assistant.overlayClosedByUser(); Assistant.stopSpeaking(); Assistant.stopAllListening(); Assistant.resumeWake(400) }
            val wm = Assistant.app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            // v1.14 scroll fix: a fading (or stuck, if the animation never ends) face window must never eat touches —
            // make it untouchable at once, and remove it for sure shortly after even if the end action never fires.
            try { (v.layoutParams as? WindowManager.LayoutParams)?.let { lp -> lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE; wm.updateViewLayout(v, lp) } } catch (_: Exception) {}
            var removed = false
            val remove = { if (!removed) { removed = true; try { wm.removeView(v) } catch (_: Exception) {} } }
            v.animate().alpha(0f).translationY(v.height * 0.2f).setDuration(DismissRules.FADE_MS).withEndAction { remove() }.start()
            main.postDelayed({ remove() }, DismissRules.FADE_MS + 400L)
        }
    }
}
