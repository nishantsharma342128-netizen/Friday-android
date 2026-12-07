package com.nishant.jarvis

import org.junit.Test
import java.io.File

/** Writes EDITH's exact prompts to $EDITH_DUMP (used by the box harness that calls real Gemini). No-op without the env var. */
class EdithDumpTest {
    @Test fun dumpPrompts() {
        val dir = System.getenv("EDITH_DUMP") ?: return
        val d = File(dir).apply { mkdirs() }
        File(d, "system.txt").writeText(Edith.SYSTEM)
        for (t in EdithTemplates.ALL) File(d, "build_${t.id}.txt").writeText(Edith.buildPrompt(t.prompt, t.name, t.app))
        val free = "mujhe ek gym ki website chahiye, naam Iron Temple Dehradun, dark theme, membership plans aur WhatsApp button"
        File(d, "build_gym.txt").writeText(Edith.buildPrompt(free, Edith.nameFrom(free), Edith.wantsNativeApp(free)))
        val app = "ek expense tracker app bana do jisme daily kharcha likh saku"
        File(d, "build_expense.txt").writeText(Edith.buildPrompt(app, Edith.nameFrom(app), Edith.wantsNativeApp(app)))
        File(d, "names.txt").writeText("gym=" + Edith.nameFrom(free) + "\nexpense=" + Edith.nameFrom(app) + " native=" + Edith.wantsNativeApp(app) + "\n")
    }
}
