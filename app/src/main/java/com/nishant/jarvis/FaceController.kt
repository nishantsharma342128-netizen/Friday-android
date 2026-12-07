package com.nishant.jarvis

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout

/**
 * v1.2: the holographic 3D face (assets/face.html, bundled three.js) that the orb morphs into.
 * Lives in the same FrameLayout as the orb; also drives the mouth from TTS (see Assistant.Lips).
 */
class FaceController(private val act: android.content.Context, private val orb: View, private val onTap: () -> Unit) : Assistant.Lips {

    private val main = Handler(Looper.getMainLooper())
    var web: WebView? = null
        private set
    private var pageReady = false
    private val pendingJs = ArrayList<String>()
    /** What is on screen (or animating towards): true = face. */
    var showingFace = false
        private set
    private var resumed = false
    private var lastState = JState.IDLE
    /** v1.11: the realistic sprite face (default); the hologram WebView is the Advanced fallback. */
    private var sprite: SpriteFaceView? = null
    private var spriteMode = false
    private fun realFace() = Prefs.realFace && FaceSprites.available(act, Prefs.persona)
    /** v1.14: the full-body 2D character (Power Pack › Character mode). */
    private var charView: CharacterView? = null
    private var charMode = false
    private fun characterOk() = Prefs.characterMode && Characters.available(act, Prefs.persona)

