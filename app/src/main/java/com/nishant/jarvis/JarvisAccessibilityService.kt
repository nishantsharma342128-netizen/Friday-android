package com.nishant.jarvis

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

class JarvisAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile var instance: JarvisAccessibilityService? = null
            private set

        private var waArmedPkg: String? = null
        private var waArmedUntil = 0L
        private var waDone: ((Boolean) -> Unit)? = null

        /** Press the Send button of [pkg] (WhatsApp, or Gmail: same "<pkg>:id/send" id) once it appears. */
        fun armWhatsAppSend(pkg: String, onDone: ((Boolean) -> Unit)? = null) {
            waArmedPkg = pkg
            waDone = onDone
            waTries = 0
            KeepAwake.markAutomation(if (onDone != null) 21_000 else 16_000)
            val window = if (onDone != null) 20000L else 15000L
            waArmedUntil = System.currentTimeMillis() + window
            // v1.5: poll too (events alone missed the send button when WhatsApp drew the chat without a new event,
            // and rootInActiveWindow could still be JARVIS's own window) - see pollSend()
            Assistant.main.removeCallbacks(pollRunnable)
            Assistant.main.postDelayed(pollRunnable, 700)
            Assistant.main.postDelayed({
                if (waArmedPkg != null && System.currentTimeMillis() >= waArmedUntil) {
                    waArmedPkg = null
                    finish(false)
                }
            }, window + 500)
        }

        private var waTries = 0
        private val pollRunnable: Runnable = Runnable { instance?.pollSend() }

        private fun finish(ok: Boolean) {
            val cb = waDone
            waDone = null
            if (cb != null) cb(ok) else Actions.onWhatsAppSent(ok)
        }

        // ---- v1.5: tap the first real video of a YouTube search (not an ad, not the Shorts shelf)
        private var ytArmedUntil = 0L
        private val ytRunnable: Runnable = Runnable { instance?.pollYouTube() }
        fun armYouTubeFirstResult() {
            ytArmedUntil = System.currentTimeMillis() + 9000
            KeepAwake.markAutomation(10_000)
            Assistant.main.removeCallbacks(ytRunnable)
            Assistant.main.postDelayed(ytRunnable, 1500)
        }

        // ---- v1.14: WhatsApp call by voice — tap the chat's voice/video call button once the chat opens
        private var waCallPkg: String? = null
        private var waCallVideo = false
        private var waCallUntil = 0L
        private val waCallRunnable: Runnable = Runnable { instance?.pollWaCall() }
        fun armWaCall(pkg: String, video: Boolean) {
            waCallPkg = pkg; waCallVideo = video; waCallUntil = System.currentTimeMillis() + 12_000
            KeepAwake.markAutomation(13_000)
            Assistant.main.removeCallbacks(waCallRunnable); Assistant.main.postDelayed(waCallRunnable, 1200)
        }

        /** Pure: does a content description name WhatsApp's voice (or video) call button? */
        fun isCallButton(desc: String, video: Boolean): Boolean {
            val d = desc.lowercase().trim()
            return if (video) d == "video call" || d == "वीडियो कॉल" else d == "voice call" || d == "audio call" || d == "call" || d == "वॉइस कॉल" || d == "कॉल"
        }

        /** Pure: is this content description a normal video result (has a duration, not an ad / Short)? */
        fun looksLikeVideoResult(desc: String): Boolean {
            val d = desc.lowercase()
            if (Regex("\\b(?:shorts?|sponsored|ad|ads|advertisement|promoted|live now|mix|playlist)\\b").containsMatchIn(d)) return false
            return Regex("\\d+\\s*(?:minutes?|seconds?|hours?|मिनट|सेकंड)|\\b\\d{1,2}:\\d{2}\\b").containsMatchIn(d)
        }
    }

    /** Root of the visible window of [pkg] (not JARVIS's own overlay/session window). */
    private fun rootOf(pkg: String): AccessibilityNodeInfo? {
        try {
            for (w in windows) { val r = w.root ?: continue; if (r.packageName?.toString() == pkg) return r }
        } catch (_: Exception) {}
        return rootInActiveWindow?.takeIf { it.packageName?.toString() == pkg }
    }

    internal fun pollSend() {
        val pkg = waArmedPkg ?: return
        if (System.currentTimeMillis() > waArmedUntil) return
        if (!trySend(pkg)) Assistant.main.postDelayed(pollRunnable, 400)
    }

    /** Finds Send in [pkg]'s window, clicks it, then confirms the text box emptied (retries once). */
    private fun trySend(pkg: String): Boolean {
        val root = rootOf(pkg) ?: return false
        val send = root.findAccessibilityNodeInfosByViewId("$pkg:id/send").firstOrNull { it.isVisibleToUser }
            ?: findByDesc(root, listOf("send", "भेजें", "भेजा", "bhejein", "भेजें बटन"))
            ?: return false
        waArmedPkg = null
        Assistant.main.removeCallbacks(pollRunnable)
        Assistant.main.postDelayed({
            send.refresh()
            val clicked = clickNode(send)
            Assistant.main.postDelayed({
                val entry = rootOf(pkg)?.findAccessibilityNodeInfosByViewId("$pkg:id/entry")?.firstOrNull()
                entry?.refresh()
                val left = entry?.text?.toString().orEmpty()
                val hint = entry?.hintText?.toString().orEmpty()
                val empty = entry == null || left.isBlank() || left == hint
                if (!empty && waTries++ < 1) { waArmedPkg = pkg; waArmedUntil = System.currentTimeMillis() + 4000; pollSend(); return@postDelayed }
                finish(clicked && empty)
            }, 700)
        }, 300)
        return true
    }

    internal fun pollYouTube() {
        if (System.currentTimeMillis() > ytArmedUntil) { Assistant.say("Pehla video khud tap karo, main dhoondh nahi paya."); return }
        val root = rootOf("com.google.android.youtube")
        var best: AccessibilityNodeInfo? = null
        var bestTop = Int.MAX_VALUE
        val r = Rect()
        if (root != null) walk(root) { n ->
            val d = n.contentDescription?.toString()
            if (d != null && n.isVisibleToUser && looksLikeVideoResult(d)) {
                n.getBoundsInScreen(r)
                if (r.top in 1 until bestTop && r.width() > resources.displayMetrics.widthPixels / 2) { best = n; bestTop = r.top }
            }
            true
        }
        val b = best
        if (b == null) { Assistant.main.postDelayed(ytRunnable, 600); return }
        ytArmedUntil = 0
        if (clickNode(b)) Assistant.say("Chala diya.") else Assistant.say("Pehla video khud tap karo.")
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Assistant.addLog("SYS", "Screen Control connected.")
        // v1.5: bound by the system (also after boot / a Samsung kill): bring the wake-word loop back if wanted
        try { if (Prefs.serviceWanted && Prefs.wakeWord && !JarvisService.running && Assistant.hasMic()) JarvisService.start(this, fromBackground = true) } catch (_: Throwable) {}
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onInterrupt() {}

    internal fun pollWaCall() {
        val pkg = waCallPkg ?: return
        if (System.currentTimeMillis() > waCallUntil) { waCallPkg = null; Assistant.say("Call button nahi mila, khud dabao."); return }
        val root = rootOf(pkg)
        var btn: AccessibilityNodeInfo? = null
        if (root != null) walk(root) { n -> val d = n.contentDescription?.toString() ?: ""; if (n.isClickable && isCallButton(d, waCallVideo)) { btn = n; false } else true }
        val b = btn
        if (b != null) {
            waCallPkg = null
            if (b.performAction(AccessibilityNodeInfo.ACTION_CLICK)) Assistant.addLog("Friday", "WhatsApp call button dabaya ✓")
            // newer WhatsApp asks "Call?" once — confirm it
            Assistant.main.postDelayed({ rootOf(pkg)?.let { r -> walk(r) { n -> val t = (n.text ?: "").toString().lowercase(); if (n.isClickable && (t == "call" || t == "कॉल करें" || t == "voice call")) { n.performAction(AccessibilityNodeInfo.ACTION_CLICK); false } else true } } }, 900)
        } else Assistant.main.postDelayed(waCallRunnable, 500)
    }

    /** v1.14: screenshot of the current screen (Android 11+), for "screen dekh ke batao". Callback on the main thread. */
    fun screenshot(cb: (android.graphics.Bitmap?) -> Unit) {
        if (Build.VERSION.SDK_INT < 30) { cb(null); return }
        try {
            takeScreenshot(android.view.Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(r: ScreenshotResult) {
                    val hb = r.hardwareBuffer
                    val bmp = try { android.graphics.Bitmap.wrapHardwareBuffer(hb, r.colorSpace)?.copy(android.graphics.Bitmap.Config.ARGB_8888, false) } catch (_: Exception) { null }
                    try { hb.close() } catch (_: Exception) {}
                    cb(bmp)
                }
                override fun onFailure(errorCode: Int) { cb(null) }
            })
        } catch (_: Exception) { cb(null) }
    }

    /** v1.37: screenshot + the failure code (ERROR_TAKE_SCREENSHOT_SECURE_WINDOW = a FLAG_SECURE screen: banking / passwords). Main thread. */
    fun screenshotWithReason(cb: (android.graphics.Bitmap?, Int) -> Unit) {
        if (Build.VERSION.SDK_INT < 30) { cb(null, -1); return }
        try {
            takeScreenshot(android.view.Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(r: ScreenshotResult) {
                    val hb = r.hardwareBuffer
                    val bmp = try { android.graphics.Bitmap.wrapHardwareBuffer(hb, r.colorSpace)?.copy(android.graphics.Bitmap.Config.ARGB_8888, false) } catch (_: Exception) { null }
                    try { hb.close() } catch (_: Exception) {}
                    cb(bmp, if (bmp == null) -1 else 0)
                }
                override fun onFailure(errorCode: Int) { cb(null, errorCode) }
            })
        } catch (_: Exception) { cb(null, -1) }
    }

    /** v1.14 voice app-lock: a locked app came to the front → show the lock screen. */
    private var fgPkg: String? = null
    private fun appLockCheck(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val p = event.packageName?.toString() ?: return
        if (p == fgPkg) return
        if (p == "com.android.systemui" || p.contains("inputmethod") || p.contains("keyboard")) return
        AppLockState.left(fgPkg)
        fgPkg = p
        val scheduled = try { J1LockAct.lockedNow(this, p) } catch (_: Throwable) { false }   // v1.46 lock schedule
        if (!scheduled && (!Prefs.lockEnabled || p !in Prefs.lockedApps) || p in AppLockCore.NEVER) return
        if (AppLockState.isUnlocked(p)) return
        try {
            startActivity(android.content.Intent(this, LockActivity::class.java).putExtra(LockActivity.EXTRA_PKG, p)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_NO_ANIMATION or android.content.Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
        } catch (_: Exception) {}
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event != null) try { appLockCheck(event) } catch (_: Exception) {}
        val pkg = waArmedPkg ?: return
        if (event == null || event.packageName?.toString() != pkg) return
        if (System.currentTimeMillis() > waArmedUntil) { waArmedPkg = null; return }
        trySend(pkg)
    }

    private fun findByDesc(root: AccessibilityNodeInfo, words: List<String>): AccessibilityNodeInfo? {
        var found: AccessibilityNodeInfo? = null
        walk(root) { n ->
            val d = n.contentDescription?.toString()?.lowercase() ?: return@walk true
            if (words.any { d == it } && n.isClickable) { found = n; false } else true
        }
        return found
    }

    /** depth-first walk; [visit] returns false to stop. */
    private fun walk(node: AccessibilityNodeInfo?, depth: Int = 0, visit: (AccessibilityNodeInfo) -> Boolean): Boolean {
        if (node == null || depth > 40) return true
        if (!visit(node)) return false
        for (i in 0 until node.childCount) {
            if (!walk(node.getChild(i), depth + 1, visit)) return false
        }
        return true
    }

    /**
     * v1.61.1: the app's window for screen control. rootInActiveWindow is JARVIS's OWN window while the voice HUD / face / listening window
     * / checklist has focus (the spoken path), so scroll / type used to search JARVIS instead of YouTube. Falls back to the old root.
     */
    private fun appRoot(): AccessibilityNodeInfo? {
        val own = packageName
        val active = try { rootInActiveWindow } catch (_: Exception) { null }
        if (active != null && active.packageName?.toString() != own) return active
        return try {
            val list = windows.map { w -> val r = w.root; OwnWindows.W(r?.packageName?.toString(), w.type == AccessibilityWindowInfo.TYPE_APPLICATION, w.isActive) to r }
            val i = OwnWindows.pick(list.map { it.first }, own)
            if (i >= 0) list[i].second ?: active else active
        } catch (_: Exception) { active }
    }

    /** v1.61.1: does ([x],[y]) land on one of JARVIS's own windows (HUD panel / face)? */
    private fun ownAt(x: Int, y: Int): Boolean = try {
        val r = Rect()
        OwnWindows.ownAt(windows.map { w -> w.getBoundsInScreen(r); OwnWindows.W(w.root?.packageName?.toString(), w.type == AccessibilityWindowInfo.TYPE_APPLICATION, w.isActive, r.left, r.top, r.right, r.bottom) }, packageName, x, y)
    } catch (_: Exception) { false }

    /** v1.61.1: shrink JARVIS's own HUD / face out of the way (called off the main thread by the smart hands) and wait for it. */
    private fun clearOwnUi() {
        val latch = java.util.concurrent.CountDownLatch(1)
        Assistant.main.post {
            try { if (JarvisHud.expanded) JarvisHud.collapse(false) } catch (_: Throwable) {}
            try { AssistOverlay.close() } catch (_: Throwable) {}
            latch.countDown()
        }
        try { latch.await(1, java.util.concurrent.TimeUnit.SECONDS); Thread.sleep(400) } catch (_: InterruptedException) {}
    }

    private fun roots(): List<AccessibilityNodeInfo> {
        val list = ArrayList<AccessibilityNodeInfo>()
        rootInActiveWindow?.let { list.add(it) }
        try {
            for (w in windows) {
                val r = w.root ?: continue
                if (list.none { it == r }) list.add(r)
            }
        } catch (_: Exception) {}
        return list
    }

    fun global(action: Int): Boolean = performGlobalAction(action)

    // ------------------------------------------------------------ tap
    private fun findText(text: String): AccessibilityNodeInfo? {
        val q = TextUtil.plain(text)
        if (q.isEmpty()) return null
        var best: AccessibilityNodeInfo? = null
        var bestScore = 0.0
        for (root in roots()) {
            if (root.packageName?.toString() == packageName) continue
            walk(root) { n ->
                if (n.isVisibleToUser) {
                    val label = (n.text?.toString() ?: "").ifBlank { n.contentDescription?.toString() ?: "" }
                    if (label.isNotBlank() && label.length < 80) {
                        val sc = TextUtil.matchScore(q, label).let { if (TextUtil.plain(label).contains(q)) maxOf(it, 0.8) else it }
                        if (sc > bestScore) { bestScore = sc; best = n }
                    }
                }
                true
            }
        }
        return if (bestScore >= 0.7) best else null
    }

    private fun clickableAncestor(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var cur: AccessibilityNodeInfo? = n
        var d = 0
        while (cur != null && d < 8) {
            if (cur.isClickable) return cur
            cur = cur.parent; d++
        }
        return null
    }

    private fun clickNode(n: AccessibilityNodeInfo): Boolean {
        val target = clickableAncestor(n)
        if (target != null && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        val r = Rect(); n.getBoundsInScreen(r)
        return tapAt(r.exactCenterX(), r.exactCenterY(), 60)
    }

    // v1.29 FRIDAY Post Scheduler: the automator (PostAutomator) reads/taps through these.
    fun windowRoot(pkg: String): AccessibilityNodeInfo? = rootOf(pkg)
    fun click(n: AccessibilityNodeInfo): Boolean = clickNode(n)
    fun anyRootPkg(): String? = try { rootInActiveWindow?.packageName?.toString() } catch (_: Exception) { null }

    // v1.61 smart hands (PhoneSense): the screen as candidates + the live nodes behind them, and raw taps for the fallback tiers
    fun smartSnapshot(): Pair<PhoneSense.Screen, List<AccessibilityNodeInfo>>? {
        val own = packageName
        val rs = roots().filter { it.packageName?.toString() != own }
        if (rs.isEmpty()) return null
        val pkg = try { appRoot()?.packageName?.toString()?.takeIf { it != own } } catch (_: Exception) { null } ?: rs.first().packageName?.toString().orEmpty()   // v1.61.1: the app window, not the status bar
        val cands = ArrayList<PhoneSense.Cand>(); val nodes = ArrayList<AccessibilityNodeInfo>()
        val r = Rect()
        for (root in rs) walk(root) { n ->
            if (n.isVisibleToUser && cands.size < 400) {
                val pw = n.isPassword
                val label = if (pw) "" else (n.text?.toString() ?: "").ifBlank { n.contentDescription?.toString() ?: "" }
                val id = n.viewIdResourceName.orEmpty()
                if (label.isNotBlank() || n.isEditable || (n.isClickable && id.isNotBlank())) {
                    n.getBoundsInScreen(r)
                    cands.add(PhoneSense.Cand(label, id, n.isClickable, r.centerX(), r.centerY(), n.isEditable, pw,
                        (if (n.isChecked) "c" else "") + (if (n.isSelected) "s" else "") + (if (n.isFocused) "f" else "")))
                    nodes.add(n)
                }
            }
            true
        }
        val dm = resources.displayMetrics
        return PhoneSense.Screen(pkg, cands, dm.widthPixels, dm.heightPixels) to nodes
    }
    fun smartClick(n: AccessibilityNodeInfo, long: Boolean): Boolean {
        if (!long) return clickNode(n)
        var cur: AccessibilityNodeInfo? = n; var d = 0
        while (cur != null && d < 8) { if (cur.isLongClickable && cur.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) return true; cur = cur.parent; d++ }
        val r = Rect(); n.getBoundsInScreen(r); return tapAt(r.exactCenterX(), r.exactCenterY(), 800)
    }
    fun tapXY(x: Int, y: Int, long: Boolean): Boolean {
        if (ownAt(x, y)) clearOwnUi()   // v1.61.1: a coordinate tap under JARVIS's own HUD / face would hit JARVIS, not the app
        return tapAt(x.toFloat(), y.toFloat(), if (long) 800 else 60)
    }
    fun focusFirstBox(): Boolean { val n = editableTarget() ?: return false; return clickNode(n) || n.performAction(AccessibilityNodeInfo.ACTION_FOCUS) }

    fun tapText(text: String): Boolean {
        val n = findText(text) ?: return false
        return clickNode(n)
    }

    fun longPressText(text: String): Boolean {
        val n = findText(text) ?: return false
        var cur: AccessibilityNodeInfo? = n
        var d = 0
        while (cur != null && d < 8) {
            if (cur.isLongClickable && cur.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) return true
            cur = cur.parent; d++
        }
        val r = Rect(); n.getBoundsInScreen(r)
        return tapAt(r.exactCenterX(), r.exactCenterY(), 800)
    }

    private fun tapAt(x: Float, y: Float, durationMs: Long): Boolean {
        if (x < 0 || y < 0) return false
        val p = Path().apply { moveTo(x, y) }
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, durationMs)).build()
        return dispatchGesture(g, null, null)
    }

    // ------------------------------------------------------------ scroll / swipe
    fun scroll(down: Boolean): Boolean {
        var best: AccessibilityNodeInfo? = null
        var bestArea = 0
        appRoot()?.let { root ->   // v1.61.1: the app, not JARVIS's own window
            walk(root) { n ->
                if (n.isScrollable && n.isVisibleToUser) {
                    val r = Rect(); n.getBoundsInScreen(r)
                    val a = r.width() * r.height()
                    if (a > bestArea) { bestArea = a; best = n }
                }
                true
            }
        }
        val b = best
        if (b != null && b.performAction(if (down) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) return true
        return swipe(if (down) "up" else "down") // finger moves up to scroll content down
    }

    /** [dir] is the finger direction. */
    fun swipe(dir: String): Boolean {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat(); val h = dm.heightPixels.toFloat()
        val (x1, y1, x2, y2) = when (dir) {
            "left" -> listOf(w * 0.85f, h * 0.5f, w * 0.15f, h * 0.5f)
            "right" -> listOf(w * 0.15f, h * 0.5f, w * 0.85f, h * 0.5f)
            "down" -> listOf(w * 0.5f, h * 0.3f, w * 0.5f, h * 0.75f)
            else -> listOf(w * 0.5f, h * 0.75f, w * 0.5f, h * 0.3f)
        }
        val p = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, 320)).build()
        return dispatchGesture(g, null, null)
    }

    // ------------------------------------------------------------ typing
    private fun editableTarget(): AccessibilityNodeInfo? {
        val app = appRoot()   // v1.61.1: never JARVIS's own HUD text box while the voice window has focus
        app?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { if (it.isEditable) return it }
        var found: AccessibilityNodeInfo? = null
        app?.let { root -> walk(root) { n -> if (n.isEditable && n.isVisibleToUser) { found = n; false } else true } }
        return found
    }

    fun typeText(text: String, replace: Boolean = false): Boolean {
        val n = editableTarget() ?: return false
        n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val existing = if (replace || n.isShowingHintTextCompat()) "" else (n.text?.toString() ?: "")
        val newText = if (existing.isBlank()) text else "$existing $text"
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, newText) }
        return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun AccessibilityNodeInfo.isShowingHintTextCompat(): Boolean =
        if (Build.VERSION.SDK_INT >= 26) isShowingHintText else false

    /** Type into the current app's search box and press enter. Returns false if no box was found. */
    fun searchOnScreen(q: String): Boolean {
        val n = editableTarget()
        if (n != null) return typeAndEnter(n, q)
        // no box visible: tap a search icon, then type once the box appears
        val icon = findText("search") ?: return false
        if (!clickNode(icon)) return false
        Assistant.main.postDelayed({
            val box = editableTarget()
            if (box == null || !typeAndEnter(box, q)) Assistant.say("Search box nahi mila.")
        }, 800)
        return true
    }

    private fun typeAndEnter(n: AccessibilityNodeInfo, q: String): Boolean {
        n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, q) }
        if (!n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return false
        Assistant.main.postDelayed({ pressEnter() }, 300)
        return true
    }

    private fun pressEnter(): Boolean {
        val n = editableTarget() ?: return false
        if (Build.VERSION.SDK_INT >= 30) {
            return n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        return false
    }

    fun edit(op: EditOp): Boolean {
        val n = editableTarget() ?: (if (op == EditOp.COPY) rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY) else null) ?: return false
        return when (op) {
            EditOp.COPY -> n.performAction(AccessibilityNodeInfo.ACTION_COPY)
            EditOp.PASTE -> n.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            EditOp.CUT -> n.performAction(AccessibilityNodeInfo.ACTION_CUT)
            EditOp.SELECT_ALL -> {
                val len = n.text?.length ?: 0
                val b = Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, len)
                }
                n.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, b)
            }
            EditOp.CLEAR -> {
                val b = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "") }
                n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)
            }
            EditOp.ENTER -> pressEnter()
        }
    }

    // ------------------------------------------------------------ read screen
    fun screenText(): String {
        val sb = StringBuilder()
        val root = rootInActiveWindow ?: return ""
        val seen = HashSet<String>()
        walk(root) { n ->
            if (n.isVisibleToUser) {
                val t = n.text?.toString()?.trim().orEmpty().ifBlank { n.contentDescription?.toString()?.trim().orEmpty() }
                if (t.isNotBlank() && seen.add(t)) sb.append(t).append('\n')
            }
            sb.length < 5000
        }
        return sb.toString()
    }
}
