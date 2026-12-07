package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.46 EDITH: the v1.45 corpora (blind + held-out) with the EDITH slice routing first — accuracy must not drop and EDITH routes must steal nothing. Report → /tmp/v146/e/router_report.txt */
class V146ERouterTest {
    private fun corpus(name: String): List<Pair<String, String>> = (javaClass.classLoader!!.getResourceAsStream("v145/$name.tsv") ?: File("src/test/resources/v145/$name.tsv").inputStream())
        .bufferedReader().readLines().filter { it.contains('\t') }.map { it.substringBefore('\t').trim() to it.substringAfter('\t').trim() }

    @Test fun corporaAccuracyAndNoSteals() {
        val sb = StringBuilder()
        val stolen = ArrayList<String>()
        for ((name, floor) in listOf("corpus" to 85.0, "holdout" to 85.0)) {
            val rows = corpus(name); var ok = 0; var edith = 0
            val miss = ArrayList<String>()
            for ((p, want) in rows) {
                val r = HfRouter.route(p); val got = r?.tool ?: "chat"
                if (got == want) ok++ else miss.add("$p\twant=$want\tgot=$got\tvia=${r?.via}")
                if (r != null && r.via.contains("edith")) { edith++; if (got != want) stolen.add("$name: $p\twant=$want\tgot=$got") }
            }
            val pct = ok * 100.0 / rows.size
            sb.append(String.format("%s: %d/%d = %.1f%% (ISHA routes fired on %d phrases)\n", name, ok, rows.size, pct, edith))
            sb.append("misses:\n").append(miss.joinToString("\n")).append("\n\n")
            assertTrue(String.format("%s %.1f%%", name, pct), pct >= floor)
        }
        sb.insert(0, "ISHA steals: ${stolen.size}\n" + stolen.joinToString("\n") + "\n\n")
        try { File("/tmp/v146/e").mkdirs(); File("/tmp/v146/e/router_report.txt").writeText(sb.toString()) } catch (_: Exception) {}
        assertEquals(stolen.joinToString("\n"), 0, stolen.size)
    }

    @Test fun barePythonStillOpensStudioButRealAsksRun() {
        assertTrue(HfRouter.route("python code chalao")?.tool != "code_run")
        assertEquals("code_run", HfRouter.route("ye python code chalao")?.tool)
        assertEquals("code_run", HfRouter.route("python mein 1 se 10 tak table print karo")?.tool)
    }
}
