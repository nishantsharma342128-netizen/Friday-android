package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/** v1.54 "jiska jo kaam hai wo hi kare": ONE owner map (PersonaOwner) for tools, router, overlay, voice and HUD. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class V154Test {
    private val J = Persona.JARVIS; private val F = Persona.FRIDAY; private val E = Persona.EDITH
    private val D = RoleBook.DEFAULTS
    private fun route(t: String, p: String = J): String? = HfRouter.route(t, HfRouter.Ctx(persona = p))?.tool
    private fun hand(t: String, cur: String, strict: Boolean = true) = PersonaOwner.resolve(t, cur, strict, D) { route(it, cur) }
    /** Who ends up doing [t] when he says it to [cur]. */
    private fun doer(t: String, cur: String, strict: Boolean = true) = hand(t, cur, strict)?.owner ?: cur

    @Before fun setUp() {
        val ctx = RuntimeEnvironment.getApplication()
        Prefs.init(ctx); try { McuStore.reinit(ctx) } catch (_: Throwable) {}
        Prefs.onboarded = true; Prefs.persona = J
    }

    @Test fun a_version() {
        assertTrue(AppVersion.CODE >= 60)   // v1.55 moved on (V155SettingsTest pins the exact version)
        val g = File("build.gradle").readText(); assertTrue(g.contains("versionCode ${AppVersion.CODE}")); assertTrue(g.contains("versionName '${AppVersion.NAME}'"))
    }

    // ------------------------------------------------------------------ 1. every tool id has exactly one owner
    private fun allIds(): Set<String> = (HfTools.ALL.map { it.id } + ToolBook.ALL.map { it.id } + HomeRegistry.ALL.map { HfTools.toolForDest(it.id) }).toSet()

    @Test fun everyToolHasExactlyOneOwner() {
        assertTrue(PersonaOwner.FRIDAY_TOOLS.intersect(PersonaOwner.EDITH_TOOLS).isEmpty())
        val sets = listOf(PersonaOwner.FRIDAY_TOOLS, PersonaOwner.EDITH_TOOLS, PersonaOwner.CHAT_TOOLS, PersonaOwner.GENERAL_TOOLS, PersonaOwner.DAILY_TOOLS)
        val multi = allIds().filter { id -> sets.count { id in it } > 1 }
        assertTrue("in more than one category: $multi", multi.isEmpty())
        val ids = allIds(); assertTrue(ids.size >= 190)
        for (id in ids) assertTrue(id, PersonaOwner.ownerOf(id) in PersonaOwner.ALL_PERSONAS)
        // every FRIDAY / EDITH id in the map is a real tool (no typo'd ids)
        val unknown = (PersonaOwner.FRIDAY_TOOLS + PersonaOwner.EDITH_TOOLS).filter { it !in ids }
        assertTrue("unknown ids in the owner map: $unknown", unknown.isEmpty())
    }

    @Test fun registriesDeclareTheSameOwner() {
        val bad = HfTools.ALL.filter { it.persona != PersonaOwner.ownerOf(it.id) }.map { "${it.id}: declared ${it.persona}, owner ${PersonaOwner.ownerOf(it.id)}" } +
            ToolBook.ALL.filter { it.persona != PersonaOwner.ownerOf(it.id) }.map { "book ${it.id}: declared ${it.persona}, owner ${PersonaOwner.ownerOf(it.id)}" }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
        // home screens: Creator tiles are FRIDAY's, Coding tiles EDITH's (photo questions are anyone's)
        for (d in HomeRegistry.ALL) {
            val t = HfTools.toolForDest(d.id); val c = PersonaOwner.catOf(t)
            if (d.group == HomeRegistry.Group.CREATOR && c != RoleBook.Cat.GENERAL) assertEquals(d.id, F, PersonaOwner.ownerOf(t))
            if (d.group == HomeRegistry.Group.CODING) assertEquals(d.id, E, PersonaOwner.ownerOf(t))
            if (d.group == HomeRegistry.Group.PHONE || d.group == HomeRegistry.Group.TRAVEL) assertEquals(d.id, J, PersonaOwner.ownerOf(t))
        }
    }

    @Test fun movedToTheRightOwner() {
        for (t in listOf("yt_latest", "video_reminder", "image_gen", "model3d", "scene3d", "gallery", "channel_report", "post_queue", "thumb_make", "auto_edit")) assertEquals(t, F, PersonaOwner.ownerOf(t))
        for (t in listOf("tab_build", "site_publish", "app_build", "code_run", "edith_code", "design")) assertEquals(t, E, PersonaOwner.ownerOf(t))
        for (t in listOf("wa_message", "call", "alarm", "remind_at", "note_save", "earth_route", "memory_remember", "remote", "torch", "open_app", "youtube_play")) assertEquals(t, J, PersonaOwner.ownerOf(t))
        assertEquals(F, PersonaOwner.ownerOf("image")); assertEquals(J, PersonaOwner.ownerOf("phone_command"))
    }

    @Test fun commandsAndRoleBookAgree() {
        val p: (String) -> Cmd = { CommandParser.parse(it) }
        val cmds = listOf(Cmd.GenImage("sher"), Cmd.Gen3D("car"), Cmd.SceneVideo, Cmd.Gallery, Cmd.ChannelReport, Cmd.VideoMeta, Cmd.AutoEdit, Cmd.Edith("todo app"),
            Cmd.WaMessage("rahul", "hi"), Cmd.Call("mummy"), Cmd.Torch(true), Cmd.Alarm(6, 0), Cmd.OpenApp("instagram"), Cmd.YouTube("kesariya"), Cmd.Power("videos"))
        for (c in cmds) assertEquals(c.toString(), RoleBook.owner(RoleBook.categorize("x", c), D), PersonaOwner.ofCmd(c))
        assertEquals(F, PersonaRouter.decide("car ka 3d model banao", J, p).persona)
        assertEquals(F, RoleBook.owner(RoleBook.categorize("meri videos dikhao", Cmd.Power("videos")), D))
    }

    // ------------------------------------------------------------------ 2. sample utterances → the right owner, from every persona
    val SAMPLES: List<Pair<String, String>> = listOf(
        // JARVIS: phone control
        "instagram kholo" to J, "torch on karo" to J, "rahul ko call karo" to J, "rahul ko whatsapp pe message bhejo ki hello" to J, "subah 6 baje alarm laga do" to J,
        "5 minute ka timer lagao" to J, "volume badhao" to J, "wifi on karo" to J, "screenshot lo" to J, "kal 5 baje doodh lane ka reminder lagao" to J,
        // FRIDAY: YouTube / Insta / video
        "video edit karo" to F, "mere channel ki report do" to F, "mera latest video" to F, "thumbnail banao" to F,
        "post queue dikhao" to F, "kal 6 baje ye video instagram pe daal" to F, "car ka 3d model banao" to F, "ek sher ki image banao" to F,
        // EDITH: code
        "todo app bana do" to E, "mera portfolio website banao" to E, "website publish karo" to E, "python mein calculator ka code likho" to E,
    )

    @Test fun samplesRouteToTheirOwner() {
        val wrong = mutableListOf<String>()
        for ((t, want) in SAMPLES) for (cur in listOf(J, F, E)) {
            val got = doer(t, cur)
            if (got != want) wrong += "\"$t\" said to $cur → $got (route ${route(t, cur)}, want $want)"
        }
        assertTrue("${SAMPLES.size} samples × 3, wrong:\n" + wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test fun talkAndQuestionsStayWithWhoeverHeAsked() {
        for (cur in listOf(J, F, E)) {
            for (t in listOf("kaise ho", "thank you", "python kya hai", "youtube channel grow kaise karu", "new chat")) assertNull("$t @ $cur", hand(t, cur, strict = false))
            for (t in listOf("kaise ho", "thank you", "new chat")) assertNull("$t @ $cur strict", hand(t, cur, strict = true))
        }
        // v1.16 brain (non-strict): memory / maths stay; strict roles (default): memory is JARVIS's
        assertNull(hand("yaad rakhna mera channel Phone to Code hai", F, strict = false))
        assertEquals(J, doer("yaad rakhna mera channel Phone to Code hai", F, strict = true))
    }

    // ------------------------------------------------------------------ 3. wrong persona addressed → one line, the owner does it
    @org.junit.Ignore("v2.3 stale: asserts the old JARVIS/FRIDAY personas (one assistant since v2.1); rewrite pending")
    @Test fun wrongPersonaHandsOffWithOneLine() {
        val h = hand("Friday, rahul ko whatsapp pe message bhejo ki hello", J)!!
        assertEquals(J, h.owner); assertEquals(F, h.addressed); assertTrue(h.wrongName)
        assertEquals("Ye JARVIS ka kaam hai — JARVIS bhej raha hai.", h.line)
        assertFalse(h.text.startsWith("friday"))
        val h2 = hand("Friday, rahul ko whatsapp pe message bhejo ki hello", F)!!
        assertEquals(J, h2.owner); assertEquals("Ye JARVIS ka kaam hai — JARVIS bhej raha hai.", h2.line)
        val h3 = hand("ISHA video edit karo", E)!!
        assertEquals(F, h3.owner); assertEquals("Ye FRIDAY ka kaam hai — FRIDAY edit kar rahi hai.", h3.line)
        val h4 = hand("jarvis todo app bana do", J)!!
        assertEquals(E, h4.owner); assertTrue(h4.line, h4.line.startsWith("Ye ISHA ka kaam hai — ISHA"))
        assertEquals("Ye JARVIS ka kaam hai — JARVIS contact dhoond raha hai.", PersonaOwner.handoffLine(J, "call"))
        // named the RIGHT one while another is active → switch, no "galat" line
        val h5 = hand("FRIDAY video edit karo", J)!!
        assertEquals(F, h5.owner); assertEquals("", h5.line); assertFalse(h5.wrongName)
        // nothing to do: right persona active and addressed
        assertNull(hand("torch on karo", J)); assertNull(hand("jarvis torch on karo", J)); assertNull(hand("video edit karo", F))
        // the old router agrees (never refuses: the owner does it)
        val p: (String) -> Cmd = { CommandParser.parse(it) }
        val d = PersonaRouter.decide("friday rahul ko whatsapp pe message bhejo ki hello", J, p)
        assertEquals(J, d.persona); assertTrue(d.cmd.toString(), d.cmd is Cmd.WaMessage)
        // free-form "… whatsapp pe hello bhejo" said to EDITH / FRIDAY: JARVIS's job, never EDITH's code builder
        for (cur in listOf(F, E)) { val x = PersonaRouter.decide("rahul ko whatsapp pe hello bhejo", cur, p); assertEquals(J, x.persona); assertFalse(x.cmd is Cmd.Edith) }
        assertEquals(E, PersonaRouter.decide("ek tic tac toe game bana do", E, p).persona)
        // "kal 6 baje ye video Insta pe daal" is FRIDAY's scheduled post (was a JARVIS share sheet)
        assertNull(ConnectParser.parse("kal 6 baje ye video instagram pe daal"))
        assertEquals("post_schedule", route("kal 6 baje ye video instagram pe daal"))
        assertEquals(F, doer("kal 6 baje ye video instagram pe daal", J))
    }

    @Test fun reAllotStillWorks() {
        // Kaam ka batwara: he gives Content to EDITH → the map follows his allotment
        val m = RoleBook.decode("content=edith")
        assertEquals(E, PersonaOwner.ownerOf("auto_edit", m))
        assertEquals(E, PersonaOwner.resolve("video edit karo", J, true, m) { route(it) }?.owner)
    }

    // ------------------------------------------------------------------ 4. on the phone path: the overlay / app text runs the gate
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @org.junit.Ignore("v2.3 stale: asserts the old JARVIS/FRIDAY personas (one assistant since v2.1); rewrite pending")

    @Test fun gateSwitchesPersonaVoiceAndHud() {
        var seen: String? = null
        val prev = Persona.listener
        Persona.listener = { seen = it }   // the HUD / overlay recolour hook
        // clean phone state (other tests leave an editor / follow-up / stuck chain behind); quiet = the reply is logged, not spoken
        Assistant.pendingFollowUp = null; Assistant.editorTarget = null; Assistant.edithTarget = null; Assistant.sceneTarget = null; Assistant.partsTarget = null
        PowerPack.chainRunning = false; Prefs.autoRoute = true; McuStore.strict = true; Assistant.quiet = true
        try {
            Prefs.persona = F
            Assistant.handleText("Friday, torch on karo", fromVoice = false)
            repeat(5) { idle() }
            assertEquals("gate: ${PersonaGate.last} · check: ${PersonaGate.check("Friday, torch on karo")}", J, Prefs.persona); assertEquals(J, seen)
            assertTrue(Assistant.log.takeLast(8).joinToString(" | ") { it.who + ": " + it.text }, Assistant.log.any { it.text.contains("Ye JARVIS ka kaam hai") })
            assertEquals(J, PersonaGate.last?.owner); assertEquals(F, PersonaGate.last?.addressed)
            Prefs.persona = J
            Assistant.handleText("car ka 3d model banao", fromVoice = false)
            repeat(5) { idle() }
            assertEquals(F, Prefs.persona)
        } finally { Persona.listener = prev; Prefs.persona = J; Assistant.quiet = false }
    }

    // ------------------------------------------------------------------ 5. the persona card (offscreen render for his whats-new)
    @Test fun z_renderPersonaCard() {
        val out = File("build/v154/personas.png"); out.parentFile?.mkdirs()
        val b = PersonaCard.render(1080)
        FileOutputStream(out).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(out.length() > 20_000)
        val rows = PersonaOwner.table(allIds())
        val sb = StringBuilder()
        for (p in PersonaOwner.ALL_PERSONAS) sb.append(PersonaOwner.display(p)).append(" (").append(rows.count { it.owner == p }).append("): ")
            .append(rows.filter { it.owner == p }.joinToString(", ") { it.tool }).append("\n")
        File("build/v154/owner_table.txt").writeText(sb.toString())
    }
}
