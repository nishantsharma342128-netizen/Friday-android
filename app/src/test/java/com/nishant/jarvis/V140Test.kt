package com.nishant.jarvis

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

/** v1.40 EDITH × CodeAssist: routing, templates (render + validate), normalize, Gemini reply parser, patches, error parser, zip, intents. Pure JVM. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V140Test {
    private val assets = File("src/main/assets/forge")
    private fun templates(): List<Forge.Template> {
        val ids = org.json.JSONArray(File(assets, "index.json").readText())
        return (0 until ids.length()).map { i -> val id = ids.getString(i); Forge.templateFrom(File(assets, "$id/meta.json").readText()) { File(assets, "$id/$it").readText() } }
    }
    private val res = File("src/test/resources/v140")

    private val active = ForgeParser.Ctx(active = true, hasProjects = true)
    private val none = ForgeParser.Ctx()
    private fun k(t: String, c: ForgeParser.Ctx = none) = ForgeParser.parse(t, c)?.kind

    @Test fun buildPhrasesRouteToAndroidApps() {
        val build = listOf(
            "ISHA ek calculator app bana", "Jarvis ek todo app banao jisme dark mode ho", "app banao expense tracker", "mujhe ek notes app chahiye",
            "ek quiz app bana do", "make me a stopwatch app", "build an android app for expense tracking", "ek android app banao jo mera paani peene ka reminder de",
            "एक कैलकुलेटर ऐप बनाओ", "codeassist mein ek counter app bana", "edith ek video trimmer app bana", "photo editor app bana do", "ek video player app banao",
            "edith mere liye ek bmi calculator app bana do", "flashlight app banao", "ek game app bana do", "jarvis ek audio recorder app banao", "create an app for my notes",
            "Edith ek tip calculator app bnao", "मुझे एक टूडू ऐप चाहिए")
        for (t in build) assertEquals(t, ForgeParser.Kind.BUILD, k(t))
        assertEquals(20, build.size)
    }

    @Test fun otherKindsNeedContext() {
        assertEquals(ForgeParser.Kind.EDIT, k("is app mein button add karo", active))
        assertEquals(ForgeParser.Kind.EDIT, k("is app mein dark mode add karo", active))
        assertEquals(ForgeParser.Kind.EDIT, k("app mein ek settings screen add karo", active))
        assertEquals(ForgeParser.Kind.EDIT, k("isme history feature daal do", active))
        assertEquals(ForgeParser.Kind.EDIT, k("button ka color blue kar do", ForgeParser.Ctx(active = true, screenOpen = true, hasProjects = true)))
        assertEquals(ForgeParser.Kind.FIX, k("error theek karo", active))
        assertEquals(ForgeParser.Kind.FIX, k("Jarvis error theek karo", ForgeParser.Ctx(caFront = true)))
        assertEquals(ForgeParser.Kind.FIX, k("build error aa gaya"))
        assertEquals(ForgeParser.Kind.FIX, k("codeassist mein error aa raha hai theek karo"))
        assertEquals(ForgeParser.Kind.FIX, k("isko fix karo", active))
        assertEquals(ForgeParser.Kind.LIST, k("mere apps dikhao"))
        assertEquals(ForgeParser.Kind.LIST, k("app builder kholo"))
        assertEquals(ForgeParser.Kind.LIST, k("codeassist projects dikhao"))
        assertEquals(ForgeParser.Kind.EXPLAIN, k("ye code samjhao", active))
        assertEquals(ForgeParser.Kind.EXPLAIN, k("MainActivity samjhao", active))
        assertEquals(ForgeParser.Kind.UNDO, k("undo karo", active))
        assertEquals(ForgeParser.Kind.SEND, k("codeassist mein bhejo", active))
        assertEquals(ForgeParser.Kind.TEMPLATES, k("ready apps dikhao"))
        assertEquals(ForgeParser.Kind.CONNECT, k("codeassist connect karo"))
        assertEquals(ForgeParser.Kind.CONNECT, k("code assist kaise jode"))
    }

    @Test fun negativesStayWithOldFeatures() {
        val no = listOf("ek website bana do", "ISHA ek portfolio website banao", "web app bana do", "mujhe ek landing page chahiye", "whatsapp kholo", "app lock lagao",
            "instagram app kholo", "app ka logo bana do", "shorts bana do", "video edit karo", "screen par kya hai", "calculator kholo", "app update karo",
            "youtube app open karo", "python code likho", "torch on karo", "jarvis app dark kar do", "mere samne kya hai", "WhatsApp connect karo", "html page bana do")
        for (t in no) assertNull(t, ForgeParser.parse(t, none))
        // without an app project / context these stay with the old flows
        assertNull(ForgeParser.parse("error theek karo", none))
        assertNull(ForgeParser.parse("is app mein dark mode add karo", none))
        assertNull(ForgeParser.parse("ye code samjhao", none))
        assertNull(ForgeParser.parse("undo karo", none))
        assertNull(ForgeParser.parse("python code mein error hai theek karo", active))
        assertNull(ForgeParser.parse("website ka error theek karo", active))
        // the old EDITH parser still owns websites; app asks still parse there too (the v1.40 hook runs first in Assistant)
        assertTrue(CommandParser.parse("ek website bana do") is Cmd.Edith)
    }

    @Test fun namesAndPackages() {
        val tps = templates(); val titles = tps.associate { it.id to it.title }
        assertEquals("Expense Tracker", Forge.nameFrom("ek expense tracker app bana jisme dark mode ho"))
        assertEquals("Expense Tracker", Forge.nameFrom("app banao expense tracker"))
        assertEquals("Paani Peene Reminder", Forge.nameFrom("ek android app banao jo mera paani peene ka reminder de"))
        assertEquals("Calculator", Forge.nameFrom("ek calculator app", "calculator", titles))
        assertEquals("com.nishant.expensetracker", Forge.pkgFor("ExpenseTracker"))
        assertEquals("com.nishant.expensetracker2", Forge.pkgFor("ExpenseTracker", listOf("com.nishant.expensetracker")))
        assertEquals("com.nishant.app2048", Forge.pkgFor("2048"))
        assertEquals("com.nishant.switchapp", Forge.pkgFor("Switch"))
        assertEquals("ExpenseTracker", Forge.folderName("Expense Tracker!"))
        assertEquals("expensetracker", Forge.caSlug("ExpenseTracker"))
        assertEquals("todo", Forge.matchTemplate("Jarvis ek todo app banao jisme dark mode ho", tps)?.id)
        assertTrue(Forge.extraWishes("todo app banao jisme dark mode ho", tps.first { it.id == "todo" }).isEmpty())
        assertEquals(listOf("categories"), Forge.extraWishes("todo app with categories", tps.first { it.id == "todo" }))
        assertEquals("tipcalc", Forge.matchTemplate("ek tip calculator app bana", tps)?.id)   // longest tag wins over "calculator"
        assertEquals("calculator", Forge.matchTemplate("एक कैलकुलेटर ऐप बनाओ", tps)?.id)
        assertEquals("trimmer", Forge.matchTemplate("edith ek video trimmer app bana", tps)?.id)
        assertNull(Forge.matchTemplate("ek expense tracker app bana", tps))
    }

    @Test fun everyTemplateRendersAndValidatesClean() {
        val tps = templates()
        assertEquals(11, tps.size)
        assertEquals(listOf("calculator", "todo", "notes", "timer", "counter", "tipcalc", "flashlight", "quiz", "recorder", "camera", "trimmer"), tps.map { it.id })
        for (tp in tps) {
            val pkg = "com.nishant." + tp.id
            val files = Forge.render(tp, tp.title, pkg)
            val issues = Forge.validate(files, pkg)
            assertTrue(tp.id + ": " + issues, Forge.errors(issues).isEmpty())
            assertTrue(files.containsKey("app/src/main/java/com/nishant/${tp.id}/MainActivity.java"))
            assertTrue(files.getValue("app/build.gradle").contains("namespace '$pkg'"))
            val m = files.getValue("app/src/main/AndroidManifest.xml")
            for (a in tp.activities) assertTrue("${tp.id} $a", m.contains("android:name=\".$a\""))
            for (p in tp.permissions) assertTrue(m.contains(p))
            assertFalse(m.contains("package="))
            assertEquals(Forge.render(tp, tp.title, pkg), files)   // deterministic
        }
        val notes = Forge.render(tps.first { it.id == "notes" }, "Notes", "com.nishant.notes")
        assertEquals(listOf("MainActivity", "NoteActivity"), Forge.activitiesIn(notes, "com.nishant.notes"))
    }

    @Test fun validatorCatchesWhatWouldBreakTheBuild() {
        val tp = templates().first { it.id == "counter" }
        val pkg = "com.nishant.counter"
        val ok = Forge.render(tp, "Counter", pkg)
        val main = "app/src/main/java/com/nishant/counter/MainActivity.java"
        fun errs(f: Map<String, String>) = Forge.errors(Forge.validate(f, pkg)).joinToString("\n")
        assertTrue(errs(ok + (main to ok.getValue(main).replace("R.id.plus", "R.id.plusX"))).contains("R.id.plusX"))
        assertTrue(errs(ok + (main to ok.getValue(main).replace("import android.app.Activity;", "import androidx.appcompat.app.AppCompatActivity;"))).contains("androidx"))
        assertTrue(errs(ok + (main to ok.getValue(main).replace("int[] goals", "var goals"))).contains("Java 10"))
        assertTrue(errs(ok + (main to ok.getValue(main).dropLast(30))).contains("adhoore"))
        assertTrue(errs(ok + ("app/src/main/res/layout/activity_main.xml" to "<LinearLayout><Button></LinearLayout>")).contains("XML toota"))
        assertTrue(errs(ok + ("app/src/main/java/com/nishant/counter/Extra.kt" to "class Extra")).contains("Kotlin"))
        assertTrue(errs(ok + (main to ok.getValue(main).replace("R.string.goal_fmt", "R.string.nahi_hai"))).contains("R.string.nahi_hai"))
        assertTrue(errs(ok + ("app/src/main/res/values/dup.xml" to "<resources><string name=\"reset\">x</string></resources>")).contains("do baar"))
        assertTrue(errs(ok - main).contains("MainActivity nahi"))
        assertTrue(errs(ok + (main to ok.getValue(main).replace("package com.nishant.counter;", "package com.example.counter;"))).contains("package line"))
        assertTrue(errs(ok + ("app/src/main/AndroidManifest.xml" to Forge.manifest(listOf("MainActivity", "GhostActivity"), emptyList()))).contains("GhostActivity"))
    }

    @Test fun normalizeFixesTypicalModelSlips() {
        val pkg = "com.nishant.bmi"
        val raw = File(res, "gemini_bmi_reply.txt").readText()
        val r = Forge.parseReply(raw, pkg)
        assertEquals("BMI Calculator", r.name)
        assertTrue(r.say.isNotBlank())
        assertEquals(listOf("android.permission.VIBRATE"), r.perms)
        val base = Forge.scaffold("BMI Calculator", pkg, "#22C55E")
        val applied = Forge.apply(base, r.ops)
        // the sample has the classic slips: wrong package line, an R import, app_name re-defined
        assertFalse(Forge.errors(Forge.validate(applied.files, pkg)).isEmpty())
        val fixed = Forge.normalize(applied.files, pkg, "BMI Calculator", "#22C55E", r.perms)
        assertEquals(emptyList<Forge.Issue>(), Forge.errors(Forge.validate(fixed, pkg)))
        assertTrue(fixed.getValue("app/src/main/java/com/nishant/bmi/MainActivity.java").startsWith("package com.nishant.bmi;"))
        assertFalse(fixed.getValue("app/src/main/java/com/nishant/bmi/MainActivity.java").contains("import com.example"))
        assertTrue(fixed.getValue("app/src/main/AndroidManifest.xml").contains("ResultActivity"))
        assertTrue(fixed.getValue("app/src/main/AndroidManifest.xml").contains("android.permission.VIBRATE"))
    }

    @Test fun expenseSampleTwoScreensValidates() {
        val pkg = "com.nishant.expensetracker"
        val r = Forge.parseReply(File(res, "gemini_expense_reply.txt").readText(), pkg)
        assertTrue(r.cutOff.isEmpty())
        val f = Forge.normalize(Forge.apply(Forge.scaffold("Expense Tracker", pkg, "#0EA5E9"), r.ops).files, pkg, "Expense Tracker", "#0EA5E9", r.perms)
        assertEquals(emptyList<Forge.Issue>(), Forge.errors(Forge.validate(f, pkg)))
        assertEquals(listOf("MainActivity", "AddExpenseActivity"), Forge.activitiesIn(f, pkg))
    }

    @Test fun replyParserPatchesAndCutOffs() {
        val pkg = "com.nishant.x"
        val reply = """<<<SAY>>> Button blue kar diya.
<<<PERMS>>> none
<<<PATCH res/layout/activity_main.xml>>>
<<<<<<< SEARCH
    android:textColor="#000000"
=======
    android:textColor="#2563EB"
>>>> REPLACE
<<<END>>>
<<<FILE java/Helper.java>>>
```java
package com.nishant.x;
public class Helper { }
```
<<<END>>>
<<<FILE java/Cut.java>>>
package com.nishant.x;
public class Cut {"""
        val r = Forge.parseReply(reply, pkg)
        assertEquals(3, r.ops.size)
        assertEquals("app/src/main/res/layout/activity_main.xml", r.ops[0].path)
        assertEquals("PATCH", r.ops[0].kind)
        assertEquals("package com.nishant.x;\npublic class Helper { }\n", r.ops[1].body)
        assertEquals(listOf("app/src/main/java/com/nishant/x/Cut.java"), r.cutOff)
        assertTrue(r.perms.isEmpty())
        val cur = mapOf("app/src/main/res/layout/activity_main.xml" to "<TextView\n        android:textColor=\"#000000\" />\n")
        val a = Forge.apply(cur, r.ops)
        assertTrue(a.files.getValue("app/src/main/res/layout/activity_main.xml").contains("#2563EB"))
        assertTrue(a.failed.isEmpty())
        // whitespace-tolerant
        assertEquals("a\n    x = 2;\nc", Forge.applyPatch("a\n    x = 1;\nc", "x = 1;", "x = 2;"))
        assertEquals("    if (a) {\n        b();\n    }", Forge.applyPatch("    if (a) {\n        c();\n    }", "if (a) {\n  c();\n}", "    if (a) {\n        b();\n    }"))
        assertNull(Forge.applyPatch("abc", "zzz", "y"))
        val failed = Forge.apply(cur, listOf(Forge.Op("PATCH", "app/src/main/res/layout/activity_main.xml", search = "nahi hai", replace = "x")))
        assertEquals(1, failed.failed.size)
        // unsafe paths are dropped
        assertTrue(Forge.parseReply("<<<FILE ../../etc/passwd>>>\nx\n<<<END>>>\n<<<FILE java/lower.java>>>\nx\n<<<END>>>", pkg).ops.isEmpty())
    }

    @Test fun buildErrorsAreParsed() {
        val ecj = File(res, "ecj_errors.txt").readText()
        val e = Forge.parseErrors(ecj)
        assertEquals(2, e.size)
        assertEquals("MainActivity.java", e[0].file); assertEquals(37, e[0].line); assertTrue(e[0].message.contains("cannot be resolved"))
        val javac = Forge.parseErrors("/storage/emulated/0/x/app/src/main/java/com/nishant/todo/MainActivity.java:42: error: cannot find symbol\n    symbol: variable txt\n1 error")
        assertEquals(1, javac.size); assertEquals(42, javac[0].line); assertEquals("MainActivity.java", javac[0].file)
        val aapt = Forge.parseErrors("ERROR: /data/user/0/com.tyron.code/files/codeassist/projects/todo/app/src/main/res/layout/activity_main.xml:12: AAPT: error: attribute android:backgroundTnt not found.")
        assertEquals(1, aapt.size); assertEquals("activity_main.xml", aapt[0].file); assertEquals(12, aapt[0].line)
        val kt = Forge.parseErrors("e: file:///storage/emulated/0/p/app/src/main/java/a/Main.kt:12:5 Unresolved reference: foo")
        assertEquals("Main.kt", kt[0].file)
        val res2 = Forge.parseErrors("error: resource string/titl (aka com.nishant.quiz:string/titl) not found.\nBuild failed")
        assertEquals(1, res2.size); assertNull(res2[0].file)
        assertTrue(Forge.looksLikeBuildError("Build failed: cannot find symbol"))
        assertFalse(Forge.looksLikeBuildError("Run successful. App installed."))
        assertTrue(Forge.parseErrors("warning: [deprecation] x in y has been deprecated").isEmpty())
        val p = Forge.Project("1", "Todo", "com.nishant.todo", "#000", mapOf("app/src/main/java/com/nishant/todo/MainActivity.java" to "x"))
        assertEquals("app/src/main/java/com/nishant/todo/MainActivity.java", Forge.pathFor(p, "MainActivity.java"))
    }

    @Test fun zipAndExportNeverCarrySecrets() {
        val tp = templates().first { it.id == "todo" }
        val files = Forge.render(tp, "Todo", "com.nishant.todo") + ("local.properties" to "sdk.dir=/x") + ("app/src/main/java/com/nishant/todo/Key.java" to "package com.nishant.todo; class Key { String k = \"AIzaSyTESTKEY1234567890abcdef\"; }")
        val p = Forge.Project("abc", "Todo", "com.nishant.todo", "#10B981", files, updated = 5L)
        val z = Forge.unzip(Forge.zip(p, secret = "AIzaSyTESTKEY1234567890abcdef"))
        assertTrue(z.keys.all { it.startsWith("Todo/") })
        assertTrue(z.containsKey("Todo/settings.gradle")); assertTrue(z.containsKey("Todo/app/src/main/AndroidManifest.xml"))
        assertTrue(z.containsKey("Todo/README.md")); assertTrue(z.containsKey("Todo/" + Forge.MARKER))
        assertFalse(z.keys.any { it.endsWith("local.properties") })
        assertFalse(z.values.any { it.contains("AIzaSyTESTKEY1234567890abcdef") })
        assertTrue(z.getValue("Todo/" + Forge.MARKER).contains("\"jarvis_project\": \"abc\""))
        // CodeAssist folder chosen by marker
        assertEquals("/ca/todo-2", Forge.pickCaFolder(p, mapOf("/ca/todo" to "{\"jarvis_project\": \"zzz\"}", "/ca/todo-2" to Forge.marker(p), "/ca/notes" to null)))
        assertNull(Forge.pickCaFolder(p, mapOf("/ca/todo" to null)))
        // project JSON round trip + versions / undo
        val p2 = Forge.commit(p, p.files + ("app/src/main/res/values/x.xml" to "<resources/>"), "x add", 10L, "x add karo")
        val back = Forge.Project.parse(p2.toJson())!!
        assertEquals(p2.files, back.files); assertEquals(1, back.versions.size); assertEquals(listOf("x add karo"), back.asks)
        assertEquals(p.files, Forge.undo(back, 11L)!!.files)
    }

    @Test fun codeAssistIntents() {
        val o = Forge.openZipSpec("content://com.nishant.jarvis.files/Todo.zip")
        assertEquals("android.intent.action.VIEW", o.action); assertEquals("com.tyron.code", o.pkg); assertEquals("application/zip", o.type); assertTrue(o.grantRead)
        val l = Forge.linkFolderSpec()
        assertEquals("android.intent.action.OPEN_DOCUMENT_TREE", l.action)
        assertEquals("content://com.tyron.code.documents/document/%2Fstorage%2Femulated%2F0%2FAndroid%2Fdata%2Fcom.tyron.code%2Ffiles%2Fcodeassist%2Fprojects", l.extras["android.provider.extra.INITIAL_URI"])
        assertEquals("market://details?id=com.tyron.code", Forge.playStoreSpec().data)
        assertEquals("https://play.google.com/store/apps/details?id=com.tyron.code", Forge.playStoreSpec(false).data)
        val s = Forge.shareZipSpec("content://x/y.zip"); assertEquals("content://x/y.zip", s.extras["android.intent.extra.STREAM"])
        assertTrue(Forge.steps(null, installed = false, linked = false).first().contains("Play Store"))
        assertTrue(Forge.steps(null, installed = true, linked = false).any { it.contains("Run") })
    }

    @Test fun planParser() {
        val p = Forge.parsePlan("NAME: Expense Tracker\nSCREENS: Home – list + total; Add – naya kharcha\nFEATURES: kharcha add; category; total; dark mode button\nPERMISSIONS: none", "X")
        assertEquals("Expense Tracker", p.name); assertEquals(2, p.screens.size); assertEquals(4, p.features.size); assertTrue(p.perms.isEmpty())
        assertTrue(p.spoken().endsWith("Banaun?"))
        assertEquals(listOf("android.permission.RECORD_AUDIO"), Forge.parsePlan("NAME: Rec\nPERMISSIONS: RECORD_AUDIO, HACK_PHONE", "X").perms)
        assertNull(Forge.cleanPerm("WRITE_SECURE_SETTINGS"))
    }

    @Test fun connectorCardExists() {
        val c = Connectors.byId("codeassist")!!
        assertEquals(listOf("com.tyron.code"), c.pkgs)
        assertEquals(Connectors.Status.NEEDS_SETUP, Connectors.status(c, Connectors.Env(linked = setOf("codeassist"))).status)
        assertEquals(Connectors.Status.CONNECTED, Connectors.status(c, Connectors.Env(installed = setOf("com.tyron.code"), linked = setOf("codeassist"))).status)
        assertEquals("codeassist", Connectors.find("code assist connect karo")?.id)
    }

    @Test fun autoFixLoopStopsAfterThreeRoundsOrSuccess() {
        val e1 = File(res, "ecj_errors.txt").readText()
        val e2 = "MainActivity.java:50: error: cannot find symbol\n1 error"
        val e3 = "MainActivity.java:60: error: ';' expected"
        val e4 = "MainActivity.java:70: error: cannot find symbol"
        var w = Forge.Watch()
        fun step(s: String?): Forge.Step { val (n, st) = Forge.watchStep(w, s); w = n; return st }
        assertEquals(Forge.Step.NONE, step(null))
        assertEquals(Forge.Step.NONE, step("CodeAssist  ·  app  ·  MainActivity.java"))
        assertEquals(Forge.Step.FIX, step(e1)); assertEquals(1, w.rounds)
        assertEquals(Forge.Step.NONE, step(e1))   // same panel still showing → not fixed twice
        assertEquals(Forge.Step.FIX, step(e2)); assertEquals(Forge.Step.FIX, step(e3)); assertEquals(3, w.rounds)
        assertEquals(Forge.Step.GIVE_UP, step(e4)); assertTrue(w.over)
        assertEquals(Forge.Step.NONE, step(e1))
        w = Forge.Watch(rounds = 1, lastSig = Forge.errorSig(e1))
        assertEquals(Forge.Step.SUCCESS, step("BUILD SUCCESSFUL in 41s\nInstalling APK…")); assertTrue(w.over)
    }
}
