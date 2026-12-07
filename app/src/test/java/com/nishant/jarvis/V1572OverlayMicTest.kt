package com.nishant.jarvis

import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * v1.57.2 — his Nov 1 7:42 PM report: overlay tap → mic on, nothing heard, ONLY when JARVIS was not open / recently active.
 * Android 11+ while-in-use rule for the microphone (see [MicGate]). These tests pin the decision logic and the wiring.
 */
class V1572OverlayMicTest {

    @Before fun reset() { MicGate.resetForTests() }
    @After fun after() { MicGate.resetForTests() }

    private fun read(rel: String): String =
        listOf(rel, "app/$rel").map { File(it) }.first { it.exists() }.readText()
    private val manifest by lazy { read("src/main/AndroidManifest.xml") }
    private val assistant by lazy { read("src/main/java/com/nishant/jarvis/Assistant.kt") }
    private val service by lazy { read("src/main/java/com/nishant/jarvis/JarvisService.kt") }
    private val tramp by lazy { read("src/main/java/com/nishant/jarvis/MicTrampolineActivity.kt") }
    private fun cut(src: String, from: String, len: Int = 3000): String { val i = src.indexOf(from); assertTrue(from, i >= 0); return src.substring(i, minOf(src.length, i + len)) }

    private fun inp(origin: String = "manual", gated: Boolean = false, visible: Boolean = false, running: Boolean = false, wiu: Boolean = false,
                    overlay: Boolean = true, inFlight: Boolean = false, sdk: Int = 34) =
        MicGate.In(sdk, origin, gated, visible, running, wiu, overlay, inFlight)

    // ------------------------------------------------------------------ manifest
    @Test fun manifestMicServiceTypeAndPermissions() {
        val svc = cut(manifest, "android:name=\".JarvisService\"", 300)
        assertTrue(svc.contains("android:foregroundServiceType=\"microphone\""))
        for (p in listOf("RECORD_AUDIO", "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_MICROPHONE", "SYSTEM_ALERT_WINDOW"))
            assertTrue(p, manifest.contains("<uses-permission android:name=\"android.permission.$p\" />"))
        assertTrue(service.contains("startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)"))
    }

    @Test fun manifestTrampolineIsInvisibleAndOutOfRecents() {
        val a = cut(manifest, "android:name=\".MicTrampolineActivity\"", 500).substringBefore("/>")
        for (s in listOf("android:exported=\"false\"", "android:excludeFromRecents=\"true\"", "android:noHistory=\"true\"",
                "android:taskAffinity=\"com.nishant.jarvis.mic\"", "android:theme=\"@style/Theme.Jarvis.Trampoline\"")) assertTrue(s, a.contains(s))
        val theme = cut(read("src/main/res/values/themes.xml"), "name=\"Theme.Jarvis.Trampoline\"", 800).substringBefore("</style>")
        assertTrue(theme.contains("parent=\"@android:style/Theme.Translucent.NoTitleBar\""))
        assertTrue(theme.contains("<item name=\"android:windowAnimationStyle\">@null</item>"))
        assertTrue(theme.contains("<item name=\"android:backgroundDimEnabled\">false</item>"))
    }

    // ------------------------------------------------------------------ the decision (his exact cases)
    @Test fun coldApp_overlayTap_goesThroughTrampoline() {
        // swiped from recents / killed: service not running, nothing on screen
        assertEquals(MicGate.Route.TRAMPOLINE, MicGate.route(inp(running = false)))
        // service brought back from the background (accessibility rebind / sticky restart / boot): running, but no real mic
        assertEquals(MicGate.Route.TRAMPOLINE, MicGate.route(inp(running = true, wiu = false)))
        assertEquals(MicGate.Route.TRAMPOLINE, MicGate.route(inp(origin = "overlay", running = true)))
        assertEquals(MicGate.Route.TRAMPOLINE, MicGate.route(inp(origin = "followup", running = true)))
    }

    @Test fun activeApp_orPromotedService_listensDirectly_noTrampoline() {
        assertEquals(MicGate.Route.DIRECT, MicGate.route(inp(visible = true)))                     // in-app mic button
        assertEquals(MicGate.Route.DIRECT, MicGate.route(inp(running = true, wiu = true)))         // "app background mai active ho to sun leta hai"
        assertEquals(MicGate.Route.DIRECT, MicGate.route(inp(origin = "wake", running = true)))    // wake loop untouched
        assertEquals(MicGate.Route.DIRECT, MicGate.route(inp(sdk = 29)))                          // Android 10: no while-in-use rule
        assertEquals(MicGate.Route.DIRECT, MicGate.route(inp(overlay = false)))                   // no overlay permission: old path
    }

