package com.nishant.jarvis

import org.json.JSONArray
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * v1.44 EDITH Design Kit: kit files for every stack × palette × style, scaffold / normalize carry it, every template + every mixer
 * combo uses it, UI checker + deterministic restyle, design findings ride the review call, mock AI generations (basic → premium,
 * and kit-following) per stack, ✨ UI sudhaaro. With FORGE_OUT set it writes .caproj files exactly as JARVIS exports them.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V144Test {
    private val root = File("src/main/assets")
    private val assets = File(root, "forge")
    private val read: (String) -> String? = { p -> File(root, p).takeIf { it.isFile }?.readText() }
    private val blocks by lazy { Mixer.blocks(File(root, "mixer/blocks.json").readText()) }
    private fun tpl(id: String): Forge.Template = Forge.templateFrom(File(assets, "$id/meta.json").readText()) { File(assets, "$id/$it").readText() }
    private fun ids(index: String): List<String> { val a = JSONArray(File(assets, index).readText()); return (0 until a.length()).map { a.getString(it) } }
    private fun project(t: Forge.Template, name: String = t.title, pk0: String? = null): Forge.Project {
        val pk = pk0 ?: Forge.pkgFor(Forge.folderName(name) + if (t.stack == AppStack.JAVA_XML) "" else t.stack.badge)
        return Forge.Project("box-" + t.id, name, pk, t.color, Forge.render(t, name, pk), t.permissions, t.id, emptyList(), emptyList(), 0L, 0L, stack = t.stack)
    }
    private fun answer(t: String) = FreeAi.Answer(t, "groq", "Groq", "openai/gpt-oss-120b", false, emptyList())
    private val placeholder = Regex("__[A-Z][A-Z_]*__")
    private val out = System.getenv("FORGE_OUT")?.let { File(it).apply { mkdirs() } }
    private fun export(p: Forge.Project, file: String) { out?.let { File(it, "caproj").mkdirs(); File(it, "caproj/$file").writeBytes(Caproj.bytes(p, now = 1L)) } }

    @After fun reset() { DesignKit.current = DesignKit.Choice() }

    @Test fun kitForEveryStackPaletteAndStyle() {
        assertEquals(listOf("auto", "ocean", "sunset", "mint", "purple", "mono"), DesignKit.PALETTES.keys.toList())
        assertEquals(listOf("modern", "minimal", "glass", "playful"), DesignKit.STYLES.keys.toList())
        for (st in AppStack.values()) for (pal in DesignKit.PALETTES.keys) for (sty in DesignKit.STYLES.keys) {
            val c = DesignKit.Choice(pal, sty)
            val f = DesignKit.files(st, "com.nishant.demo", "#E11D48", c)
            assertTrue("$st $c", f.isNotEmpty())
            for ((k, v) in f) { assertTrue("$k is kit", DesignKit.isKitPath(k)); assertFalse("$st $c $k placeholder", placeholder.containsMatchIn(v)) }
            assertEquals(c, DesignKit.choiceIn(f))
            when (st) {
                AppStack.JAVA_XML -> { assertTrue(f.keys.any { it.endsWith("/UiKit.java") }); assertTrue(f.keys.any { it.endsWith("values/kit_styles.xml") }); assertTrue(f.keys.any { it.endsWith("values-night/kit_night.xml") }) }
                AppStack.KOTLIN_XML -> { assertTrue(f.keys.any { it.endsWith("/UiKit.kt") }); assertFalse(f.keys.any { it.endsWith(".java") }) }
                AppStack.COMPOSE -> { assertTrue(f.keys.any { it.endsWith("/EdithKit.kt") }); assertFalse(f.keys.any { it.contains("/res/layout/") }) }
            }
            if (st != AppStack.COMPOSE) {
                val theme = f.entries.first { it.key.endsWith("values/kit_theme.xml") }.value
                assertTrue(theme.contains("name=\"AppTheme\"") && theme.contains("name=\"AppTheme.Dark\"") && theme.contains("KitLight"))
            }
        }
        // different palettes really give different colours; auto follows the app colour
        val a = DesignKit.values(DesignKit.Choice("auto"), "#E11D48"); val o = DesignKit.values(DesignKit.Choice("ocean"), "#E11D48")
        assertTrue(a != o)
    }

    @Test fun scaffoldCarriesThePickedKit() {
        DesignKit.current = DesignKit.Choice("sunset", "glass")
        for (st in AppStack.values()) {
            val f = Forge.scaffold("Demo App", "com.nishant.demoapp", "#2563EB", st)
            assertEquals(DesignKit.Choice("sunset", "glass"), DesignKit.choiceIn(f))
        }
        assertEquals("🌅 Sunset · 🪟 Glass".substringAfter(' ').isNotEmpty(), DesignKit.label(DesignKit.current).contains("·"))
    }

    @Test fun normalizeKeepsKitAndStripsAiRedefinitions() {
        val pkg = "com.nishant.demo"
        val base = Forge.scaffold("Demo", pkg, "#7C3AED", AppStack.JAVA_XML)
        val bad = LinkedHashMap(base)
        bad["app/src/main/res/values/colors.xml"] = "<resources>\n    <color name=\"kit_primary\">#FF0000</color>\n    <color name=\"mine\">#00FF00</color>\n    <style name=\"Kit.Card\"><item name=\"android:padding\">2dp</item></style>\n</resources>\n"
        val n = Forge.normalize(bad, pkg, "Demo", "#7C3AED", emptyList(), AppStack.JAVA_XML)
        val colors = n.getValue("app/src/main/res/values/colors.xml")
        assertFalse(colors.contains("kit_primary")); assertFalse(colors.contains("Kit.Card")); assertTrue(colors.contains("mine"))
        assertTrue(DesignKit.hasKit(n))
        assertTrue(UiLint.check(n, AppStack.JAVA_XML).none { it.error })
        // a Compose app never gets XML kit files and vice versa
        val c = Forge.normalize(Forge.scaffold("Demo", pkg, "#7C3AED", AppStack.COMPOSE), pkg, "Demo", "#7C3AED", emptyList(), AppStack.COMPOSE)
        assertTrue(c.keys.none { it.endsWith("UiKit.java") || it.endsWith("kit_styles.xml") })
        assertTrue(c.keys.any { it.endsWith("EdithKit.kt") })
    }

    @Test fun promptRulesPerStack() {
        val j = ForgePro.system("com.nishant.demo", "Demo", AppStack.JAVA_XML)
        val k = ForgePro.system("com.nishant.demo", "Demo", AppStack.KOTLIN_XML)
        val c = ForgePro.system("com.nishant.demo", "Demo", AppStack.COMPOSE)
        assertTrue(j.contains("@style/Kit.Header") && j.contains("UiKit.theme(this)") && j.contains("UiKit.polish"))
        assertTrue(k.contains("@style/Kit.Card") && k.contains("UiKit.theme(this)"))
        assertTrue(c.contains("KitTheme") && c.contains("GradientHeader") && c.contains("AppCard"))
        assertFalse(c.contains("@style/Kit.Header"))
    }

    @Test fun everyTemplateUsesTheKit() {
        val scores = ArrayList<String>()
        for (id in ids("index.json") + ids("index_stacks.json")) {
            val t = tpl(id); val p = project(t)
            assertTrue("$id has kit", DesignKit.hasKit(p.files))
            val fs = UiLint.check(p.files, p.stack)
            assertTrue("$id: $fs", fs.none { it.error })
            scores.add("$id=${UiLint.score(fs)}")
            assertTrue("$id design score ${UiLint.score(fs)}: ${fs.map { it.msg }}", UiLint.score(fs) >= MIN_TEMPLATE_SCORE)
            assertTrue("$id checker", Forge.errors(ForgePro.allIssues(p.files, p.pkg, p.stack)).isEmpty())
        }
        println("V144 template design scores: $scores")
        assertEquals(19, scores.size)
    }

    @Test fun everyMixerComboUsesTheKit() {
        var n = 0
        for (st in Mixer.STACKS) for ((name, combo) in V143Test.COMBOS) {
            val ids = if (combo == listOf("*")) blocks.map { it.id }.toSet() else combo.toSet()
            val c = Mixer.Choice(name, st, Mixer.COLORS[n % Mixer.COLORS.size], ids)
            val p = Mixer.project(c, blocks, read, "mx$n", "com.nishant.k" + name.lowercase() + st.badge.lowercase(), 1L); n++
            assertTrue(DesignKit.hasKit(p.files))
            val home = p.files.entries.first { it.key.endsWith("/MainActivity." + (if (st == AppStack.JAVA_XML) "java" else "kt")) }.value
            if (st == AppStack.COMPOSE) assertTrue(home.contains("GradientHeader") && home.contains("FeatureCard") && home.contains("KitTheme"))
            else { assertTrue(home.contains("Kit_Card_Clickable") && home.contains("UiKit.theme(this)")); assertTrue(p.files.values.any { it.contains("@style/Kit.Header") }) }
            assertTrue("$name/$st", UiLint.check(p.files, st).none { it.error })
            assertTrue(Forge.errors(ForgePro.allIssues(p.files, p.pkg, st)).isEmpty())
        }
        assertEquals(21, n)
    }

    // ------------------------------------------------------------------ deterministic restyle of a basic app
    private fun basic(st: AppStack, kit: Boolean): Triple<String, String, Map<String, String>> = when (st) {
        AppStack.JAVA_XML -> Triple("BMI Calculator", "com.nishant.bmicalc", MockV144.javaFiles(kit))
        AppStack.KOTLIN_XML -> Triple("Kharcha Note", "com.nishant.kharchanote", MockV144.ktFiles(kit))
        AppStack.COMPOSE -> Triple("Mood Diary", "com.nishant.mooddiary", MockV144.composeFiles(kit))
    }

    @Test fun uiFixMakesABasicAppPremium() {
        for (st in AppStack.values()) {
            val (name, pkg, files) = basic(st, false)
            val r = Forge.parseReply(MockV144.reply(name, "ok", files), pkg)
            val f0 = Forge.normalize(Forge.apply(Forge.scaffold(name, pkg, "#0EA5E9", st), r.ops).files, pkg, name, "#0EA5E9", emptyList(), st)
            val before = UiLint.score(UiLint.check(f0, st))
            val fx = UiFix.apply(f0, st)
            val after = UiLint.score(UiLint.check(fx.files, st))
            assertTrue("$st $before -> $after ${fx.notes}", after > before)
            assertTrue("$st notes", fx.notes.isNotEmpty())
            assertTrue("$st errors", Forge.errors(ForgePro.allIssues(fx.files, pkg, st)).isEmpty())
        }
    }

    // ------------------------------------------------------------------ mock AI generations: 2 per stack (basic model → premium; kit-following model)
    private fun mockBuild(st: AppStack, followsKit: Boolean): Pair<Forge.Project, ForgePro.Out> {
        val (name, pkg, basicFiles) = basic(st, false)
        val kitFiles = basic(st, true).third
        val first = if (followsKit) kitFiles else basicFiles
        val calls = ArrayList<String>()
        val caller = ForgePro.Caller { role, _, user, _, accept ->
            val a = when {
                role == FreeAi.Role.PLAN -> answer(MockV144.contract(name, first.keys.toList(), st != AppStack.COMPOSE))
                user.startsWith("You are reviewing") -> { calls.add("REVIEW" + if (user.contains("ALSO — DESIGN")) "+UI" else ""); answer(if (user.contains("ALSO — DESIGN")) MockV144.reply(name, "restyled", kitFiles) else "<<<OK>>>") }
                user.contains("Your files have problems ISHA found") -> { calls.add("FIX"); answer(MockV144.reply(name, "fixed", kitFiles)) }
                user.contains("ONLY these complete files: ") -> {
                    val want = user.substringAfter("ONLY these complete files: ").substringBefore(". Use").split(",").map { it.trim() }
                    calls.add("CODE:" + want.joinToString(","))
                    answer(MockV144.reply(name, "Maine $name bana diya!", first, want))
                }
                else -> { calls.add("OTHER"); answer(MockV144.reply(name, "restyled", kitFiles)) }
            }
            if (accept != null) assertTrue("rejected for $role: " + a.text.take(200), accept(a.text))
            a
        }
        val p0 = Forge.Project("m", name, pkg, "#0EA5E9", Forge.scaffold(name, pkg, "#0EA5E9", st), emptyList(), null, emptyList(), emptyList(), 0L, 0L, stack = st)
        val o = ForgePro.build("$name app banao", null, p0, "", caller)
        assertTrue("$st $followsKit issues ${o.issues}", o.issues.isEmpty())
        assertTrue("$st $followsKit calls $calls", calls.count { it.startsWith("REVIEW") } <= 1 && calls.none { it == "OTHER" })
        if (!followsKit) assertTrue("$st design findings rode the review call: $calls", calls.contains("REVIEW+UI"))
        return Forge.commit(p0.copy(name = o.name), o.files, "build", 1L, name, o.perms) to o
    }

    @Test fun mockGenerationsEveryStack() {
        for (st in AppStack.values()) for (follows in listOf(false, true)) {
            val (p, o) = mockBuild(st, follows)
            assertTrue("$st $follows score ${o.uiScore} ${o.uiNotes}", o.uiScore >= 85)
            assertTrue(DesignKit.hasKit(p.files))
            val code = p.files.entries.filter { (it.key.endsWith(".kt") || it.key.endsWith(".java")) && !DesignKit.isKitPath(it.key) }.joinToString("\n") { it.value }
            if (st == AppStack.COMPOSE) assertTrue(code.contains("KitTheme")) else assertTrue(code.contains("UiKit.theme(this)"))
            export(p, Forge.folderName(p.name) + "_" + st.badge + "_" + (if (follows) "kit" else "basic") + "_mock.caproj")
        }
    }

    // ------------------------------------------------------------------ ✨ UI sudhaaro
    @Test fun uiSudhaaroUpgradesOldProjects() {
        // an untouched v1.43 template project (no kit) → the new kit version of the same app
        val t = tpl("todo")
        val fresh = Forge.render(t, "Meri List", "com.nishant.merilist")
        val old = Forge.Project("o", "Meri List", "com.nishant.merilist", t.color, fresh.filterKeys { !DesignKit.isKitPath(it) }, t.permissions, "todo", listOf("todo"), emptyList(), 0L, 0L)
        DesignKit.current = DesignKit.Choice("mint", "playful")
        val o = UiUpgrade.plan(old, fresh)
        assertEquals("fresh", o.how)
        assertEquals(DesignKit.Choice("mint", "playful"), DesignKit.choiceIn(o.files))
        assertTrue(Forge.errors(ForgePro.allIssues(o.files, old.pkg, old.stack)).isEmpty())
        // his own edited app keeps his code; only the design changes
        for (st in AppStack.values()) {
            val (name, pkg, files) = basic(st, false)
            val r = Forge.parseReply(MockV144.reply(name, "ok", files), pkg)
            val f0 = Forge.apply(Forge.scaffold(name, pkg, "#0EA5E9", st), r.ops).files.filterKeys { !DesignKit.isKitPath(it) }
            val p = Forge.Project("e", name, pkg, "#0EA5E9", f0, emptyList(), null, listOf("a", "b"), emptyList(), 0L, 0L, stack = st)
            val u = UiUpgrade.plan(p, null)
            assertEquals("restyle", u.how)
            assertTrue(DesignKit.hasKit(u.files))
            assertTrue(UiLint.score(UiLint.check(u.files, st)) > UiLint.score(UiLint.check(p.files, st)))
            assertTrue("$st", Forge.errors(ForgePro.allIssues(u.files, pkg, st)).isEmpty())
            val code = u.files.entries.filter { it.key.endsWith("MainActivity.java") || it.key.endsWith("MainActivity.kt") }.joinToString { it.value }
            assertTrue("$st code kept", code.contains(when (st) { AppStack.COMPOSE -> "Mood Diary"; AppStack.KOTLIN_XML -> "toDoubleOrNull"; else -> "getText" }))
            assertTrue(UiUpgrade.summary(u, 40, 90, DesignKit.current).contains("40 → 90"))
            export(Forge.commit(p, u.files, "ui", 1L), Forge.folderName(name) + "_" + st.badge + "_sudhaaro.caproj")
        }
    }

    // ------------------------------------------------------------------ samples for Nishant + style variants for the box build
    @Test fun samplesAndStyleVariants() {
        val d = out ?: return
        DesignKit.current = DesignKit.Choice("auto", "modern")
        File(d, "Todo_Modern.caproj").writeBytes(Caproj.bytes(project(tpl("todo"), "Todo Modern", "com.nishant.todomodern"), now = System.currentTimeMillis()))
        File(d, "Notes_Modern_Compose.caproj").writeBytes(Caproj.bytes(project(tpl("notes_compose"), "Notes Modern Compose", "com.nishant.notesmoderncompose"), now = System.currentTimeMillis()))
        val pals = DesignKit.PALETTES.keys.toList()
        DesignKit.STYLES.keys.forEachIndexed { i, sty ->
            DesignKit.current = DesignKit.Choice(pals[(i + 1) % pals.size], sty)
            export(project(tpl("todo"), "Todo " + sty.replaceFirstChar { it.uppercase() }), "Todo_${sty}_Java.caproj")
            export(project(tpl("notes_compose"), "Notes " + sty.replaceFirstChar { it.uppercase() } + " Compose"), "Notes_${sty}_Compose.caproj")
            export(project(tpl("counter_kt"), "Counter " + sty.replaceFirstChar { it.uppercase() } + " Kt"), "Counter_${sty}_Kotlin.caproj")
        }
    }

    companion object { const val MIN_TEMPLATE_SCORE = 80 }
}