    private fun ensureChar(): CharacterView? {
        charView?.let { return it }
        val parent = orb.parent as? ViewGroup ?: return null
        val v = CharacterView(act).apply { alpha = 0f; visibility = View.GONE; setOnClickListener { onTap() } }
        parent.addView(v, parent.indexOfChild(orb) + 1, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        charView = v
        return v
    }

    /** Character mode toggled / persona changed while the face is up: swap what is shown. */
    fun refreshMode() {
        if (!showingFace) return
        val want = characterOk()
        if (want != charMode || (!want && !spriteMode && realFace())) { setFace(false, animate = false); setFace(true, animate = false) }
        charView?.persona = Prefs.persona
        sprite?.persona = Prefs.persona
    }

    private fun ensureSprite(): SpriteFaceView? {
        sprite?.let { return it }
        val parent = orb.parent as? ViewGroup ?: return null
        val s = SpriteFaceView(act).apply { alpha = 0f; visibility = View.GONE; setOnClickListener { onTap() } }
        parent.addView(s, parent.indexOfChild(orb) + 1, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        sprite = s
        return s
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureWeb(): WebView? {
        web?.let { return it }
        val parent = orb.parent as? ViewGroup ?: return null
        val w = try { WebView(act) } catch (e: Throwable) {
            Assistant.addLog("SYS", "3D face ke liye Android System WebView chahiye (Play Store se update karo). Orb mode chalu hai.")
            return null
        }
        w.setBackgroundColor(Color.TRANSPARENT)
        w.isVerticalScrollBarEnabled = false
        w.isHorizontalScrollBarEnabled = false
        w.overScrollMode = View.OVER_SCROLL_NEVER
        w.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = true        // file:///android_asset only
            allowContentAccess = false
            blockNetworkLoads = true
            mediaPlaybackRequiresUserGesture = true
        }
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
        }
        w.addJavascriptInterface(Bridge(), "JarvisFace")
        w.contentDescription = act.getString(R.string.face_desc)
        w.alpha = 0f
        w.visibility = View.GONE
        val idx = parent.indexOfChild(orb) + 1
        parent.addView(w, idx, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        w.loadUrl("file:///android_asset/face.html")
        web = w
        return w
    }

    private fun js(code: String) {
        val w = web ?: return
        if (!pageReady) { pendingJs.add(code); return }
        try { w.evaluateJavascript(code, null) } catch (_: Exception) {}
    }

    /** Switch orb <-> face. The orb fades out while the face page's own orb swirls and converges into the head. */
    /** v1.4: FRIDAY tints the hologram warm orange/magenta (CSS hue rotation of the cyan page). */
    fun applyTint() {
        sprite?.persona = Prefs.persona
        charView?.persona = Prefs.persona
        if (showingFace && charMode != characterOk()) main.post { refreshMode() }
        val h = Persona.faceHue
        js("document.documentElement.style.filter='" + (if (h == 0) "none" else "hue-rotate(${h}deg) saturate(1.25)") + "'")
    }

    fun setFace(face: Boolean, animate: Boolean = true) {
        if (face == showingFace) return
        if (face && characterOk()) {
            val v = ensureChar()
            if (v != null) {
                showingFace = true; charMode = true
                v.persona = Prefs.persona; v.jstate = lastState
                v.visibility = View.VISIBLE
                v.animate().alpha(1f).setDuration(if (animate) 260 else 0).start()
                // the HUD stays behind the character, dimmed (like the reel)
                orb.visibility = View.VISIBLE
                orb.animate().alpha(0.55f).setDuration(if (animate) 260 else 0).start()
                Assistant.lips = this
                return
            }
        }
        if (!face && charMode) {
            showingFace = false; charMode = false
            if (Assistant.lips === this) Assistant.lips = null
            charView?.stop()
            orb.visibility = View.VISIBLE
            orb.animate().alpha(1f).setDuration(if (animate) 220 else 0).start()
            charView?.let { v -> v.animate().alpha(0f).setDuration(if (animate) 220 else 0).withEndAction { if (!showingFace || !charMode) v.visibility = View.GONE }.start() }
            return
        }
        if (face && realFace()) {
            val s = ensureSprite()
            if (s != null) {
                showingFace = true; spriteMode = true
                s.persona = Prefs.persona; s.jstate = lastState
                s.visibility = View.VISIBLE
                s.animate().alpha(1f).setDuration(if (animate) 260 else 0).start()
                orb.animate().alpha(0f).setDuration(if (animate) 260 else 0).withEndAction { if (showingFace) orb.visibility = View.INVISIBLE }.start()
                Assistant.lips = this
                return
            }
        }
        if (!face && spriteMode) {
            showingFace = false; spriteMode = false
            if (Assistant.lips === this) Assistant.lips = null
            sprite?.stop()
            main.removeCallbacks(finishToOrb); finishToOrb.run()
            return
        }
        if (face) {
            val w = ensureWeb() ?: run { Prefs.faceMode = false; return }
            showingFace = true
            w.visibility = View.VISIBLE
            if (resumed) w.onResume()
            js("FACE.show(${!animate})")
            applyTint()
            js("FACE.setState('${lastState.name.lowercase()}')")
            w.animate().alpha(1f).setDuration(if (animate) 260 else 0).start()
            orb.animate().alpha(0f).setDuration(if (animate) 320 else 0).withEndAction { if (showingFace) orb.visibility = View.INVISIBLE }.start()
            Assistant.lips = this
        } else {
            showingFace = false
            if (Assistant.lips === this) Assistant.lips = null
            js("FACE.stop()")
            js("FACE.hide(${!animate})")
            // the page reports back when the morph to the orb finishes; this timer is the fallback
            main.removeCallbacks(finishToOrb)
            main.postDelayed(finishToOrb, if (animate && pageReady) 1350 else 0)
        }
    }

    private val finishToOrb = Runnable {
        if (showingFace) return@Runnable
        orb.visibility = View.VISIBLE
        orb.animate().alpha(1f).setDuration(220).start()
        sprite?.let { s -> s.animate().alpha(0f).setDuration(220).withEndAction { if (!showingFace) s.visibility = View.GONE }.start() }
        web?.let { w -> w.animate().alpha(0f).setDuration(220).withEndAction { if (!showingFace) { w.visibility = View.GONE; w.onPause() } }.start() }
    }

    fun state(s: JState) {
        lastState = s
        sprite?.jstate = s
        charView?.jstate = s
        if (web != null) js("FACE.setState('${s.name.lowercase()}')")
    }

    fun onResume() {
        resumed = true
        if (showingFace) { web?.onResume(); Assistant.lips = this }
    }

    fun onPause() {
        resumed = false
        if (Assistant.lips === this) Assistant.lips = null
        js("FACE.stop()")
        web?.onPause()
    }

    fun destroy() {
        main.removeCallbacksAndMessages(null)
        if (Assistant.lips === this) Assistant.lips = null
        web?.let { w -> try { (w.parent as? ViewGroup)?.removeView(w); w.destroy() } catch (_: Exception) {} }
        web = null
        sprite?.let { (it.parent as? ViewGroup)?.removeView(it) }; sprite = null
        charView?.let { (it.parent as? ViewGroup)?.removeView(it) }; charView = null
    }

    // ---- Assistant.Lips (main thread)
    override fun lipStart() { if (charMode) charView?.startSpeech() else if (spriteMode) sprite?.startSpeech() else if (showingFace) js("FACE.startSpeech()") }
    override fun lipWords(json: String, replace: Boolean) { if (charMode) charView?.speak(json, replace) else if (spriteMode) sprite?.speak(json, replace) else if (showingFace) js("FACE.speak($json,$replace)") }
    override fun lipStop() { charView?.stop(); sprite?.stop(); js("FACE.stop()") }

    private inner class Bridge {
        @JavascriptInterface fun onReady() {
            main.post {
                pageReady = true
                val w = web ?: return@post
                val q = ArrayList(pendingJs); pendingJs.clear()
                q.forEach { try { w.evaluateJavascript(it, null) } catch (_: Exception) {} }
            }
        }
        @JavascriptInterface fun onMode(mode: String) {
            main.post { if (mode == "orb" && !showingFace) { main.removeCallbacks(finishToOrb); finishToOrb.run() } }
        }
        @JavascriptInterface fun onTap() { main.post { onTap.invoke() } }
    }
}
