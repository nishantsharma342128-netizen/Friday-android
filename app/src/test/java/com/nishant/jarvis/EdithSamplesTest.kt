package com.nishant.jarvis

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Box harness (no-op without $EDITH_SAMPLES): runs the app's real parse → apply → commit → PWA pipeline on Gemini replies
 * recorded by the box harness (<dir>/raw/<id>.reply, made with the app's exact prompts) and writes the sites to <dir>/sites/<id>/.
 * Edit round: <dir>/raw/<id>.edit.reply (reply to <dir>/prompts/edit_<id>.txt) → <dir>/sites/<id>_v2/.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EdithSamplesTest {
    @Test fun buildSamples() {
        val dir = File(System.getenv("EDITH_SAMPLES") ?: return)
        val raw = File(dir, "raw"); val sites = File(dir, "sites").apply { mkdirs() }; val prompts = File(dir, "prompts")
        val report = StringBuilder()
        val edits = mapOf("gym" to "button blue kar do aur ek light/dark mode toggle add karo", "todo" to "header ka colour purple kar do aur har task ke saath ek emoji category add karo",
            "linkinbio" to "neeche ek 'Latest videos' section add karo with 3 video cards")
        for (f in (raw.listFiles { x -> x.name.endsWith(".reply") && !x.name.contains(".edit") } ?: emptyArray()).sortedBy { it.name }) {
            val id = f.name.removeSuffix(".reply")
            val t = EdithTemplates.byId(id)
            val req = t?.prompt ?: File(prompts, "build_$id.txt").readText().substringAfter("Nishant's request: ").substringBefore("\n")
            val name = t?.name ?: Edith.nameFrom(req)
            var p = Edith.Project(id, name, created = 1, updated = 1)
            val calls = ArrayList<String>()
            val r = EdithPipeline.run(p, req, EdithPipeline.Mode.BUILD, now = 1000L) { prompt, stage -> calls.add(stage); f.readText() to "recorded" }
            p = r.project
            write(File(sites, id), Edith.injectPwa(p)); write(File(dir, "projects/$id"), p.files)
            File(sites, "$id.say.txt").writeText(r.say + "\n")
            report.append("$id: name=${p.name} files=${p.files.keys} calls=$calls notes=${r.notes} kind=${p.kind}\n")
            if (id == "expense") { val ad = File(dir, "android_expense"); ad.deleteRecursively(); for ((k, v) in EdithAndroid.project(p, Edith.injectPwa(p))) File(ad, k).apply { parentFile?.mkdirs(); writeText(v) } }
            // starters for the app
            if (t != null) write(File(dir, "starters/$id"), p.files)
            edits[id]?.let { e ->
                File(prompts, "edit_$id.txt").writeText(Edith.editPrompt(p.copy(chat = listOf("you" to req.take(200), "edith" to r.say)), e))
                val er = File(raw, "$id.edit.reply")
                if (er.exists()) {
                    val r2 = EdithPipeline.run(p, e, EdithPipeline.Mode.EDIT, now = 2000L) { _, stage -> calls.add("edit-$stage"); er.readText() to "recorded" }
                    write(File(sites, "${id}_v2"), Edith.injectPwa(r2.project)); write(File(dir, "projects/${id}_v2"), r2.project.files)
                    File(sites, "${id}_v2.say.txt").writeText(r2.say + "\nchanges=" + r2.changes + "\nnotes=" + r2.notes + "\n")
                    report.append("  edit '$e': changes=${r2.changes} repaired=${r2.repaired} notes=${r2.notes}\n")
                }
            }
        }
        File(dir, "samples_report.txt").writeText(report.toString())
    }

    private fun write(d: File, files: Map<String, String>) { d.deleteRecursively(); for ((k, v) in files) File(d, k).apply { parentFile?.mkdirs(); writeText(v) } }
}
