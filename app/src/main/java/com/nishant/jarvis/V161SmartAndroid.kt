package com.nishant.jarvis

import android.content.Intent
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** v1.61: Android hands for PhoneSense — used by the EXISTING Cmd.Tap / Cmd.Type (Actions) and the EXISTING chain (PowerPack) / team plan (McuAndroid). */
object SmartHands {
    private val main = Handler(Looper.getMainLooper())
    @Volatile var busy = false
    @Volatile var last: PhoneSense.Outcome? = null
    @Volatile var lastWant: String = ""
    /** True while PowerPack's chain runs: the chain owns recovery + the one "kya roka" line. */
    @Volatile var inChain = false
    /** Short step history for the current task (a chain, or one command). In memory only. */
    val mem = PhoneSense.Memory()
    @Volatile var chainPkg: String? = null

    fun beginTask(chain: Boolean) { synchronized(mem) { mem.clear() }; inChain = chain; chainPkg = null; last = null }
    fun endTask() { inChain = false; chainPkg = null }

    class A11y(private val svc: JarvisAccessibilityService) : PhoneSense.Hands {
        private var nodes: List<android.view.accessibility.AccessibilityNodeInfo> = emptyList()
        override fun screen(): PhoneSense.Screen? = try { svc.smartSnapshot()?.let { nodes = it.second; it.first } } catch (_: Throwable) { null }
        override fun tapNode(p: PhoneSense.Pick, long: Boolean): Boolean = try { nodes.getOrNull(p.index)?.let { svc.smartClick(it, long) } ?: false } catch (_: Throwable) { false }
        override fun tapPoint(x: Int, y: Int, long: Boolean): Boolean = try { svc.tapXY(x, y, long) } catch (_: Throwable) { false }
        override fun scroll(down: Boolean): Boolean = try { svc.scroll(down) } catch (_: Throwable) { false }
        override fun typeText(text: String, replace: Boolean): Boolean = try { svc.typeText(text, replace) } catch (_: Throwable) { false }
        override fun focusBox(): Boolean = try { svc.focusFirstBox() } catch (_: Throwable) { false }
        override fun back(): Boolean = try { svc.global(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK) } catch (_: Throwable) { false }
        override fun reopen(pkg: String): Boolean = try {
            svc.packageManager.getLaunchIntentForPackage(pkg)?.let { svc.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)); true } ?: false
        } catch (_: Throwable) { false }
        override fun pause(ms: Long) { try { Thread.sleep(ms) } catch (_: InterruptedException) {} }
        /** Last fallback: the app's existing screenshot + Gemini vision (his own free key). Off when no key / secure screen. */
        override fun vision(want: String, s: PhoneSense.Screen): Pair<Int, Int>? {
            if (Prefs.apiKey.isBlank()) return null
            val latch = CountDownLatch(1); var bmp: Bitmap? = null
            main.post { svc.screenshot { b -> bmp = b; latch.countDown() } }
            if (!latch.await(5, TimeUnit.SECONDS)) return null
            val b = bmp ?: return null
            return try {
                val sc = (720f / maxOf(b.width, 1)).coerceAtMost(1f)
                val small = Bitmap.createScaledBitmap(b, (b.width * sc).toInt().coerceAtLeast(1), (b.height * sc).toInt().coerceAtLeast(1), true)
                val jpg = ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 70, it) }.toByteArray()
                PhoneSense.parseVisionPoint(PowerPack.vision(PhoneSense.visionPrompt(want), jpg, "You locate UI elements on phone screenshots. Output JSON only.", 120), s.w, s.h)
            } catch (_: Throwable) { null }
        }
    }

    private fun run(tag: String, work: () -> PhoneSense.Outcome, done: (PhoneSense.Outcome) -> Unit) {
        busy = true; lastWant = tag
        thread(name = "smart-hands") {
            val o = try { work() } catch (e: Throwable) { PhoneSense.Outcome(false, why = PhoneSense.Why.NO_SCREEN, line = PhoneSense.blockedLine(PhoneSense.Why.NO_SCREEN, tag)) }
            last = o; busy = false
            main.post { try { done(o) } catch (_: Throwable) {} }
        }
    }

    fun tap(svc: JarvisAccessibilityService, want: String, long: Boolean, done: (PhoneSense.Outcome) -> Unit) {
        if (!inChain) beginTask(false)
        run(want, { PhoneSense.tap(A11y(svc), want, long, mem) }, done)
    }
    fun type(svc: JarvisAccessibilityService, text: String, done: (PhoneSense.Outcome) -> Unit) {
        if (!inChain) beginTask(false)
        run(text, { PhoneSense.type(A11y(svc), text, mem) }, done)
    }
    fun note(o: PhoneSense.Outcome): String = when (o.tier) { null, PhoneSense.Tier.EXACT -> ""; PhoneSense.Tier.FUZZY -> " (milta-julta)"; PhoneSense.Tier.SCROLL -> " (scroll karke mila)"; PhoneSense.Tier.COORD -> " (jagah se dabaya)"; PhoneSense.Tier.VISION -> " (screenshot se dhundha)" }

    fun screenNow(): PhoneSense.Screen? = try { JarvisAccessibilityService.instance?.smartSnapshot()?.first } catch (_: Throwable) { null }

    /**
     * Chain step check (PowerPack): waits for the hands, verifies the step (app opened / tap / type worked), tries recovery
     * (back → reopen the app) once each, then reports. done(ok, line) on the main thread.
     */
    fun afterChainStep(cmd: Cmd, text: String, stepNo: Int, before: PhoneSense.Screen?, done: (Boolean, String?) -> Unit) {
        val svc = JarvisAccessibilityService.instance
        if (svc == null || !PhoneSense.screenStep(cmd)) { done(true, null); return }
        thread(name = "smart-chain") {
            val h = A11y(svc)
            val t0 = System.currentTimeMillis()
            while (busy && System.currentTimeMillis() - t0 < 45_000L) h.pause(250)
            var ok: Boolean; var why: String? = null
            when (cmd) {
                is Cmd.OpenApp -> {
                    val pkg = try { Actions.findApp(cmd.name)?.pkg } catch (_: Throwable) { null }
                    if (pkg == null) ok = true else {
                        chainPkg = pkg
                        ok = PhoneSense.verified(before, h.screen(), expectPkg = pkg) || svc.windowRoot(pkg) != null
                        synchronized(mem) { mem.add("open:$pkg", before?.sig ?: 0, ok) }
                        if (!ok) { h.reopen(pkg); h.pause(2600); ok = PhoneSense.verified(before, h.screen(), expectPkg = pkg) || svc.windowRoot(pkg) != null; synchronized(mem) { mem.add("reopen:$pkg", before?.sig ?: 0, ok) } }
                        if (!ok) why = PhoneSense.blockedLine(PhoneSense.Why.APP, cmd.name)
                    }
                }
                is Cmd.Tap, is Cmd.Type -> {
                    var o = last
                    ok = o?.ok ?: true
                    val tried = HashSet<PhoneSense.Rec>()
                    while (!ok && o?.why != PhoneSense.Why.RISKY && o?.why != PhoneSense.Why.CAP) {
                        val rec = PhoneSense.recovery(tried, chainPkg, mem) ?: break
                        tried.add(rec)
                        when (rec) { PhoneSense.Rec.BACK -> h.back(); PhoneSense.Rec.REOPEN -> h.reopen(chainPkg!!) }
                        h.pause(if (rec == PhoneSense.Rec.BACK) 800 else 2600)
                        o = if (cmd is Cmd.Tap) PhoneSense.tap(h, cmd.text, cmd.long, mem) else PhoneSense.type(h, (cmd as Cmd.Type).text, mem)
                        last = o; ok = o.ok
                    }
                    if (!ok) why = o?.line
                }
                else -> ok = true
            }
            val line = if (ok) null else PhoneSense.chainLine(stepNo, text, why ?: "kuch nahi badla")
            main.post { done(ok, line) }
        }
    }
}
