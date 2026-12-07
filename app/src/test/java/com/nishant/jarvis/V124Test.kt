package com.nishant.jarvis

import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** v1.24 "Simple JARVIS-first UI": command registry, persona switch state machine, theme parser + persistence, wake toggle, chat cards, routing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V124Test {
    private val customs = listOf("ai_rocky" to "ROCKY", "ai_priya" to "Priya")
    private fun p(t: String, recent: ChatLog.Kind? = null) = HomeCmds.parse(t, customs, recent)
    private fun dest(t: String): String? = (p(t) as? HomeCmds.Cmd.Open)?.dest?.id
    private fun sw(t: String) = (p(t) as? HomeCmds.Cmd.Switch)?.target
    private fun th(t: String) = (p(t) as? HomeCmds.Cmd.Theme)?.change

    // ---------------------------------------------------------------- 40+ Hinglish commands → destination
    @Test fun registryCommands() {
        val opens = mapOf(
            "FRIDAY studio khol" to "friday_studio", "friday studio kholo" to "friday_studio", "creator studio dikhao" to "friday_studio",
            "edit anything kholo" to "edit_anything", "video editor kholo" to "edit_anything", "studio kholo" to "studio", "timeline editor kholo" to "studio",
            "auto edit kholo" to "auto_edit", "meri videos dikhao" to "videos", "video pack kholo" to "video_pack", "insta carousel kholo" to "insta_pack",
            "content calendar kholo" to "calendar", "comment reply kholo" to "comment_reply", "creator desk kholo" to "creator_desk",
            "3d studio kholo" to "scene3d", "gallery kholo" to "gallery", "photo se poocho kholo" to "image_ask",
            "ISHA projects dikhao" to "edith", "ai apps kholo" to "edith_ai_apps",
            "mcu team kholo" to "mcu_hub", "kaam ka batwara kholo" to "roles", "AI creator kholo" to "ai_creator", "voice chat chalao" to "voice_chat", "memory kholo" to "memory",
            "remote jarvis kholo" to "remote", "scheduled messages kholo" to "remote_schedule", "lost mode kholo" to "remote_lost", "power pack kholo" to "power",
            "app lock kholo" to "app_lock", "dashboard dikhao" to "dashboard", "permissions kholo" to "permissions",
            "trip planner kholo" to "trip", "purane trips dikhao" to "trips", "cricket score dikhao" to "cricket", "rates dikhao" to "rates",
            "video reminder kholo" to "video_reminder", "mere baare mein kholo" to "profile", "greeting kholo" to "greeting",
            "saari settings kholo" to "settings_full", "gemini key kholo" to "ai_brain", "voices kholo" to "voices", "character mode kholo" to "character",
            "hud style kholo" to "hud", "gestures kholo" to "gestures", "wallpaper kholo" to "wallpaper",
            "self check" to "self_check", "self check kholo" to "self_check", "editor test kholo" to "editor_test", "tips dikhao" to "intro", "about kholo" to "about",
        )
        val bad = opens.filter { (t, id) -> dest(t) != id }.map { (t, id) -> "$t → ${p(t)} (want $id)" }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
        assertTrue(opens.size >= 40)
        assertTrue(p("settings khol") is HomeCmds.Cmd.Settings)
        assertTrue(p("JARVIS, settings kholo") is HomeCmds.Cmd.Settings)
        assertTrue(p("settings") is HomeCmds.Cmd.Settings)
        assertTrue(p("help") is HomeCmds.Cmd.Help)
        assertTrue(p("kya kya kar sakte ho") is HomeCmds.Cmd.Help)
        assertTrue(p("chat clear karo") is HomeCmds.Cmd.ClearChat)
    }

    @Test fun lastVideoAnd3dCommands() {
        assertEquals(HomeCmds.Cmd.OpenLastVideo("edit"), p("is video ko editing studio mein khol"))
        assertEquals(HomeCmds.Cmd.OpenLastVideo("edit"), p("pichli video ko edit anything mein khol"))
        assertEquals(HomeCmds.Cmd.OpenLastVideo("studio"), p("last video studio mein kholo"))
        assertEquals(HomeCmds.Cmd.OpenLastVideo("play"), p("abhi wali video play karo"))
        assertEquals(HomeCmds.Cmd.Change3D("background badal ke blue kar"), p("3D scene mein background badal ke blue kar"))
        assertEquals(HomeCmds.Cmd.Change3D(""), p("3D scene ko change kar"))
        assertEquals(HomeCmds.Cmd.Change3D(""), p("pichla 3d scene kholo"))
        assertEquals(HomeCmds.Cmd.Change3D("lamp left karo"), p("3D scene mein lamp left karo"))
        // a bare "scene" means the 3D scene only right after one was made
        assertEquals(HomeCmds.Cmd.Change3D("background pink kar"), p("scene ka background pink kar", ChatLog.Kind.SCENE))
        assertNull(p("scene ka background pink kar", ChatLog.Kind.VIDEO))
        assertNull(p("3d scene banao: desk pe laptop"))      // new scenes stay with the scene generator
        assertEquals("#4DA3FF", SceneBg.parse("background badal ke blue kar")?.second)
        assertEquals("#FF6FB5", SceneBg.parse("aasmaan gulabi kar do")?.second)
        assertNull(SceneBg.parse("lamp blue karo"))
    }

    /** Commands the old router owns must still reach it (no hijack). */
    @Test fun oldCommandsNotHijacked() {
        for (t in listOf("YouTube kholo", "colour warm kar", "trip plan kar Manali bike se", "phone ki settings kholo", "self check karo", "ISHA gym ki website bana",
                "in sab se ek 30 sec ki reel bana is reference jaisi", "captions hata", "torch on karo", "Rahul ko call karo", "aaj ka mausam", "Python list comprehension ka video pack bana",
                "3d model banao laptop ka", "slow motion daal", "music badal", "sirf best 5 scenes rakh"))
            assertNull("$t → ${p(t)}", p(t))
    }

    @Test fun unknownGivesSuggestions() {
        val s = HomeRegistry.suggest("teen d scene wala", 5)
        assertEquals("scene3d", s.first().id); assertEquals(5, s.size)
        assertEquals(5, HomeRegistry.suggest("xyzabc").size)   // falls back to the popular list
        assertTrue(HomeRegistry.search("editor").any { it.id == "edit_anything" })
        assertTrue(HomeRegistry.search("3d").any { it.id == "scene3d" })
        assertTrue(HomeRegistry.search("awaaz").any { it.id == "voices" })
        assertTrue(HomeRegistry.search("qqqq").isEmpty())
        // every group in his list has rows; ids unique
        assertEquals(HomeRegistry.Group.values().size, HomeRegistry.grouped().size)
        assertEquals(HomeRegistry.ALL.size, HomeRegistry.ALL.map { it.id }.toSet().size)
    }

    // ---------------------------------------------------------------- persona switch
    @Test fun personaSwitchPhrases() {
        assertEquals(Persona.EDITH, sw("ISHA kaha hai")?.core)
        assertEquals(Persona.FRIDAY, sw("FRIDAY kaha hai")?.core)
        assertEquals(Persona.FRIDAY, sw("Friday kahan ho?")?.core)
        assertEquals(Persona.EDITH, sw("ISHA ko bulao")?.core)
        assertEquals(Persona.FRIDAY, sw("FRIDAY se baat karni hai")?.core)
        assertEquals(Persona.EDITH, sw("mujhe ISHA se baat karni hai")?.core)
        assertEquals(Persona.FRIDAY, sw("jarvis, friday ko bulao")?.core)
        assertEquals(Persona.EDITH, sw("switch to edith")?.core)
        assertEquals(Persona.EDITH, sw("edith aa jao")?.core)
        val back = sw("JARVIS wapas aao")!!; assertEquals(Persona.JARVIS, back.core); assertTrue(back.back)
        assertTrue(sw("JARVIS kaha hai")!!.back)
        assertTrue(sw("wapas jarvis")!!.back)
        val r = sw("ROCKY kaha hai")!!; assertEquals("ai_rocky", r.customId); assertEquals("ROCKY", r.name)
        assertEquals("ai_priya", sw("priya se baat karni hai")?.customId)
        assertEquals("ai_rocky", sw("rocky ko bulao")?.customId)
        // work sentences are not switches (they get routed to the owner instead)
        assertNull(sw("ISHA gym ki website bana")); assertNull(sw("friday reel edit karo")); assertNull(sw("edith kya hai"))
    }

    private class FakeStore(override var core: String = Persona.JARVIS, override var custom: String = "") : PersonaSwitch.Store

    @Test fun personaStateMachine() {
        val s = FakeStore()
        fun go(t: String) = PersonaSwitch.apply(s, PersonaSwitch.parse(t, customs)!!)
        var (b, a) = go("ISHA kaha hai"); assertEquals("jarvis", b.key); assertEquals("edith", a.key)
        go("FRIDAY ko bulao"); assertEquals(Persona.FRIDAY, s.core); assertEquals("", s.custom)
        go("ROCKY kaha hai"); assertEquals("custom:ai_rocky", PersonaSwitch.Active(s.core, s.custom).key); assertEquals(Persona.FRIDAY, s.core)
        go("ISHA se baat karni hai"); assertEquals("edith", PersonaSwitch.Active(s.core, s.custom).key)   // a core AI clears the custom one
        val r = go("JARVIS wapas aao"); b = r.first; a = r.second
        assertEquals("edith", b.key); assertEquals("jarvis", a.key)
        // persists: a new switcher over the same store sees the last state
        go("FRIDAY kaha hai"); assertEquals(Persona.FRIDAY, FakeStore(s.core, s.custom).core)
        assertTrue(PersonaSwitch.line(PersonaSwitch.parse("ISHA kaha hai")!!, false).contains("Control mere paas"))
        assertTrue(PersonaSwitch.line(PersonaSwitch.parse("JARVIS wapas aao")!!, false).startsWith("JARVIS wapas online"))
    }

    /** After a switch, work still goes to its MCU owner with the visible handoff line (his "jisko jo work allot kiya hai"). */
    @Test fun routingRespectsMcuRoles() {
        val parse: (String) -> Cmd = { CommandParser.parse(it) }
        val s = FakeStore(); PersonaSwitch.apply(s, PersonaSwitch.parse("ISHA kaha hai")!!)
        val v = RoleBook.enforce(s.core, "reel edit karo", parse("reel edit karo"), RoleBook.DEFAULTS, 0)
        assertTrue(v.handoff); assertEquals(Persona.FRIDAY, v.owner); assertTrue(v.line.contains("FRIDAY ka kaam"))
        PersonaSwitch.apply(s, PersonaSwitch.parse("JARVIS wapas aao")!!)
        val e = RoleBook.enforce(s.core, "portfolio website banao", parse("portfolio website banao"), RoleBook.DEFAULTS, 0)
        assertTrue(e.handoff); assertEquals(Persona.EDITH, e.owner); assertEquals("Ye ISHA ka kaam hai Sir, usse de raha hoon.", e.line)
        // the home parser leaves these to the router
        assertNull(p("reel edit karo")); assertNull(p("portfolio website banao"))
    }

    // ---------------------------------------------------------------- theme
    @Test fun themeParser() {
        assertEquals(ThemeCmd.Change.Dark(true), th("app dark kar de"))
        assertEquals(ThemeCmd.Change.Dark(true), th("dark mode on karo"))
        assertEquals(ThemeCmd.Change.Dark(false), th("light mode"))
        assertEquals(ThemeCmd.Change.Dark(false), th("app light kar do"))
        assertEquals("Orange", (th("theme orange kar") as ThemeCmd.Change.Accent).name)
        assertEquals("Blue", (th("app ka colour blue kar do") as ThemeCmd.Change.Accent).name)
        assertEquals("Green", (th("app ko hara kar de") as ThemeCmd.Change.Accent).name)
        assertEquals(ThemeCmd.Change.Text(+1), th("text bada kar"))
        assertEquals(ThemeCmd.Change.Text(-1), th("text chhota karo"))
        assertEquals(ThemeCmd.Change.Text(0), th("font normal kar do"))
        assertEquals(ThemeCmd.Change.PersonaColor(Persona.JARVIS, null, null), th("JARVIS ka colour badal"))
        assertEquals(Persona.FRIDAY, (th("FRIDAY ka colour pink kar") as ThemeCmd.Change.PersonaColor).persona)
        assertEquals(ThemeCmd.Change.Anim(false), th("animations band kar"))
        assertEquals(ThemeCmd.Change.Anim(true), th("animation wapas on karo"))
        assertEquals(ThemeCmd.Change.Reset, th("theme reset karo"))
        // not theme: editor / EDITH / 3D wording
        assertNull(th("colour warm kar")); assertNull(th("website mein dark mode daal")); assertNull(th("video ka text bada kar")); assertNull(th("3d scene dark kar"))
    }

    @Test fun themeApply() {
        var l = ThemeCmd.Look()
        assertTrue(l.dark); assertEquals(0xFFFA963D.toInt(), l.accent)
        l = ThemeCmd.apply(l, ThemeCmd.Change.Dark(false)).first; assertFalse(l.dark)
        l = ThemeCmd.apply(l, ThemeCmd.Change.Text(+1)).first; assertEquals(1.15f, l.textScale, 0.001f)
        repeat(6) { l = ThemeCmd.apply(l, ThemeCmd.Change.Text(+1)).first }; assertEquals(ThemeCmd.MAX_TEXT, l.textScale, 0.001f)
        l = ThemeCmd.apply(l, ThemeCmd.Change.Text(0)).first; assertEquals(1f, l.textScale, 0.001f)
        val j1 = ThemeCmd.apply(l, ThemeCmd.Change.PersonaColor(Persona.JARVIS, null, null)).first
        val j2 = ThemeCmd.apply(j1, ThemeCmd.Change.PersonaColor(Persona.JARVIS, null, null)).first
        assertNotEquals(0, j1.jarvisColor); assertNotEquals(j1.jarvisColor, j2.jarvisColor)   // "colour badal" cycles
        val back = ThemeCmd.Look.fromJson(j2.toJson().toString()); assertEquals(j2, back)
        assertEquals(ThemeCmd.Look(), ThemeCmd.apply(j2, ThemeCmd.Change.Reset).first)
        assertEquals(ThemeCmd.Look(), ThemeCmd.Look.fromJson("junk{"))
    }

    // ---------------------------------------------------------------- chat history + cards
    @Test fun chatLog() {
        var l = emptyList<ChatLog.Item>()
        l = ChatLog.add(l, ChatLog.Item("YOU", "ISHA kaha hai", 1))
        l = ChatLog.add(l, ChatLog.Item("SYS", "Face mode ON.", 2)); assertEquals(1, l.size)        // status chatter stays out
        l = ChatLog.add(l, ChatLog.Item("SYS", "🔀 Control → ISHA", 3)); assertEquals(2, l.size)   // handoffs stay
        l = ChatLog.add(l, ChatLog.Item("ISHA", "ISHA online.", 4)); l = ChatLog.add(l, ChatLog.Item("ISHA", "ISHA online.", 5)); assertEquals(3, l.size)   // dup
        val c1 = ChatLog.Card(ChatLog.Kind.SCENE, "scene:sc1", "Room", "3 cheezein", "sc1")
        l = ChatLog.upsert(l, c1, 6)
        l = ChatLog.upsert(l, ChatLog.Card(ChatLog.Kind.VIDEO, "video:/x.mp4", "Reel", "", "/x.mp4", "multi|"), 7)
        l = ChatLog.upsert(l, c1.copy(title = "Room v2"), 8)
        assertEquals(5, l.size); assertEquals("Room v2", l.last().card!!.title); assertEquals(1, l.count { it.card?.key == "scene:sc1" })
        assertEquals(ChatLog.Kind.SCENE, l.last().card!!.kind)
        assertEquals("Reel", ChatLog.lastCard(l, ChatLog.Kind.VIDEO)!!.title)
        assertTrue(ChatLog.lastCard(l, ChatLog.Kind.VIDEO)!!.actions().any { it.second == "edit" })
        assertTrue(c1.actions().any { it.second == "change" })
        assertEquals(l, ChatLog.decode(ChatLog.encode(l)))
        var big = emptyList<ChatLog.Item>(); repeat(400) { big = ChatLog.add(big, ChatLog.Item("YOU", "m$it", it * 10_000L)) }
        assertEquals(ChatLog.MAX, big.size); assertEquals("m399", big.last().text)
        assertTrue(ChatLog.decode("not json").isEmpty())
    }
}

