package com.nishant.jarvis

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * v1.67 ISHA = boss (his Nov 3 2:37–2:40 PM + 3:43/3:46 PM asks): ISHA does every phone action and is the main wake word; JARVIS (coding)
 * and FRIDAY (content) work UNDER her — "ISHA, ek gym website bana" → "Ok sir, JARVIS ko de rahi hu" → JARVIS builds in the background →
 * progress lines → "Sir, website ready hai, dekhoge?" → "open karo". Desk Buddy in portrait too.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class V167IshaBossTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun idle() { val s = shadowOf(Looper.getMainLooper()); s.idleFor(Duration.ofMillis(300)); s.idle() }
    private val said = ArrayList<String>()
    private fun drain(): List<Intent> { val l = ArrayList<Intent>(); while (true) { val i = shadowOf(app).nextStartedActivity ?: break; l.add(i) }; return l }
    private val out = File("/tmp/v167_shots").apply { mkdirs() }

    @Before fun setUp() {
        Prefs.onboarded = true
        Assistant.init(app)
        Prefs.bossMode = true; Prefs.wakeOthers = false
        Persona.set(Persona.EDITH)
        // the full suite shares one JVM: no CodeAssist app project left "active" by other tests (its edit words would catch "reel edit karwao")
        File(app.filesDir, "forge").deleteRecursively(); app.getSharedPreferences("jarvis_v140", 0).edit().clear().commit(); ForgeHub.screenOpen = false
        TaskHub.reset(app); TaskHub.runners.clear(); TaskHub.inline = true; said.clear(); TaskHub.speak = { said.add(it) }
        Assistant.editorTarget = null; Assistant.edithTarget = null; Assistant.sceneTarget = null; Assistant.partsTarget = null; Assistant.pendingFollowUp = null
        PowerPack.chainRunning = false; DeskBuddyGate.open = false
        try { V146J2Translator.state = J2Trans.State() } catch (_: Throwable) {}
        try { if (LangRuntime.mode != Langs.HINGLISH) LangRuntime.mode = Langs.HINGLISH } catch (_: Throwable) {}
        try { ModesAndroid.stop(app, speak = false) } catch (_: Throwable) {}
        repeat(3) { idle() }; drain(); RouteProbe.take(); PersonaGate.newTurn()
    }
    @After fun tearDown() {
        repeat(3) { idle() }
        TaskHub.inline = false; TaskHub.runners.clear(); TaskHub.speak = { l -> try { Assistant.say(l) } catch (_: Throwable) {} }; TaskHub.reset(app)
        Prefs.bossMode = false; Prefs.wakeOthers = false; Persona.set(Persona.JARVIS); Assistant.pendingFollowUp = null; drain()
    }
    private fun fake(target: String = "edith:p_gym", stages: List<String> = listOf("design", "code", "guard")) = TaskHub.Runner { _, _, progress ->
        stages.forEachIndexed { i, s -> progress(20 + i * 25, s) }; target
    }
    private fun run(text: String): List<Intent> { PersonaGate.newTurn(); Assistant.handleText(text, fromVoice = true); val l = ArrayList<Intent>(); repeat(6) { idle(); l.addAll(drain()) }; return l }

    @Test fun bossIsOnByDefaultOnAPhone() {
        // on a real phone the default is ON (only Robolectric starts it OFF so the legacy suites keep pinning the old world)
        assertTrue(IshaBoss.UNDER_ROBOLECTRIC)
        assertTrue(File("src/main/java/com/nishant/jarvis/Prefs.kt").readText().contains("b(\"boss_mode\", !IshaBoss.UNDER_ROBOLECTRIC)"))
    }

    @Test fun version167() {
        assertTrue(AppVersion.CODE >= 83); assertTrue(AppVersion.NAME.startsWith("2."))   // v2.2: version line moved on (V167 pinned 1.67)
        val g = File("build.gradle").readText(); assertTrue(g.contains("versionCode ${AppVersion.CODE}")); assertTrue(g.contains("versionName '${AppVersion.NAME}'"))
        val man = File("src/main/AndroidManifest.xml").readText()
        assertTrue(man.contains("android:name=\".TaskHubService\"") && Regex("TaskHubService\"[^>]*foregroundServiceType=\"dataSync\"").containsMatchIn(man))
        assertFalse(man.contains("android:name=\".IshaDeskBuddyLauncher\""))     // v2.1: Desk Buddy launcher icon removed (ISHA is the one entry)
    }

    // ------------------------------------------------------------------ pure parts
    @Test fun swapIsItsOwnInverse() {
        for (p in listOf(Persona.JARVIS, Persona.FRIDAY, Persona.EDITH)) assertEquals(p, IshaBossCore.swap(IshaBossCore.swap(p)))
        assertEquals(Persona.JARVIS, IshaBossCore.swap(Persona.EDITH)); assertEquals(Persona.FRIDAY, IshaBossCore.swap(Persona.FRIDAY))
    }

    @Test fun followUpParserHinglishAndDevanagari() {
        fun p(t: String, job: Boolean = true, model: Boolean = false) = IshaBossCore.parse(t, job, model)
        for (t in listOf("open karo", "haan open karo", "website kholo", "haan dikhao", "isko open kar do", "website open karo sir", "ओपन करो", "वेबसाइट खोलो", "हाँ दिखाओ"))
            assertEquals(t, IshaBossCore.Follow.Open(1), p(t))
        assertEquals(IshaBossCore.Follow.Open(1), p("preview dikhao")); assertEquals(IshaBossCore.Follow.Open(1), p("प्रीव्यू दिखाओ"))
        assertEquals(IshaBossCore.Follow.Open(2), p("website ka code dikhao"))
        for (t in listOf("color badlo", "website ka color blue karo", "background black kar do", "isme ek contact button add karo", "रंग बदलो", "heading bada karo"))
            assertTrue(t, p(t) is IshaBossCore.Follow.Edit)
        for (t in listOf("link bhejo", "website ka link bhej do", "link whatsapp pe share karo", "लिंक भेजो")) assertEquals(t, IshaBossCore.Follow.Share, p(t))
        for (t in listOf("website band karo", "preview band kar do", "वेबसाइट बंद करो")) assertEquals(t, IshaBossCore.Follow.Close, p(t))
        assertEquals(IshaBossCore.Follow.Install, p("app install karo")); assertEquals(IshaBossCore.Follow.Install, p("ऐप इंस्टॉल करो"))
        for (t in listOf("isko AR mein dikhao", "kamre mein dikhao", "car ko kamre mein dikhao", "इसको एआर में दिखाओ", "कमरे में दिखाओ")) assertEquals(t, IshaBossCore.Follow.Ar, p(t, job = false, model = true))
        assertEquals(IshaBossCore.Follow.Status(Persona.JARVIS), p("JARVIS kya kar raha hai", job = false))
        assertEquals(IshaBossCore.Follow.Status(Persona.JARVIS), p("जार्विस क्या कर रहा है", job = false))
        assertEquals(IshaBossCore.Follow.Status(null), p("website kitna hua"))
        assertEquals(IshaBossCore.Follow.Cancel, p("JARVIS ka kaam rok do"))
        // never hijacks his normal phone commands
        for (t in listOf("whatsapp kholo", "youtube open karo", "camera kholo", "app ka colour blue kar", "screen brightness badlo", "Rahul ko msg bhejo", "torch on karo", "video edit karo", "theme orange kar"))
            assertNull(t, p(t))
        assertNull(p("open karo", job = false))     // nothing ready → the normal routers take it
        assertNull(p("kamre mein dikhao", job = false, model = false))
    }

    @Test fun hubLines() {
        val j = TaskHubCore.Job("j1", TaskHubCore.Kind.WEBSITE, "gym website", TaskHubCore.State.RUNNING, 40)
        assertTrue(TaskHubCore.startLine(TaskHubCore.Kind.WEBSITE, 0).startsWith("Ok sir, JARVIS ko de rahi hu."))
        assertTrue(TaskHubCore.startLine(TaskHubCore.Kind.WEBSITE, 0).contains("JARVIS background mein website bana raha hai"))
        assertTrue(TaskHubCore.startLine(TaskHubCore.Kind.IMAGE, 1).contains("FRIDAY") && TaskHubCore.startLine(TaskHubCore.Kind.IMAGE, 1).contains("bana rahi hai"))
        assertEquals("Sir, JARVIS ne design soch liya, ab code likh raha hai.", TaskHubCore.progressLine(j, "design"))
        assertEquals("Sir, website ready hai, dekhoge?", TaskHubCore.doneLine(j))
        assertTrue(TaskHubCore.statusLine(listOf(j), Persona.JARVIS).contains("JARVIS pe kaam chal raha hai"))
        assertTrue(TaskHubCore.statusLine(emptyList(), Persona.FRIDAY).contains("FRIDAY abhi free hai"))
        val back = TaskHubCore.decode(TaskHubCore.encode(listOf(j.copy(target = "edith:x", state = TaskHubCore.State.DONE))))
        assertEquals(1, back.size); assertEquals("edith:x", back[0].target); assertEquals(TaskHubCore.State.DONE, back[0].state)
        assertEquals("check", TaskHubCore.stageOf("guard")); assertEquals("design", TaskHubCore.stageOf("design"))
    }

    // ------------------------------------------------------------------ role routing
    @Test fun phoneActionsAreIshas() {
        for (t in listOf("torch on karo", "WhatsApp kholo", "alarm 6 baje laga do", "volume badha do", "ISHA, torch on karo", "ईशा टॉर्च ऑन करो")) {
            val h = PersonaGate.check(IshaAlias.toEdith(t))
            assertTrue("$t → ${h?.owner}", h == null || h.owner == Persona.EDITH)
        }
        run("torch on karo")
        assertEquals(Persona.EDITH, Prefs.persona)
        assertTrue(said.none { it.contains("JARVIS ko de rahi") })
        // the old role map is untouched on disk: ISHA plays the phone role through the one swap
        assertEquals(Persona.JARVIS, RoleBook.owner(RoleBook.Cat.PHONE, McuStore.roles))
        assertEquals(Persona.EDITH, IshaBoss.personaMap(McuStore.roles)[RoleBook.Cat.PHONE])
        assertEquals(Persona.JARVIS, IshaBoss.personaMap(McuStore.roles)[RoleBook.Cat.CODING])
        assertEquals(Persona.FRIDAY, IshaBoss.personaMap(McuStore.roles)[RoleBook.Cat.CONTENT])
    }

    @Test fun websiteGoesToJarvisInTheBackgroundIshaStays() {
        TaskHub.runners[TaskHubCore.Kind.WEBSITE] = fake()
        val started = run("ISHA, ek gym website bana")
        assertEquals("ISHA stays on screen", Persona.EDITH, Prefs.persona)
        assertTrue("no builder screen jump: $started", started.none { it.component?.className?.endsWith("EdithActivity") == true })
        val j = TaskHub.jobs(app).last()
        assertEquals(TaskHubCore.Kind.WEBSITE, j.kind); assertEquals(Persona.JARVIS, j.owner); assertTrue(j.request.contains("gym website"))
        assertTrue(said.toString(), said.first().contains("JARVIS ko de rahi hu") || said.first().contains("JARVIS ko bol diya") || said.first().contains("usko de rahi hu"))
        assertTrue(said.toString(), said.any { it.contains("JARVIS ne design soch liya") })
        assertTrue(said.toString(), said.any { it.contains("hacker check") })
        assertEquals("Sir, website ready hai, dekhoge?", said.last())
        assertEquals(TaskHubCore.State.DONE, TaskHub.jobs(app).last().state)
        // "open karo" → the result (JARVIS's builder, preview tab)
        val o = run("open karo")
        val ed = o.firstOrNull { it.component?.className?.endsWith("EdithActivity") == true }
        assertNotNull("open karo → $o", ed); assertEquals("p_gym", ed!!.getStringExtra(EdithActivity.EXTRA_PROJECT)); assertEquals(1, ed.getIntExtra(EdithActivity.EXTRA_TAB, -1))
        assertTrue(TaskHub.jobs(app).last().opened)
    }

    @Test fun devanagariAndJarvisByNameAlsoDelegate() {
        TaskHub.runners[TaskHubCore.Kind.WEBSITE] = fake()
        run("ईशा एक जिम वेबसाइट बना दो")
        assertEquals(1, TaskHub.jobs(app).size); assertEquals(Persona.EDITH, Prefs.persona)
        TaskHub.reset(app); said.clear()
        run("JARVIS ek portfolio website banao")
        assertEquals(1, TaskHub.jobs(app).size); assertEquals(Persona.JARVIS, TaskHub.jobs(app)[0].owner); assertEquals(Persona.EDITH, Prefs.persona)
    }

    @Test fun reelAndImageGoToFriday() {
        val h = PersonaGate.check("reel edit karo")
        assertNotNull(h); assertEquals(Persona.FRIDAY, h!!.owner)
        val st = run("FRIDAY se reel edit karwao")
        assertEquals(Persona.EDITH, Prefs.persona)
        assertTrue(st.toString(), st.any { it.component?.className?.endsWith("AutoEditActivity") == true })
        TaskHub.runners[TaskHubCore.Kind.IMAGE] = fake("creation:i1", listOf("prompt", "draw"))
        run("ek sher ki image banao")
        val j = TaskHub.jobs(app).lastOrNull()
        assertNotNull(said.toString(), j); assertEquals(TaskHubCore.Kind.IMAGE, j!!.kind); assertEquals(Persona.FRIDAY, j.owner)
        assertEquals("Sir, FRIDAY ne image bana di, dekhoge?", said.last()); assertEquals(Persona.EDITH, Prefs.persona)
    }

    @Test fun jarvisWakeOrNameAnsweredByIsha() {
        TaskHub.inline = false
        val gate = CountDownLatch(1)
        TaskHub.runners[TaskHubCore.Kind.WEBSITE] = TaskHub.Runner { _, _, p -> p(45, "code"); gate.await(5, TimeUnit.SECONDS); "edith:p2" }
        TaskHub.delegate(app, TaskHubCore.Kind.WEBSITE, "cafe website")
        Thread.sleep(150)
        run("JARVIS kya kar raha hai")
        assertTrue(RouteProbe.peek().toString(), RouteProbe.peek().contains("tool:isha_status") || Assistant.log.joinToString("\n") { it.text }.contains("JARVIS pe kaam chal raha hai"))
        gate.countDown()
    }

    @Test fun backgroundJobSurvivesActivityDestroy() {
        TaskHub.inline = false
        val gate = CountDownLatch(1)
        TaskHub.runners[TaskHubCore.Kind.WEBSITE] = TaskHub.Runner { _, _, p -> p(30, "design"); gate.await(10, TimeUnit.SECONDS); p(70, "code"); "edith:p_bg" }
        val ctl = Robolectric.buildActivity(MainActivity::class.java).setup()
        TaskHub.delegate(ctl.get(), TaskHubCore.Kind.WEBSITE, "gym website")
        assertEquals(TaskHubService::class.java.name, shadowOf(app).nextStartedService?.component?.className)   // foreground service keeps it alive
        ctl.pause().stop().destroy()                                                                          // he minimises / the screen dies
        assertTrue(TaskHub.running(app).isNotEmpty())
        gate.countDown()
        val t0 = System.currentTimeMillis()
        while (TaskHub.jobs(app).last().state != TaskHubCore.State.DONE && System.currentTimeMillis() - t0 < 8000) { Thread.sleep(50); idle() }
        repeat(3) { idle() }
        assertEquals(TaskHubCore.State.DONE, TaskHub.jobs(app).last().state)
        assertEquals("edith:p_bg", TaskHub.jobs(app).last().target)
        assertEquals("Sir, website ready hai, dekhoge?", TaskHub.lastLine)
    }

    @Test fun failsLoudWithTheReason() {
        TaskHub.runners[TaskHubCore.Kind.WEBSITE] = TaskHub.Runner { _, _, _ -> throw NetError(-1, "no key") }
        run("ISHA ek gym website bana")
        val j = TaskHub.jobs(app).last()
        assertEquals(TaskHubCore.State.FAILED, j.state); assertTrue(j.error, j.error.contains("key", true))
        assertTrue(said.last(), said.last().startsWith("Sir, JARVIS ka kaam ruk gaya:"))
    }

    @Test fun websiteVoiceFollowUps() {
        TaskHub.runners[TaskHubCore.Kind.WEBSITE] = fake()
        TaskHub.runners[TaskHubCore.Kind.SITE_EDIT] = fake(stages = listOf("code"))
        run("ISHA ek gym website bana")
        said.clear()
        run("color blue karo")
        val e = TaskHub.jobs(app).last()
        assertEquals(TaskHubCore.Kind.SITE_EDIT, e.kind); assertEquals("edith:p_gym", e.target)
        assertEquals("Sir, website mein badlav ho gaya, dekhoge?", said.last())
        assertTrue(run("preview dikhao").any { it.getIntExtra(EdithActivity.EXTRA_TAB, -1) == 1 })
        RouteProbe.take(); run("link bhejo"); assertTrue(RouteProbe.peek().contains("tool:isha_share_link"))
        assertTrue(Assistant.log.joinToString("\n") { it.text }, Assistant.log.joinToString("\n") { it.text }.contains("publish nahi hui"))
        RouteProbe.take(); run("website band karo"); assertTrue(RouteProbe.peek().contains("tool:isha_close"))
        RouteProbe.take(); run("website publish karo"); assertTrue(RouteProbe.peek().toString(), RouteProbe.peek().contains("tool:site_publish"))
        assertEquals(Persona.EDITH, Prefs.persona)
    }

    @Test fun arViewerFromVoice() {
        val m = Creations.new(Creation.KIND_MODEL, "car", "car"); m.glb.writeBytes(ByteArray(64) { 1 })
        val st = run("isko AR mein dikhao")
        val i = st.firstOrNull { it.component?.className?.endsWith("Model3DActivity") == true }
        assertNotNull(st.toString(), i); assertTrue(i!!.getBooleanExtra(Model3DActivity.EXTRA_AR, false)); assertEquals(m.id, i.getStringExtra(Model3DActivity.EXTRA_ID))
        assertTrue(Assistant.log.joinToString("\n") { it.text }, Assistant.log.joinToString("\n") { it.text }.contains("ARCore nahi") || Assistant.log.joinToString("\n") { it.text }.contains("kamre mein"))
        Creations.delete(m)
    }

    @Test fun ishaIsTheMainWake() {
        val s = WakeV134Prefs.settings()
        assertTrue(s.ishaMain); assertFalse(s.othersToo)
        for (t in listOf("isha torch on karo", "hey isha", "ISHA", "ईशा टॉर्च ऑन करो", "हे इशा", "eesha whatsapp kholo"))
            assertEquals(t, Persona.EDITH, (WakeStrict.check(listOf(t), s) as? WakeStrict.Result.Wake)?.persona)
        for (t in listOf("hey jarvis torch on", "jarvis", "friday reel edit karo")) assertTrue(t, WakeStrict.check(listOf(t), s) is WakeStrict.Result.Discard)
        assertEquals(Persona.EDITH, WakeWord.detectOne("hey isha torch on")?.persona)   // the name parser (after the WakeStrict gate)
        Prefs.wakeOthers = true
        val s2 = WakeV134Prefs.settings()
        assertEquals(Persona.JARVIS, (WakeStrict.check(listOf("hey jarvis torch on"), s2) as? WakeStrict.Result.Wake)?.persona)
        assertEquals(Persona.FRIDAY, (WakeStrict.check(listOf("friday reel edit karo"), s2) as? WakeStrict.Result.Wake)?.persona)
        // a JARVIS wake in boss mode still lands on ISHA (she routes the job)
        Persona.route(Persona.JARVIS); assertEquals(Persona.EDITH, Prefs.persona)
        Prefs.bossMode = false; assertTrue(WakeV134Prefs.settings().jarvisOnly && !WakeV134Prefs.settings().ishaMain)
    }

    @Test fun migrationAndPrompt() {
        Persona.set(Persona.JARVIS); Prefs.bossMigrated = false
        IshaBoss.migrate(app); assertEquals(Persona.EDITH, Prefs.persona); assertTrue(Prefs.bossMigrated)
        Persona.set(Persona.JARVIS); IshaBoss.migrate(app); assertEquals("only once", Persona.EDITH, Prefs.persona)   // v2.1: JARVIS resolves to ISHA
        assertTrue(Persona.basePromptLine(Persona.EDITH).contains("boss")); assertTrue(Persona.basePromptLine(Persona.JARVIS).contains("coder"))
        assertTrue(McuStyle.character(Persona.EDITH).contains("boss")); assertTrue(McuStyle.character(Persona.JARVIS).contains("coding"))
        // user-visible coding screens say JARVIS now (ids stay "edith")
        val src = File("src/main/java/com/nishant/jarvis/EdithActivity.kt").readText()
        assertFalse(Regex("\"[^\"\\n]*\\bISHA\\b[^\"\\n]*\"").containsMatchIn(src))
        assertTrue(HomeRegistry.ALL.first { it.id == "edith" }.title.contains("JARVIS"))
    }

    @Test fun bossModeOffKeepsTheOldWorld() {
        Prefs.bossMode = false
        assertFalse(IshaBoss.active())
        TaskHub.runners[TaskHubCore.Kind.WEBSITE] = fake()
        run("ISHA, ek gym website bana")
        assertTrue(TaskHub.jobs(app).isEmpty())
    }

    // ------------------------------------------------------------------ screenshots from the app's own views
    private fun panelShot(name: String, j: TaskHubCore.Job?, say: String, isha: String): File {
        val w = 1080; val h = 1500
        val root = LinearLayout(app).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(5, 8, 18)); setPadding(48, 60, 48, 40) }
        root.addView(TextView(app).apply { text = "💜 ISHA"; textSize = 26f; setTextColor(Color.rgb(216, 180, 254)); typeface = android.graphics.Typeface.DEFAULT_BOLD })
        root.addView(TextView(app).apply { text = "Boss · phone, baat-cheet · JARVIS + FRIDAY uske under"; textSize = 13f; setTextColor(Color.argb(170, 230, 230, 240)) })
        if (isha.isNotBlank()) root.addView(TextView(app).apply { text = isha; textSize = 15f; setTextColor(Color.WHITE); setPadding(40, 30, 40, 30)
            background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = 36f; setColor(Color.argb(90, 124, 58, 237)) } },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = 40; bottomMargin = 30 })
        val p = TeamPanel(app); p.bind(j, say); root.addView(p, LinearLayout.LayoutParams(-1, -2))
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); root.layout(0, 0, w, h)
        val used = (0 until root.childCount).maxOf { root.getChildAt(it).bottom } + 40
        val full = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); root.draw(Canvas(full))
        val b = Bitmap.createBitmap(full, 0, 0, w, used.coerceIn(200, h))
        val f = File(out, name); FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return f
    }

    @Test @Config(qualifiers = "w360dp-h800dp-port-xxhdpi") fun rendersTeamPanel() {
        val run = TaskHubCore.Job("j1", TaskHubCore.Kind.WEBSITE, "ek gym website bana", TaskHubCore.State.RUNNING, 45, "design")
        val a = panelShot("handoff.png", run, TaskHubCore.progressLine(run, "design"), "Tum: “ISHA, ek gym website bana”\nISHA: " + TaskHubCore.startLine(TaskHubCore.Kind.WEBSITE, 0))
        val done = run.copy(state = TaskHubCore.State.DONE, pct = 100, target = "edith:p_gym")
        val b = panelShot("ready.png", done, "Sir, website ready hai, dekhoge?", "ISHA: Sir, website ready hai, dekhoge?\nTum: “open karo”")
        val c = panelShot("roles.png", null, "", "Tum: “JARVIS kya kar raha hai?”\nISHA: " + TaskHubCore.statusLine(emptyList(), Persona.JARVIS))
        for (f in listOf(a, b, c)) assertTrue(f.length() > 5000)
        val p = TeamPanel(app); p.bind(done, ""); var opened = -1; p.onOpen = { _, tab -> opened = tab }
        val btns = ((p.getChildAt(p.childCount - 1) as LinearLayout).getChildAt(3) as LinearLayout)
        assertEquals(2, btns.childCount); btns.getChildAt(0).performClick(); assertEquals(1, opened)
    }

    // ------------------------------------------------------------------ 3:43 PM "sidhe mai bhi bna": Desk Buddy portrait + landscape + reverse
    @Test @Config(qualifiers = "w360dp-h800dp-port-xhdpi") fun deskBuddyPortrait() {
        val man = File("src/main/AndroidManifest.xml").readText()
        val decl = Regex("<activity android:name=\"\\.DeskBuddyActivity\"[^>]*>").find(man)!!.value
        assertTrue(decl, decl.contains("android:screenOrientation=\"fullSensor\""))
        for (k in listOf("orientation", "screenSize", "smallestScreenSize", "screenLayout")) assertTrue(decl, Regex("configChanges=\"[^\"]*\\b$k\\b").containsMatchIn(decl))
        Persona.set(Persona.JARVIS)
        val ctl = Robolectric.buildActivity(DeskBuddyActivity::class.java).setup()
        val a = ctl.get(); idle()
        assertEquals(android.content.res.Configuration.ORIENTATION_PORTRAIT, a.resources.configuration.orientation)
        val disp = org.robolectric.shadows.ShadowDisplay.getDefaultDisplay()
        for (r in listOf(android.view.Surface.ROTATION_0, android.view.Surface.ROTATION_180, android.view.Surface.ROTATION_90, android.view.Surface.ROTATION_270)) {
            shadowOf(disp).setRotation(r); a.syncRotation(); assertEquals(r, a.analysisRotation)
        }
        shadowOf(disp).setRotation(android.view.Surface.ROTATION_0); val brain0 = a.brain
        a.onConfigurationChanged(a.resources.configuration); assertTrue(brain0 === a.brain)
        val w = 720; val h = 1600
        a.view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); a.view.layout(0, 0, w, h)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        a.view.frameSource = { DeskBuddy.Frame(0f, 0f, 1f, DeskBuddy.Mood.HAPPY, 0f, 0L, 1f) to DeskBuddyPainter.Hud("3:52 PM  ·  28°  ·  ⏰ 6:00 AM", camera = true, glow = 0.8f, glowAngle = 40f, density = 2f) }
        a.view.draw(Canvas(b))
        fun purple(c: Int) = Color.blue(c) > 150 && Color.red(c) > 90 && Color.green(c) < Color.blue(c)
        val gap = (w * 0.2f).toInt(); val cy = (h * 0.40f).toInt()
        assertTrue(purple(b.getPixel(w / 2 - gap, cy - 40))); assertTrue(purple(b.getPixel(w / 2 + gap, cy - 40)))   // eyes side by side
        assertFalse(purple(b.getPixel(w / 2, cy - 40)))
        FileOutputStream(File(out, "deskbuddy_portrait.png")).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        ctl.pause().stop().destroy()
    }
}
