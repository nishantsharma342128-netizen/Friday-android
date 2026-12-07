package com.nishant.jarvis

import android.content.Context
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * v1.43 "bina API key ke coding": App Mixer (every block in every stack, combos composed exactly like the box harness, no placeholders left,
 * manifest + permissions), voice words, Code Library (index, files, search, project mein daalo), keyless AI provider (off by default, last).
 * With FORGE_OUT set it writes the mixer combos as JARVIS exports them (Caproj.bytes) for `codeassist assemble`, plus MixerDemo.caproj.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V143Test {
    private val assets = File("src/main/assets")
    private val read: (String) -> String? = { p -> File(assets, p).takeIf { it.isFile }?.readText() }
    private val blocks by lazy { Mixer.blocks(File(assets, "mixer/blocks.json").readText()) }
    private val snippets by lazy { CodeLib.parse(File(assets, "snippets/index.json").readText()) }

    companion object {
        val COMBOS = linkedMapOf(
            "AllBlocks" to listOf("*"),
            "NotesTimer" to listOf("notes", "timer", "settings"),
            "StudyApp" to listOf("notes", "timer", "quiz", "calc", "tabs"),
            "ToolsApp" to listOf("calc", "torch", "counter", "timer", "tabs"),
            "PhotoApp" to listOf("camera", "picker", "share"),
            "SecretDiary" to listOf("login", "notes", "list", "settings"),
            "FormWebAlert" to listOf("form", "web", "alert", "about", "counter"))
    }

    private fun ids(combo: List<String>) = if (combo == listOf("*")) blocks.map { it.id }.toSet() else combo.toSet()
    private fun pkgOf(name: String, st: AppStack) = "com.nishant.mx" + name.lowercase() + st.badge.lowercase()

    @Test fun everyBlockInEveryStack() {
        assertEquals(17, blocks.size)
        assertEquals(listOf("tabs"), blocks.filter { it.kind == "nav" }.map { it.id })
        assertEquals(listOf("login"), blocks.filter { it.kind == "gate" }.map { it.id })
        for (st in Mixer.STACKS) {
            val d = Mixer.dir(st)
            assertNotNull("host $d", read("mixer/$d/host/block.json"))
            for (b in blocks.filter { it.kind != "nav" }) {
                val p = Mixer.part(read("mixer/$d/${b.id}/block.json") ?: error("missing block ${b.id} in $d"))
                assertTrue("${b.id}/$d files", p.files.isNotEmpty())
                for (f in p.files) assertNotNull("$d/${b.id}/$f", read("mixer/$d/${b.id}/$f") ?: read("mixer/xml/${b.id}/$f"))
                if (b.kind == "gate") assertTrue(p.gate!!.contains("MxLogin"))
                for (perm in p.permissions) assertNotNull("perm $perm allowed", Forge.cleanPerm(perm))
            }
        }
    }

    @Test fun voiceWords() {
        assertTrue(Mixer.wants("bina AI ke notes aur timer wala app banao"))
        assertTrue(Mixer.wants("bina api key ke quiz app bana do"))
        assertTrue(Mixer.wants("app mixer kholo"))
        assertFalse(Mixer.wants("ek calculator app bana"))
        assertFalse(Mixer.wants("todo app jisme dark mode ho"))
        assertEquals(setOf("notes", "timer"), Mixer.parse("bina AI ke notes aur timer wala app banao", blocks))
        assertEquals(setOf("login", "camera", "quiz", "tabs"), Mixer.parse("bina key ke login, camera aur quiz app with bottom tabs", blocks))
        assertEquals("Notes Timer App", Mixer.defaultName(setOf("notes", "timer"), blocks))
    }

    @Test fun combosComposeCleanInEveryStack() {
        val out = System.getenv("FORGE_OUT")?.let { File(it, "mixer").apply { mkdirs() } }
        var n = 0
        for (st in Mixer.STACKS) for ((name, combo) in COMBOS) {
            val c = Mixer.Choice(name.replace(Regex("([a-z])([A-Z])"), "$1 $2"), st, Mixer.COLORS[n % Mixer.COLORS.size], ids(combo))
            val r = Mixer.compose(c, blocks, read)
            val pkg = pkgOf(name, st)
            val p = Mixer.project(c, blocks, read, "mx$n", pkg, 1L)
            n++
            for ((k, v) in p.files) {
                assertFalse("$name/$st $k placeholder", v.contains("__PKG__") || v.contains("/*@") || v.contains("__TABS__") || v.contains("__LOGIN__"))
            }
            val mf = p.files.getValue("app/src/main/AndroidManifest.xml")
            assertTrue(mf.contains(".MainActivity") && mf.contains("LAUNCHER"))
            if (st != AppStack.COMPOSE) for (b in r.screens) assertTrue("$name ${b.id} in manifest", mf.contains(".${b.cls}Activity"))
            for (perm in r.template.permissions) assertTrue("$name perm $perm", mf.contains(perm))
            assertEquals(st, p.stack)
            assertTrue(p.template!!.startsWith("mixer:"))
            if ("tabs" in c.ids) assertTrue(p.files.values.any { it.contains("TABS = true") }) else assertTrue(p.files.values.any { it.contains("TABS = false") })
            if ("login" in c.ids) assertTrue(p.files.values.any { it.contains("MxLoginActivity.unlocked") || it.contains("MxLoginScreen(onUnlock") })
            // JARVIS's own checker has nothing blocking
            val errs = Forge.errors(ForgePro.allIssues(p.files, pkg, st))
            assertTrue("$name/$st checker: $errs", errs.isEmpty())
            val bytes = Caproj.bytes(p, "", 1L)
            out?.let { File(it, "${Forge.folderName(c.name)}_${st.badge}.caproj").writeBytes(bytes) }
        }
        assertEquals(21, n)
        System.getenv("FORGE_OUT")?.let { d ->
            val c = Mixer.Choice("Mixer Demo", AppStack.JAVA_XML, "#7C3AED", setOf("login", "notes", "list", "timer", "calc", "settings", "about", "tabs"))
            File(d, "MixerDemo.caproj").writeBytes(Caproj.bytes(Mixer.project(c, blocks, read, "demo", "com.nishant.mixerdemo", System.currentTimeMillis()), now = System.currentTimeMillis()))
        }
    }

    @Test fun mixerSummaryAndJson() {
        val c = Mixer.Choice("Study", AppStack.KOTLIN_XML, "#2563EB", setOf("notes", "quiz", "tabs", "login"))
        val r = Mixer.compose(c, blocks, read)
        assertEquals(listOf("notes", "quiz"), r.screens.map { it.id })
        assertTrue(r.login && r.tabs)
        val s = Mixer.summary(r, 12)
        assertTrue(s.contains("bina AI") && s.contains("2 screens") && s.contains("PIN") && s.contains("Kotlin"))
        val p = Mixer.project(c, blocks, read, "x", "com.nishant.study", 5L)
        assertEquals(AppStack.KOTLIN_XML, Forge.Project.parse(p.toJson())!!.stack)
    }

    @Test fun codeLibrary() {
        assertTrue("100+ snippets: ${snippets.size}", snippets.size >= 100)
        assertEquals(snippets.size, snippets.map { it.id }.toSet().size)
        for (l in CodeLib.LANGS) assertTrue("$l count", snippets.count { it.lang == l } >= 15)
        for (s in snippets) {
            val code = read("snippets/" + s.file)
            assertNotNull(s.file, code)
            assertTrue(s.id, s.hi.isNotBlank() && s.title.isNotBlank() && s.cat.isNotBlank())
            if (s.lang != "xml") assertTrue("${s.id} package", code!!.trimStart().startsWith("package __PKG__"))
            assertNotNull("${s.id} path", Forge.fullPath(s.file, "com.nishant.demo"))
        }
        assertTrue(CodeLib.cats(snippets).size >= 8)
        val shake = CodeLib.search(snippets, "shake")
        assertTrue("shake", shake.isNotEmpty())
        assertTrue(CodeLib.search(snippets, "", "compose").all { it.lang == "compose" })
        assertTrue(CodeLib.search(snippets, "zzqqxx").isEmpty())
        // project mein daalo: right package, permissions merged, manifest rewritten, undo-able version
        val tp = Forge.templateFrom(File(assets, "forge/counter/meta.json").readText()) { File(assets, "forge/counter/$it").readText() }
        val pkg = "com.nishant.counterdemo"
        val p = Forge.Project("p1", "Counter", pkg, tp.color, Forge.render(tp, "Counter", pkg), tp.permissions, tp.id, emptyList(), emptyList(), 0L, 0L)
        val java = snippets.first { it.lang == "java" && it.perms.isNotEmpty() }
        val (np, msg) = CodeLib.addTo(p, java, read("snippets/" + java.file)!!, 9L)
        assertNotNull(msg, np)
        val path = Forge.fullPath(java.file, pkg)!!
        assertTrue(np!!.files.getValue(path).startsWith("package $pkg;"))
        for (perm in java.perms) assertTrue(np.files.getValue("app/src/main/AndroidManifest.xml").contains(perm))
        assertEquals(p.versions.size + 1, np.versions.size)
        val compose = snippets.first { it.lang == "compose" }
        val (no, why) = CodeLib.addTo(p, compose, read("snippets/" + compose.file)!!, 9L)
        assertNull(no); assertTrue(why.contains("Compose"))
        assertNull(CodeLib.fits(snippets.first { it.lang == "xml" }, AppStack.JAVA_XML))
    }

    @Test fun keylessAiIsOptionalAndLast() {
        val app = RuntimeEnvironment.getApplication()
        AppCtx.ctx = app
        app.getSharedPreferences("jarvis_ai_brain", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences(AiKeys.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        KeylessPref.set(app, false)
        assertFalse(KeylessPref.on(app))
        assertTrue(AiBrainRuntime.slots(app, FreeAi.Role.CODE).none { it.prov.keyless })
        KeylessPref.set(app, true)
        val s = AiBrainRuntime.slots(app, FreeAi.Role.CODE)
        assertEquals(KeylessAi.ID, s.last().prov.id)
        assertTrue(AiBrainRuntime.any(app))
        assertFalse(FreeAi.ALL.any { it.keyless })            // not a key card
        assertEquals(FreeAi.KEYLESS, FreeAi.prov(KeylessAi.ID))
        assertTrue(FreeAi.KEYLESS.baseUrl.startsWith("https://text.pollinations.ai"))
        val body = JSONObject(KeylessAi.body("sys", "hi", 100))
        assertEquals("openai", body.getString("model"))
        assertEquals("Hello", KeylessAi.parse("{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\" Hello \"}}]}"))
        assertNull(KeylessAi.parse("Rate limit"))
        assertTrue(KeylessAi.NOTE.contains("band"))
        KeylessPref.set(app, false)
    }
}
