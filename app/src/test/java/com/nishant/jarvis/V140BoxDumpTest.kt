package com.nishant.jarvis

import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * v1.40 box harness: FORGE_OUT=<dir> writes every project exactly as the app renders it (11 ready templates + the two Gemini-style samples after
 * EDITH's normalize) so the box can compile each with CodeAssist's compiler (ecj 3.40) + aapt2 + d8 — see files/forge_box/forge_compile.sh.
 * No-op without the env var.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V140BoxDumpTest {
    @Test fun dumpProjects() {
        val out = System.getenv("FORGE_OUT")?.let { File(it) } ?: return
        val assets = File("src/main/assets/forge")
        val ids = org.json.JSONArray(File(assets, "index.json").readText())
        val projects = LinkedHashMap<String, Map<String, String>>()
        for (i in 0 until ids.length()) {
            val id = ids.getString(i)
            val tp = Forge.templateFrom(File(assets, "$id/meta.json").readText()) { File(assets, "$id/$it").readText() }
            val pkg = Forge.pkgFor(Forge.folderName(tp.title))
            projects[Forge.folderName(tp.title)] = Forge.render(tp, tp.title, pkg)
        }
        for ((file, name, accent) in listOf(Triple("gemini_bmi_reply.txt", "BMI Calculator", "#22C55E"), Triple("gemini_expense_reply.txt", "Expense Tracker", "#0EA5E9"))) {
            val pkg = Forge.pkgFor(Forge.folderName(name))
            val r = Forge.parseReply(File("src/test/resources/v140/$file").readText(), pkg)
            val files = Forge.normalize(Forge.apply(Forge.scaffold(name, pkg, accent), r.ops).files, pkg, name, accent, r.perms)
            assertTrue(Forge.errors(Forge.validate(files, pkg)).isEmpty())
            projects[Forge.folderName(name)] = files
        }
        out.deleteRecursively()
        for ((folder, files) in projects) {
            val p = Forge.Project("box-$folder", folder, files.getValue("app/build.gradle").substringAfter("namespace '").substringBefore("'"), "#000", files)
            for ((k, v) in Forge.exportFiles(p)) File(out, "$folder/$k").apply { parentFile?.mkdirs() }.writeText(v)
            File(out, "$folder.zip").writeBytes(Forge.zip(p))
        }
    }
}