    @Test fun noLoop_noDoubleStart() {
        assertEquals(MicGate.Route.DIRECT, MicGate.route(inp(gated = true)))                       // the trampoline's own listen
        assertEquals(MicGate.Route.DIRECT, MicGate.route(inp(inFlight = true)))                    // second tap while one is in flight
        MicGate.trampolineLaunched(10_000)
        assertTrue(MicGate.inFlight(10_500)); assertFalse(MicGate.inFlight(10_000 + MicGate.IN_FLIGHT_MS + 1))
        MicGate.trampolineDone(); assertFalse(MicGate.inFlight(10_600))
    }

    @Test fun promotionState() {
        MicGate.onPromoted(ok = true, visible = false, exempt = false, now = 1)       // background start: runs, but mic silent
        assertFalse(MicGate.serviceWhileInUse)
        assertEquals(MicGate.Route.TRAMPOLINE, MicGate.route(inp(running = true, wiu = MicGate.serviceWhileInUse)))
        var called = 0; var got: Boolean? = null
        MicGate.awaitPromotion { called++; got = it }
        MicGate.onPromoted(ok = true, visible = true, exempt = false, now = 2)        // from the trampoline (on screen)
        assertTrue(MicGate.serviceWhileInUse); assertEquals(1, called); assertEquals(true, got)
        MicGate.onPromoted(ok = true, visible = false, exempt = false, now = 3)       // a later background refresh keeps it
        assertTrue(MicGate.serviceWhileInUse); assertEquals(1, called)                 // waiter fired exactly once
        assertEquals(MicGate.Route.DIRECT, MicGate.route(inp(running = true, wiu = MicGate.serviceWhileInUse)))
        MicGate.onServiceGone(); assertFalse(MicGate.serviceWhileInUse)
        MicGate.onPromoted(ok = true, visible = false, exempt = true, now = 4)        // notification "listen" action = exemption
        assertTrue(MicGate.serviceWhileInUse)
        MicGate.markMuted("test"); assertFalse(MicGate.serviceWhileInUse)
        var failed: Boolean? = null; MicGate.awaitPromotion { failed = it }
        MicGate.onPromoted(ok = false, visible = false, exempt = false, now = 5)      // Android 14 refused → trampoline still listens
        assertEquals(false, failed)
    }

    @Test fun activityCounter() {
        assertFalse(MicGate.appVisible()); MicGate.onActivityStarted(); assertTrue(MicGate.appVisible())
        MicGate.onActivityStopped(); MicGate.onActivityStopped(); assertFalse(MicGate.appVisible()); assertEquals(0, MicGate.startedActivities)
    }

    @Test fun silenceRetryOnlyForTheMutedMicCase() {
        assertTrue(MicGate.silentRetry(34, "manual", 6, false, 0f, false, 0, true))      // rms 0.00 = Android muted us
        assertTrue(MicGate.silentRetry(34, "overlay", 7, false, 0.01f, false, 0, true))
        assertFalse(MicGate.silentRetry(34, "manual", 6, false, 0f, false, 1, true))     // once per tap
        assertFalse(MicGate.silentRetry(34, "manual", 6, false, 0.3f, false, 0, true))   // real room noise → he just didn't talk
        assertFalse(MicGate.silentRetry(34, "manual", 6, true, 0f, false, 0, true))      // something was heard
        assertFalse(MicGate.silentRetry(34, "manual", 6, false, 0f, true, 0, true))      // app on screen
        assertFalse(MicGate.silentRetry(34, "followup", 6, false, 0f, false, 0, true))   // quiet follow-up = normal sleep
        assertFalse(MicGate.silentRetry(34, "wake", 6, false, 0f, false, 0, true))
        assertFalse(MicGate.silentRetry(34, "manual", 5, false, 0f, false, 0, true))     // client error: handoff retry handles it
        assertFalse(MicGate.silentRetry(29, "manual", 6, false, 0f, false, 0, true))
    }

    // ------------------------------------------------------------------ wiring
    @Test fun listenNowRoutesThroughGateFirst() {
        val l = cut(assistant, "fun listenNow(withChirp: Boolean = true, origin: String = \"manual\", gated: Boolean = false)", 4000)
        val gate = l.indexOf("MicGate.route(MicGate.In(")
        assertTrue(gate > 0)
        assertTrue(gate < l.indexOf("listenOrigin = origin"))
        assertTrue(gate < l.indexOf("stopRecognizer()"))
        assertTrue(l.contains("MicTrampolineActivity.launch(app, origin, withChirp, hold = false)) return@post"))
        assertTrue(l.contains("JarvisService.running, MicGate.serviceWhileInUse"))
        assertTrue(l.contains("MicGate.inFlight(gateNow)"))
        assertTrue(l.contains("if (!gated) MicGate.retriesThisTap = 0"))
    }