/** Android side: theme + wake persistence, chat store, every registry row opens a real screen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V124AndroidTest {
    private val app get() = RuntimeEnvironment.getApplication()
    @Before fun setUp() {
        Prefs.init(app); Assistant.init(app); HomeLook.reload(); Prefs.lookJson = ""; HomeLook.reload()
        File(app.filesDir, "home_chat/chat.json").delete(); ChatStore.reinit(app)
        shadowOf(app).grantPermissions(android.Manifest.permission.RECORD_AUDIO, android.Manifest.permission.POST_NOTIFICATIONS)
    }

    @Test fun themePersists() {
        HomeLook.look = ThemeCmd.apply(HomeLook.look, ThemeCmd.parse("app light kar do")!!).first
        HomeLook.look = ThemeCmd.apply(HomeLook.look, ThemeCmd.parse("theme blue kar")!!).first
        HomeLook.look = ThemeCmd.apply(HomeLook.look, ThemeCmd.parse("text bada kar")!!).first
        HomeLook.reload(); Prefs.init(app)
        val l = HomeLook.look
        assertFalse(l.dark); assertEquals(0xFF4DA3FF.toInt(), l.accent); assertEquals(1.15f, l.textScale, 0.001f)
        assertEquals(0xFF4DA3FF.toInt(), UiKit.ACCENT)                // accent is app-wide on UiKit screens
        assertEquals(1.15f, UiKit.textScale(), 0.001f)
        HomeLook.look = ThemeCmd.Look()
    }

    @Test fun wakeTogglePersists() {
        assertTrue(WakeToggle.set(app, true)); assertTrue(Prefs.serviceWanted); assertTrue(Prefs.wakeWord)
        Prefs.init(app); assertTrue(WakeToggle.isOn())
        assertTrue(WakeToggle.set(app, false)); Prefs.init(app); assertFalse(WakeToggle.isOn())
        shadowOf(app).denyPermissions(android.Manifest.permission.RECORD_AUDIO)
        assertFalse(WakeToggle.set(app, true)); assertFalse(WakeToggle.isOn())   // no mic → asks for permission instead
    }

    @Test fun chatStorePersistsAndClears() {
        ChatStore.add("YOU", "FRIDAY kaha hai"); ChatStore.add("FRIDAY", "Haan boss, FRIDAY here!")
        HomeCards.scene("sc_1", "Raat wala room", 4)
        ChatStore.reinit(app)
        assertEquals(3, ChatStore.all().size); assertEquals("sc_1", ChatStore.lastCard(ChatLog.Kind.SCENE)!!.ref)
        assertEquals(ChatLog.Kind.SCENE, ChatStore.recentKind())
        ChatStore.clear(); ChatStore.reinit(app); assertTrue(ChatStore.all().isEmpty())
    }

    @Test fun everyDestinationOpensARealScreen() {
        val pm = app.packageManager
        for (d in HomeRegistry.ALL) {
            if (d.say != null) { assertTrue(d.id, d.say!!.isNotBlank()); continue }
            val i = HomeNav.intent(app, d.id); assertNotNull("no screen for ${d.id}", i)
            assertNotNull("not in manifest: ${d.id} ${i!!.component}", pm.resolveActivity(i, 0))
        }
    }

    @Test fun homeHooksSwitchAndTheme() {
        Prefs.persona = Persona.JARVIS; AiStore.reinit(app)
        assertTrue(HomeHooks.handle(app, "ISHA kaha hai")); assertEquals(Persona.EDITH, Prefs.persona)
        assertTrue(HomeHooks.handle(app, "JARVIS wapas aao")); assertEquals(Persona.EDITH, Prefs.persona)   // v2.1: JARVIS is ISHA
        assertTrue(HomeHooks.handle(app, "animations band kar")); assertFalse(HomeLook.look.animations)
        assertFalse(HomeHooks.handle(app, "YouTube kholo"))
        HomeLook.look = ThemeCmd.Look()
    }
}
