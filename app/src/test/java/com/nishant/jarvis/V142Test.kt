package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * v1.42 language / UI choice: Java + XML · Kotlin + XML · Kotlin + Jetpack Compose · Auto. Stack words, Auto, CodeAssist module.toml per stack
 * (compared with what CodeAssist's own CLI `create --template compose-app / android-app` wrote), the Kotlin / Compose checker + rule fixes,
 * every ready template of every stack clean, mixed Java + Kotlin, Kotlin build errors from CodeAssist, and a mock-provider generation for
 * Kotlin + XML and Compose end to end. With FORGE_OUT set it writes every package as JARVIS does (Caproj.bytes) for `codeassist assemble`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V142Test {
    private val res = File("src/test/resources/v142")
    private val assets = File("src/main/assets/forge")

    private fun tpl(id: String): Forge.Template = Forge.templateFrom(File(assets, "$id/meta.json").readText()) { File(assets, "$id/$it").readText() }
    private fun ids(index: String): List<String> { val a = JSONArray(File(assets, index).readText()); return (0 until a.length()).map { a.getString(it) } }
    private fun project(t: Forge.Template, id: String = "box-" + t.id): Forge.Project {
        val pk = Forge.pkgFor(Forge.folderName(t.title) + if (t.stack == AppStack.JAVA_XML) "" else t.stack.badge)
        return Forge.Project(id, t.title, pk, t.color, Forge.render(t, t.title, pk), t.permissions, t.id, emptyList(), emptyList(), 0L, 0L, stack = t.stack)
    }
    private fun zipEntries(bytes: ByteArray): LinkedHashMap<String, String> {
        val m = LinkedHashMap<String, String>()
        java.util.zip.ZipInputStream(bytes.inputStream()).use { z -> while (true) { val e = z.nextEntry ?: break; m[e.name] = z.readBytes().toString(Charsets.UTF_8) } }
        return m
    }

    // ------------------------------------------------------------------ words + Auto
    @Test fun stackWords() {
        assertEquals("kotlin", Stacks.spoken("JARVIS kotlin mein calculator app banao"))
        assertEquals("compose", Stacks.spoken("jetpack compose mein notes app bana do"))
        assertEquals("compose", Stacks.spoken("kotlin compose wala todo app"))
        assertEquals("java", Stacks.spoken("java xml mein counter app"))
        assertEquals("kotlin", Stacks.spoken("कोटलिन में ऐप बनाओ"))
        assertNull(Stacks.spoken("ek calculator app bana"))
        assertEquals("calculator app banao", Stacks.strip("kotlin mein calculator app banao"))
        assertEquals("ek notes app bana do", Stacks.strip("ek notes app jetpack compose mein bana do"))
        assertEquals("todo app", Stacks.strip("todo app in Kotlin + XML"))
        // bare commands → the picker
        assertEquals("kotlin", Stacks.command("kotlin mein banao")); assertEquals("compose", Stacks.command("JARVIS compose mein banao"))
        assertEquals("java", Stacks.command("language java karo")); assertEquals("compose", Stacks.command("jetpack compose use karo"))
        assertEquals(Stacks.AUTO, Stacks.command("language auto karo"))
        assertNull(Stacks.command("kotlin mein calculator app banao")); assertNull(Stacks.command("ek calculator app bana")); assertNull(Stacks.command("java"))
        // the parser: build keeps its stack words in the idea; a bare command needs the builder context or the word language
        val b = ForgeParser.parse("JARVIS kotlin mein calculator app banao", ForgeParser.Ctx())!!
        assertEquals(ForgeParser.Kind.BUILD, b.kind); assertEquals("kotlin", Stacks.spoken(b.text))
        assertEquals(ForgeParser.Kind.STACK, ForgeParser.parse("compose mein banao", ForgeParser.Ctx(screenOpen = true))!!.kind)
        assertEquals("compose", ForgeParser.parse("compose mein banao", ForgeParser.Ctx(screenOpen = true))!!.idea)
        assertEquals(ForgeParser.Kind.STACK, ForgeParser.parse("app ki language kotlin karo", ForgeParser.Ctx())!!.kind)
        assertNull(ForgeParser.parse("kotlin mein banao", ForgeParser.Ctx()))   // no app context → not hijacked
    }

    @Test fun autoPicks() {
        assertEquals(AppStack.JAVA_XML, Stacks.auto("ek simple calculator app bana"))
        assertEquals(AppStack.COMPOSE, Stacks.auto("modern sundar UI wala expense tracker app banao"))
        assertEquals(AppStack.COMPOSE, Stacks.auto("habit app with cards and smooth animations"))
        assertEquals(AppStack.JAVA_XML, Stacks.auto("sundar app jo offline chale"))
        assertEquals(AppStack.JAVA_XML, Stacks.auto("todo app"))
        assertEquals(AppStack.KOTLIN_XML, Stacks.resolve("java", "kotlin mein todo app"))   // his words beat the picker
        assertEquals(AppStack.COMPOSE, Stacks.resolve("compose", "todo app"))
        assertEquals(AppStack.JAVA_XML, Stacks.resolve(null, "todo app"))                   // default stays Java + XML
        assertEquals(AppStack.COMPOSE, Stacks.resolve(Stacks.AUTO, "premium dashboard app"))
        assertEquals("java", Stacks.cleanChoice("rust"))
    }

    // ------------------------------------------------------------------ CodeAssist model per stack
    @Test fun moduleTomlMirrorsCodeAssistTemplates() {
        // Compose: byte-for-byte what `codeassist create --template compose-app` writes, except namespace + languageLevel kept + names
        val ca = File(res, "codeassist_compose-app_module.toml").readText().replace("namespace = \"com.example.t\"", "namespace = \"com.nishant.x\"")
        assertEquals(ca, Stacks.moduleToml(AppStack.COMPOSE, "com.nishant.x"))
        // Java: identical to v1.41's verified Caproj.moduleToml
        assertEquals(Caproj.moduleToml("com.nishant.x"), Stacks.moduleToml(AppStack.JAVA_XML, "com.nishant.x"))
        // Kotlin + XML: v1.41 layout + kotlin-stdlib dependency (the way CodeAssist writes it), JAVA_8 like his JARVIS ULTRA
        val k = Stacks.moduleToml(AppStack.KOTLIN_XML, "com.nishant.x")
        assertTrue(k.contains("[dependencies]\nimplementation = [\"kotlin-stdlib\"]\n\n[android]"))
        assertTrue(k.contains("languageLevel = \"JAVA_8\"") && k.contains("java = [\"src/main/java\", \"src/main/kotlin\"]") && !k.contains("compose = true"))
        val andr = File(res, "codeassist_android-app_module.toml").readText()
        for (sec in listOf("[sourceSets.androidTest]", "[sourceSets.debug]", "[sourceSets.main]", "[sourceSets.release]", "[sourceSets.test]")) assertTrue(sec, andr.contains(sec) && k.contains(sec))
    }

    @Test fun caprojPerStack() {
        val k = project(tpl("notes_kt")); val c = project(tpl("calculator_compose"))
        for (p in listOf(k, c)) {
            val e = zipEntries(Caproj.bytes(p, "", 42L))
            assertEquals("manifest.json", e.keys.first())
            val ws = JSONObject(e.getValue("project/.platform/workspace.json"))
            assertEquals("native", ws.getJSONArray("projects").getJSONObject(0).getString("buildSystem"))
            assertTrue(e.keys.none { it.endsWith(".gradle") || it.contains("libraries.json") || it.contains("sdks.json") || it.contains("kotlin-stdlib") && it.endsWith(".jar") })
            assertTrue(e.keys.any { it.startsWith("project/app/src/main/kotlin/${p.pkgPath}/") && it.endsWith("MainActivity.kt") })
            assertEquals(Stacks.moduleToml(p.stack, p.pkg), e.getValue("project/app/module.toml"))
            assertTrue(e.getValue("project/README.md").contains(if (p.stack == AppStack.COMPOSE) "internet once" else "Kotlin + XML"))
            val mf = e.getValue("project/app/src/main/AndroidManifest.xml")
            assertTrue(mf.contains(".MainActivity") && mf.contains("android.intent.category.LAUNCHER"))
        }
        assertTrue(zipEntries(Caproj.bytes(k, "", 1L)).getValue("project/app/src/main/AndroidManifest.xml").contains(".NoteActivity"))
        // gradle files (zip / Android Studio fallback) carry the Kotlin / Compose plugins
        assertTrue(k.files.getValue("app/build.gradle").contains("org.jetbrains.kotlin.android"))
        assertTrue(c.files.getValue("app/build.gradle").contains("org.jetbrains.kotlin.plugin.compose") && c.files.getValue("app/build.gradle").contains("material3:1.4.0"))
        // the project remembers its stack (JSON round trip); an old v1.41 project without the field reads as Java
        assertEquals(AppStack.COMPOSE, Forge.Project.parse(c.toJson())!!.stack)
        val old = JSONObject(project(tpl("counter")).toJson()).apply { remove("stack") }.toString()
        assertEquals(AppStack.JAVA_XML, Forge.Project.parse(old)!!.stack)
        val oldKt = JSONObject(k.toJson()).apply { remove("stack") }.toString()
        assertEquals(AppStack.KOTLIN_XML, Forge.Project.parse(oldKt)!!.stack)
    }

    // ------------------------------------------------------------------ templates: every stack clean, ports present
    @Test fun everyTemplateOfEveryStackIsClean() {
        val all = ids("index.json").map { tpl(it) } + ids("index_stacks.json").map { tpl(it) }
        assertEquals(11, ids("index.json").size)
        val kt = all.filter { it.stack == AppStack.KOTLIN_XML }.map { it.id }; val co = all.filter { it.stack == AppStack.COMPOSE }.map { it.id }
        assertTrue(kt.toString(), kt.size >= 4 && kt.containsAll(listOf("calculator_kt", "todo_kt", "notes_kt", "counter_kt")))
        assertTrue(co.toString(), co.size >= 4 && co.containsAll(listOf("calculator_compose", "todo_compose", "notes_compose", "counter_compose")))
        for (t in all) {
            val p = project(t)
            val issues = ForgePro.allIssues(p.files, p.pkg, p.stack)
            assertTrue("${t.id}: $issues", issues.isEmpty())
            assertEquals(t.id, t.stack, Stacks.detect(p.files))
            val (fixed, notes) = Rules.fix(p.files, p.pkg, p.stack)
            assertTrue("${t.id} needed no rule fixes: $notes", notes.isEmpty() || notes.all { it.contains("escape") })
            assertEquals(t.id, Forge.activitiesIn(fixed, p.pkg).toSet(), t.activities.toSet())
        }
        // "kotlin mein calculator" finds the Kotlin calculator, "compose mein todo" the Compose todo
        val kts = all.filter { it.stack == AppStack.KOTLIN_XML }; val cos = all.filter { it.stack == AppStack.COMPOSE }
        assertEquals("calculator_kt", Forge.matchTemplate(Stacks.strip("kotlin mein calculator app banao"), kts)!!.id)
        assertEquals("todo_compose", Forge.matchTemplate(Stacks.strip("compose mein todo app bana"), cos)!!.id)
        assertTrue(Forge.extraWishes(Stacks.strip("kotlin mein calculator app banao"), kts.first { it.id == "calculator_kt" }).isEmpty())
    }

    // ------------------------------------------------------------------ the Kotlin / Compose checker
    private val pk = "com.nishant.demo"
    private fun kt(name: String, body: String) = Stacks.ktPath(pk, name) to body
    private val layout = "app/src/main/res/layout/activity_main.xml" to """<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android" android:layout_width="match_parent" android:layout_height="match_parent" android:orientation="vertical">
    <TextView android:id="@+id/txt" android:layout_width="wrap_content" android:layout_height="wrap_content" />
    <Button android:id="@+id/btn" android:layout_width="wrap_content" android:layout_height="wrap_content" android:onClick="tap" />
</LinearLayout>
"""
    private val goodKt = """package $pk

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.TextView

class MainActivity : Activity() {
    private var n = 0
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        findViewById<Button>(R.id.btn).text = "+"
    }
    fun tap(v: View) { n++; findViewById<TextView>(R.id.txt).text = "Count: ${'$'}{if (n > 1) "${'$'}n baar" else "ek"}" }
}
"""
    private fun base(stack: AppStack) = Forge.scaffold("Demo", pk, "#7C3AED", stack) + layout
    private fun ktIssues(files: Map<String, String>, stack: AppStack = AppStack.KOTLIN_XML): String {
        val f = Forge.normalize(files, pk, "Demo", "#7C3AED", emptyList(), stack)
        return ForgePro.allIssues(f, pk, stack).joinToString("\n")
    }

    @Test fun kotlinCheckerCatchesWhatBreaksCodeAssist() {
        assertEquals("", ktIssues(base(AppStack.KOTLIN_XML) + kt("MainActivity.kt", goodKt)))
        assertTrue(Stacks.balancedKt(goodKt))   // string template with nested quotes + braces
        fun bad(body: String, stack: AppStack = AppStack.KOTLIN_XML) = ktIssues(base(stack) + kt("MainActivity.kt", body), stack)
        assertTrue(bad(goodKt.replace("import android.widget.TextView", "import android.widget.TextView\nimport kotlinx.android.synthetic.main.activity_main.*")).contains("synthetic"))
        assertTrue(bad(goodKt.replace("class MainActivity", "@Parcelize class MainActivity")).contains("kapt"))
        assertTrue(bad(goodKt.replace("import android.app.Activity", "import androidx.appcompat.app.AppCompatActivity").replace(": Activity()", ": AppCompatActivity()")).contains("androidx"))
        assertTrue(bad(goodKt.replace("findViewById<Button>(R.id.btn)", "findViewById<Button>(R.id.txt)")).contains("<TextView>"))
        assertTrue(bad(goodKt.replace("R.id.btn", "R.id.missing")).contains("R.id.missing"))
        assertTrue(bad(goodKt.replace("fun tap(v: View)", "fun tapp(v: View)")).contains("onClick=\"tap\""))
        assertTrue(bad(goodKt.replace("private var n = 0", "private lateinit var n: Int")).contains("lateinit"))
        assertTrue(bad(goodKt.replace("findViewById<Button>(R.id.btn).text = \"+\"", "Button b = (Button) findViewById(R.id.btn);")).let { it.contains("Java") || it.contains("cast") })
        assertTrue(bad(goodKt.dropLast(3)).contains("adhoore"))
        assertTrue(bad(goodKt.replace("R.layout.activity_main", "R.layout.main")).contains("R.layout.main"))
        // Java project with a .kt still flagged (v1.40 rule kept for the Java stack); a Kotlin project accepts Java helpers (mixed)
        val javaIssues = ForgePro.allIssues(project(tpl("counter")).files + kt("Extra.kt", "package $pk\nclass Extra"), project(tpl("counter")).pkg, AppStack.JAVA_XML)
        assertTrue(javaIssues.toString().contains("Kotlin"))
    }

    private val composeGood = """package $pk

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { Hello() }
    }
}

@Composable
fun Hello() { Text("Namaste") }
"""

    @Test fun composeCheckerAndFixes() {
        val b = Forge.scaffold("Demo", pk, "#7C3AED", AppStack.COMPOSE)
        fun issues(body: String) = ktIssues(b + kt("MainActivity.kt", body), AppStack.COMPOSE)
        assertEquals("", issues(composeGood))
        assertTrue(issues(composeGood.replace("import androidx.compose.material3.Text", "import androidx.compose.material3.Text\nimport androidx.compose.material.icons.Icons")).contains("material-icons"))
        assertTrue(issues(composeGood.replace("androidx.compose.material3.Text", "androidx.compose.material.Text")).contains("Material 2"))
        assertTrue(issues(composeGood.replace("setContent { Hello() }", "setContentView(android.R.layout.simple_list_item_1)")).contains("setContent"))
        assertTrue(issues(composeGood.replace("ComponentActivity()", "android.app.Activity()").replace("import androidx.activity.ComponentActivity\n", "")).contains("ComponentActivity"))
        assertTrue(issues(composeGood.replace("import androidx.compose.runtime.Composable", "import androidx.navigation.compose.NavHost\nimport androidx.compose.runtime.Composable")).contains("androidx library"))
        assertTrue(issues(composeGood.replace("@Composable\n", "")).contains("@Composable"))
        // Compose code in a Kotlin + XML project is called out
        assertTrue(ktIssues(base(AppStack.KOTLIN_XML) + kt("MainActivity.kt", composeGood), AppStack.KOTLIN_XML).contains("stack Compose"))
        // rule fixes: imports a free model forgets + @OptIn for TopAppBar
        val lazy = """package $pk

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { Screen() }
    }
}

@Composable
fun Screen() {
    var n by remember { mutableStateOf(0) }
    val list = remember { mutableStateListOf("a", "b") }
    Scaffold(topBar = { TopAppBar(title = { Text("Demo") }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${'$'}n", fontSize = 40.sp, fontWeight = FontWeight.Bold, color = Color(0xFF7C3AED))
            Button(onClick = { n++ }) { Text("+1") }
            Spacer(Modifier.height(8.dp))
            LazyColumn { items(list) { Text(it) } }
        }
    }
}
"""
        val (fixed, notes) = Rules.fix(b + kt("MainActivity.kt", lazy), pk, AppStack.COMPOSE)
        val f = fixed.getValue(Stacks.ktPath(pk, "MainActivity.kt"))
        for (imp in listOf("android.os.Bundle", "androidx.activity.compose.setContent", "androidx.compose.runtime.Composable", "androidx.compose.runtime.getValue", "androidx.compose.runtime.setValue",
            "androidx.compose.runtime.remember", "androidx.compose.runtime.mutableStateOf", "androidx.compose.runtime.mutableStateListOf", "androidx.compose.material3.Scaffold",
            "androidx.compose.material3.TopAppBar", "androidx.compose.foundation.layout.Column", "androidx.compose.ui.Modifier", "androidx.compose.foundation.layout.padding",
            "androidx.compose.foundation.layout.fillMaxSize", "androidx.compose.ui.Alignment", "androidx.compose.ui.unit.sp", "androidx.compose.ui.unit.dp", "androidx.compose.ui.text.font.FontWeight",
            "androidx.compose.ui.graphics.Color", "androidx.compose.material3.Button", "androidx.compose.foundation.layout.Spacer", "androidx.compose.foundation.layout.height",
            "androidx.compose.foundation.lazy.LazyColumn", "androidx.compose.foundation.lazy.items"))
            assertTrue("missing import $imp\n$f", f.contains("import $imp\n"))
        assertFalse(f.contains("import android.graphics.Color")); assertFalse(f.contains("import android.widget.Button"))
        assertTrue(f.startsWith("@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)"))
        assertTrue(notes.toString(), notes.any { it.contains("OptIn") })
        // after normalize the package line sits under @file: and nothing is left for the checker
        assertEquals("", ForgePro.allIssues(Forge.normalize(fixed, pk, "Demo", "#7C3AED", emptyList(), AppStack.COMPOSE), pk, AppStack.COMPOSE).joinToString())
        // Kotlin + XML: android imports only, never androidx
        val (kf, _) = Rules.fix(base(AppStack.KOTLIN_XML) + kt("MainActivity.kt", goodKt.replace("import android.widget.Button\n", "").replace("import android.view.View\n", "") +
            "\nfun toast(a: Activity) { Toast.makeText(a, \"hi\", Toast.LENGTH_SHORT).show(); a.startActivity(Intent(a, MainActivity::class.java)) }\n"), pk, AppStack.KOTLIN_XML)
        val kk = kf.getValue(Stacks.ktPath(pk, "MainActivity.kt"))
        for (imp in listOf("android.widget.Button", "android.view.View", "android.widget.Toast", "android.content.Intent")) assertTrue(imp + "\n" + kk, kk.contains("import $imp\n"))
        assertFalse(kk.contains("import androidx"))
    }

    @Test fun kotlinPathsAndNormalize() {
        assertEquals("app/src/main/kotlin/com/nishant/demo/MainActivity.kt", Forge.fullPath("kotlin/MainActivity.kt", pk))
        assertEquals("app/src/main/kotlin/com/nishant/demo/HomeScreen.kt", Forge.fullPath("java/HomeScreen.kt", pk))
        assertEquals("kotlin/MainActivity.kt", Forge.shortPath("app/src/main/kotlin/com/nishant/demo/MainActivity.kt"))
        assertEquals("kotlin/X.kt", ForgePro.cleanPath("app/src/main/kotlin/com/x/X.kt"))
        val r = Forge.parseReply("<<<NAME>>> Demo\n<<<FILE kotlin/MainActivity.kt>>>\npackage com.wrong.pkg\n\nimport com.wrong.pkg.R\nclass MainActivity\n<<<END>>>\n<<<FILE java/Helper.java>>>\npackage x;\npublic class Helper {}\n<<<END>>>", pk)
        val f = Forge.normalize(Forge.apply(emptyMap(), r.ops).files + ("app/src/main/java/com/nishant/demo/Old.kt" to "class Old"), pk, "Demo", "#7C3AED", emptyList(), AppStack.KOTLIN_XML)
        val main = f.getValue("app/src/main/kotlin/com/nishant/demo/MainActivity.kt")
        assertTrue(main.startsWith("package com.nishant.demo\n")); assertFalse(main.contains("import com.wrong.pkg.R"))
        assertTrue(f.containsKey("app/src/main/kotlin/com/nishant/demo/Old.kt"))   // moved under src/main/kotlin
        assertTrue(f.getValue("app/src/main/java/com/nishant/demo/Helper.java").startsWith("package com.nishant.demo;"))
        assertEquals(listOf("MainActivity", "Second"), Forge.activitiesIn(mapOf(
            Stacks.ktPath(pk, "MainActivity.kt") to "class MainActivity : ComponentActivity() {}",
            Stacks.ktPath(pk, "Base.kt") to "abstract class Base : Activity()",
            Stacks.ktPath(pk, "Second.kt") to "class Second : Base() {}",
            Stacks.ktPath(pk, "Util.kt") to "class Util(val n: Int) : Any()"), pk))
    }

    @Test fun mixedJavaAndKotlin() {
        // the Java notes app with its NoteStore rewritten in Kotlin (@JvmStatic) — CodeAssist builds Java ↔ Kotlin both ways
        val p = mixed()
        assertEquals("", ForgePro.allIssues(p.files, p.pkg, AppStack.KOTLIN_XML).joinToString())
        assertEquals(AppStack.KOTLIN_XML, Stacks.detect(p.files))
        assertTrue(p.files.keys.any { it.endsWith("MainActivity.java") } && p.files.keys.any { it.endsWith("NoteStore.kt") })
        System.getenv("FORGE_OUT")?.let { d -> File(d, "caproj").mkdirs(); File(d, "caproj/NotesMixed_Kotlin.caproj").writeBytes(Caproj.bytes(p, now = 1L)) }
    }

    private fun mixed(): Forge.Project {
        val j = tpl("notes"); val k = tpl("notes_kt")
        val pk = Forge.pkgFor("NotesMixed")
        val files = LinkedHashMap(Forge.render(j, "Notes Mixed", pk, j.color))
        files.remove("app/src/main/java/${pk.replace('.', '/')}/NoteStore.java")
        files[Stacks.ktPath(pk, "NoteStore.kt")] = k.files.getValue("kotlin/NoteStore.kt").replace("__PKG__", pk).replace(Regex("(?m)^(\\s+)fun (load|find|save|delete)"), "$1@JvmStatic fun $2")
        return Forge.Project("mixed", "Notes Mixed", pk, j.color, Forge.normalize(files, pk, "Notes Mixed", j.color, emptyList(), AppStack.KOTLIN_XML), emptyList(), null, emptyList(), emptyList(), 0L, 0L, stack = AppStack.KOTLIN_XML)
    }

    // ------------------------------------------------------------------ Kotlin build errors (CodeAssist's own output) → fix loop
    @Test fun kotlinBuildErrorsFromCodeAssist() {
        val log = File(res, "kotlin_build_error.log").readText()
        assertTrue(Forge.looksLikeBuildError(log))
        val e = Forge.parseErrors(log)
        assertTrue(e.toString(), e.any { it.file == "MainActivity.kt" && it.line == 16 && it.message.contains("Unresolved reference 'labell'") })
        assertTrue(e.any { it.message.contains("Initializer type mismatch") })
        val p = project(tpl("counter_kt"))
        assertEquals(p.files.keys.first { it.endsWith("MainActivity.kt") }, Forge.pathFor(p, "MainActivity.kt"))
        val fp = Forge.fixPrompt(p, e, log)
        assertTrue(fp.contains("Kotlin + XML") && fp.contains("<<<FILE kotlin/MainActivity.kt>>>"))
        assertTrue(Forge.explainPrompt(project(tpl("counter_compose")), "ye code samjhao").contains("Jetpack Compose"))
        assertTrue(Forge.editPrompt(project(tpl("todo_compose")), "dark mode add karo").contains("Kotlin + Jetpack Compose"))
        // auto fix loop sees a Kotlin failure on CodeAssist's screen as a NEW error
        val (w, step) = Forge.watchStep(Forge.Watch(), "MainActivity.kt:16:52: error: Unresolved reference 'labell'.\nKotlin compilation failed with 1 errors\nBUILD FAILED in 2.4s")
        assertEquals(Forge.Step.FIX, step); assertEquals(1, w.rounds)
    }

    // ------------------------------------------------------------------ prompts per stack (router roles get the stack's own rules)
    @Test fun promptsPerStack() {
        val kS = ForgePro.system(pk, "Demo", AppStack.KOTLIN_XML); val cS = ForgePro.system(pk, "Demo", AppStack.COMPOSE); val jS = ForgePro.system(pk, "Demo")
        assertTrue(jS.contains("Java 8 only") && jS == Forge.system(pk, "Demo") + "\n\n" + ForgePro.EXTRA_RULES + "\n\n" + DesignFloor.ANDROID)   // v1.59 design floor rides every stack
        assertTrue(kS.contains("KOTLIN with XML layouts") && kS.contains("findViewById<Button>") && kS.contains("NO kapt") && kS.contains("kotlin/<Name>.kt") && !kS.contains("Java 8 only"))
        assertTrue(cS.contains("JETPACK COMPOSE") && cS.contains("ComponentActivity") && cS.contains("NO material-icons") && cS.contains("Material 3") && cS.contains("setContent"))
        assertTrue(ForgePro.contractPrompt("todo", null, pk, AppStack.COMPOSE).contains("kotlin/MainActivity.kt") && ForgePro.contractPrompt("todo", null, pk, AppStack.COMPOSE).contains("No XML layouts"))
        assertTrue(ForgePro.reviewPrompt(emptyMap(), pk, AppStack.KOTLIN_XML).contains("Kotlin + XML"))
        assertTrue(Forge.planPrompt("todo", AppStack.COMPOSE).contains("Jetpack Compose"))
        assertTrue(Forge.buildPrompt("todo", null, AppStack.KOTLIN_XML).contains("kotlin/MainActivity.kt"))
        // few-shot comes from the same stack's verified template
        assertTrue(ForgePro.fewShot(tpl("counter_compose")).contains("<<<FILE kotlin/MainActivity.kt>>>"))
    }

    // ------------------------------------------------------------------ mock provider end to end: Kotlin + XML and Compose
    private fun answer(t: String, prov: String = "groq") = FreeAi.Answer(t, prov, if (prov == "groq") "Groq" else "OpenRouter", if (prov == "groq") "openai/gpt-oss-120b" else "poolside/laguna-s-2.1:free", false, emptyList())

    @Test fun mockGenerationKotlinXml() {
        val pkg = "com.nishant.watertracker"
        val calls = ArrayList<String>()
        val caller = ForgePro.Caller { role, system, user, _, accept ->
            calls.add(role.name + ":" + user.substringAfter("Now write ONLY these complete files: ", "").substringBefore(". Use").take(200))
            assertTrue(system.contains(if (role == FreeAi.Role.PLAN) "JSON" else "KOTLIN with XML layouts"))
            val a = when {
                role == FreeAi.Role.PLAN -> answer(MockKt.CONTRACT)
                user.contains("Your files have problems JARVIS found") -> answer(MockKt.REPAIR)
                user.startsWith("You are reviewing") -> answer("<<<OK>>>")
                user.contains("ONLY these complete files: res/") -> answer(MockKt.RES, "openrouter")
                user.contains("ONLY these complete files: kotlin/WaterStore.kt") -> answer(MockKt.STORE, "openrouter")
                user.contains("ONLY these complete files: kotlin/HistoryActivity.kt") -> answer(MockKt.HISTORY, "openrouter")
                user.contains("ONLY these complete files: kotlin/MainActivity.kt") -> answer(MockKt.MAIN, "openrouter")
                else -> throw AssertionError("unexpected call: " + user.take(200))
            }
            if (accept != null) assertTrue("rejected answer for " + role + ": " + user.takeLast(600) + "\n=> " + a.text.take(300), accept(a.text))
            a
        }
        val p0 = Forge.Project("wt", "Water Tracker", pkg, "#0EA5E9", Forge.scaffold("Water Tracker", pkg, "#0EA5E9", AppStack.KOTLIN_XML), emptyList(), null, emptyList(), emptyList(), 0L, 0L, stack = AppStack.KOTLIN_XML)
        val out = ForgePro.build("paani peene ka tracker app kotlin mein, history screen ke saath", null, p0, ForgePro.fewShot(tpl("counter_kt")), caller)
        assertTrue(out.issues.toString(), out.issues.isEmpty())
        assertEquals(4, out.chunks); assertEquals(1, out.rounds); assertTrue(out.reviewed)
        assertTrue(out.ruleFixes.toString(), out.ruleFixes.any { it.contains("MainActivity.kt") && it.contains("Toast") && it.contains("Intent") })
        assertTrue(out.ruleFixes.any { it.contains("escape") })
        val p = Forge.commit(p0.copy(name = out.name), out.files, "build", 1L, "water", out.perms)
        val main = p.files.getValue(Stacks.ktPath(pkg, "MainActivity.kt"))
        assertTrue(main.contains("findViewById<TextView>(R.id.btnTheme)") && !main.contains("import com.nishant.watertracker.R"))
        assertTrue(p.files.getValue("app/src/main/AndroidManifest.xml").contains(".HistoryActivity"))
        assertEquals(listOf("PLAN:", "CODE:res/values/strings.xml, res/layout/activity_main.xml, res/layout/activity_history.xml", "CODE:kotlin/WaterStore.kt", "CODE:kotlin/HistoryActivity.kt", "CODE:kotlin/MainActivity.kt", "FIX:", "FIX:"), calls)
        System.getenv("FORGE_OUT")?.let { d -> File(d, "caproj").mkdirs(); File(d, "caproj/WaterTracker_Kotlin_EDITH_mock.caproj").writeBytes(Caproj.bytes(p, now = 1L)) }
    }

    @Test fun mockGenerationCompose() {
        val pkg = "com.nishant.habitstreak"
        val caller = ForgePro.Caller { role, system, user, _, accept ->
            if (role != FreeAi.Role.PLAN) assertTrue(system.contains("JETPACK COMPOSE"))
            val a = when {
                role == FreeAi.Role.PLAN -> answer(MockCompose.CONTRACT)
                user.contains("Your files have problems JARVIS found") -> { assertTrue(user.contains("material-icons")); answer(MockCompose.REPAIR) }
                user.startsWith("You are reviewing") -> { assertTrue(user.contains("Jetpack Compose")); answer("<<<OK>>>") }
                user.contains("ONLY these complete files: kotlin/") -> answer(MockCompose.FILES, "openrouter")
                else -> throw AssertionError("unexpected call: " + user.take(200))
            }
            if (accept != null) assertTrue("rejected answer for " + role + ": " + user.takeLast(600) + "\n=> " + a.text.take(300), accept(a.text))
            a
        }
        val p0 = Forge.Project("hs", "Habit Streak", pkg, "#10B981", Forge.scaffold("Habit Streak", pkg, "#10B981", AppStack.COMPOSE), emptyList(), null, emptyList(), emptyList(), 0L, 0L, stack = AppStack.COMPOSE)
        val out = ForgePro.build("compose mein habit streak app, modern cards", null, p0, ForgePro.fewShot(tpl("todo_compose")), caller)
        assertTrue(out.issues.toString(), out.issues.isEmpty())
        assertEquals(1, out.chunks); assertEquals(1, out.rounds)
        assertTrue(out.ruleFixes.toString(), out.ruleFixes.any { it.contains("HabitScreen.kt") && it.contains("OptIn") } && out.ruleFixes.any { it.contains("getValue") })
        val p = Forge.commit(p0.copy(name = out.name), out.files, "build", 1L, "habit", out.perms)
        val screen = p.files.getValue(Stacks.ktPath(pkg, "HabitScreen.kt"))
        assertFalse(screen.contains("Icons.")); assertTrue(screen.contains("import androidx.compose.ui.unit.sp"))
        assertTrue(p.files.keys.none { it.contains("/res/layout/") })
        System.getenv("FORGE_OUT")?.let { d -> File(d, "caproj").mkdirs(); File(d, "caproj/HabitStreak_Compose_EDITH_mock.caproj").writeBytes(Caproj.bytes(p, now = 1L)) }
    }

    // ------------------------------------------------------------------ box harness: every template of every stack as JARVIS writes it
    @Test fun boxDumpAllStacks() {
        val d = System.getenv("FORGE_OUT") ?: return
        File(d, "caproj").mkdirs()
        for (id in ids("index.json") + ids("index_stacks.json")) {
            val t = tpl(id); val p = project(t)
            File(d, "caproj/${Forge.folderName(t.title)}_${t.stack.badge}.caproj").writeBytes(Caproj.bytes(p, now = 1L))
        }
        // the two samples for Nishant
        File(d, "Calculator_Kotlin.caproj").writeBytes(Caproj.bytes(project(tpl("calculator_kt")).let { it.copy(name = "Calculator Kotlin", pkg = "com.nishant.calculatorkotlin", files = Forge.render(tpl("calculator_kt"), "Calculator Kotlin", "com.nishant.calculatorkotlin")) }, now = System.currentTimeMillis()))
        File(d, "Calculator_Compose.caproj").writeBytes(Caproj.bytes(project(tpl("calculator_compose")).let { it.copy(name = "Calculator Compose", pkg = "com.nishant.calculatorcompose", files = Forge.render(tpl("calculator_compose"), "Calculator Compose", "com.nishant.calculatorcompose")) }, now = System.currentTimeMillis()))
    }
}