    @Test fun trampolinePromotesThenListensThenFinishes() {
        val resume = cut(tramp, "override fun onResume()", 1200)
        assertTrue(resume.contains("MicGate.awaitPromotion(waiter)"))
        assertTrue(resume.indexOf("MicGate.awaitPromotion(waiter)") < resume.indexOf("JarvisService.promote(this)"))
        assertTrue(resume.contains("h.postDelayed(timeout, MicGate.PROMOTE_WAIT_MS)"))
        assertTrue(resume.contains("if (promoted || finished) return"))                 // one promotion per trampoline
        val l = cut(tramp, "private fun listenThenMaybeFinish()", 900)
        assertTrue(l.contains("if (listened || finished) return"))                     // listens exactly once
        assertTrue(l.contains("Assistant.listenNow(withChirp = chirp, origin = origin, gated = true)"))
        assertTrue(l.contains("finishQuiet()"))
        val f = cut(tramp, "private fun finishQuiet()", 500)
        assertTrue(f.contains("finish()")); assertTrue(f.contains("MicGate.trampolineDone()"))
        assertTrue(tramp.contains("FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE"))
        assertTrue(tramp.contains("h.postDelayed(holdEnd, MicGate.HOLD_MAX_MS)"))
        assertTrue(tramp.contains("FLAG_ACTIVITY_NO_ANIMATION"))
    }

    @Test fun serviceRecordsWhetherTheMicIsReal() {
        val p = cut(service, "ACTION_PROMOTE -> {", 900)
        assertTrue(p.contains("val ok = goForeground()"))
        assertTrue(p.contains("MicGate.onPromoted(ok, askedWhileVisible(now), exempt = false, now = now)"))
        assertTrue(p.contains("if (!wasRunning) { markRunning(); applySettings(); Assistant.wakeUpLoop() }"))
        val promote = cut(service, "fun promote(ctx: Context)", 400)
        assertFalse("promote never flips his wake-word / service setting", promote.contains("serviceWanted"))
        assertTrue(promote.contains("ACTION_PROMOTE"))
        assertTrue(cut(service, "override fun onDestroy()", 1400).contains("MicGate.onServiceGone()"))
        assertTrue(service.contains("MicGate.onPromoted(fgOk, askedWhileVisible(System.currentTimeMillis()), exempt = false"))
        assertTrue(read("src/main/java/com/nishant/jarvis/JarvisApp.kt").contains("registerActivityLifecycleCallbacks"))
    }

    @Test fun silentRetryWiredBeforeHandoffRetry_andLiveLineOnlyOnRealAudio() {
        val e = cut(assistant, "private fun handleCommandError(error: Int)", 4000)
        val sr = e.indexOf("MicGate.silentRetry(")
        assertTrue(sr > 0); assertTrue(sr < e.indexOf("MicHandoff.retryCommand("))
        assertTrue(sr > e.indexOf("VoiceFlow.rescueOnError("))                         // his words already seen → never retried away
        assertTrue(e.contains("MicTrampolineActivity.launch(app, listenOrigin, false, hold = true)) return"))
        assertTrue(assistant.contains("if (m == Mode.COMMAND && rms >= MicGate.LIVE_RMS && cmdMaxRms < MicGate.LIVE_RMS) { try { JarvisHud.micLive() }"))
        assertTrue(read("src/main/java/com/nishant/jarvis/JarvisHud.kt").contains("view?.greet(MicGate.LIVE_TEXT"))
        assertEquals("Sun raha hu…", MicGate.LIVE_TEXT)
    }

    @Test fun earlierFixesStillInPlace() {
        // v1.57.1 echo guard heal + v1.50 overlay session + v1.49.1 hand-off are untouched
        val l = cut(assistant, "fun listenNow(", 5000)
        assertTrue(l.contains("speechCut(\"naya listen\")"))
        assertTrue(l.contains("if (origin == \"overlay\") OverlaySession.m.listening()"))
        assertTrue(l.contains("commandPending = true"))
        assertTrue(assistant.contains("if (wakeMachine.speaking && utteranceDone.isEmpty()) speechCut(\"wake loop\")"))
    }

    @Test fun version() { assertTrue(AppVersion.NAME >= "1.57.2"); assertTrue(AppVersion.CODE >= 65) }   // v1.57.3 hotfix keeps this green
}
