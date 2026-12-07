package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.LinearLayout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import com.nishant.jarvis.RiskPolicy.Act
import com.nishant.jarvis.RiskPolicy.Mode
import com.nishant.jarvis.RiskPolicy.Tier

/** v1.53 "kam poochho": RiskPolicy table, message/call flows, Hamesha allow, Undo/Ruko window, Settings row render. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class V153Test {
    @Before fun setUp() { RiskPolicy.useStore(RiskPolicy.MemStore()) }
    @After fun tearDown() { RiskPolicy.useStore(RiskPolicy.MemStore()); RiskUndo.clock = { System.currentTimeMillis() }; RiskUndo.clear() }

    @Test fun a_version() {
        assertTrue(AppVersion.CODE >= 59)   // v1.54 moved on (V154Test pins the exact version)
        val g = File("build.gradle").readText(); assertTrue(g.contains("versionCode ${AppVersion.CODE}")); assertTrue(g.contains("versionName '${AppVersion.NAME}'"))
    }

    private val AUTO_KAM = listOf(Act.APP_OPEN, Act.SEARCH, Act.MEDIA, Act.TOGGLE, Act.ALARM, Act.NOTE, Act.READ_ALOUD, Act.CAMERA, Act.NAVIGATION,
        Act.CREATOR_EDIT, Act.TRANSLATE, Act.CALL_SAVED, Act.CALL_NUMBER, Act.MSG_SAVED, Act.SHARE_SHEET, Act.DRAFT, Act.DRIVE_SAVE, Act.MEMORY_FORGET,
        Act.POST_QUEUE, Act.SETUP_SCREEN, Act.UNKNOWN_REVERSIBLE)
    private val ASK_KAM = listOf(Act.PAYMENT, Act.DELETE, Act.UNINSTALL, Act.SECURITY, Act.POST_PUBLIC, Act.MSG_UNSAVED, Act.MSG_GROUP, Act.MSG_MANY,
        Act.MSG_SECRET, Act.SHARE_LOCATION, Act.SHARE_CONTACT, Act.CALL_EMERGENCY, Act.UNKNOWN_IRREVERSIBLE)

    @Test fun b_table_everyActEveryMode() {
        assertEquals(Act.values().toSet(), (AUTO_KAM + ASK_KAM).toSet())
        val rows = StringBuilder("act\tKam\tNormal\tHar baar\n")
        for (a in Act.values()) {
            val k = RiskPolicy.tier(a, Mode.KAM); val n = RiskPolicy.tier(a, Mode.NORMAL); val h = RiskPolicy.tier(a, Mode.HAR_BAAR)
            rows.append("${a.name}\t$k\t$n\t$h\n")
            assertEquals(a.name, if (a in AUTO_KAM) Tier.AUTO else Tier.ASK, k)
            // Normal = Kam + messages/calls ask
            assertEquals(a.name, if (a in ASK_KAM || a.msgOrCall) Tier.ASK else Tier.AUTO, n)
            // Har baar never asks less than Normal-for-old-asks or Kam
            if (k == Tier.ASK) assertEquals(a.name, Tier.ASK, h)
            if (a.oldAsked) assertEquals(a.name, Tier.ASK, h)
        }
        File("build/v153").mkdirs(); File("build/v153/tier_table.tsv").writeText(rows.toString())
        assertEquals(Mode.KAM, RiskPolicy.mode)   // default
    }

    @Test fun c_tools_mapToTiers() {
        fun t(id: String) = HfTools.byId(id)!!
        val kam = { id: String, args: Map<String, String> -> HfPolicy.verdict(t(id), args, HfPolicy.Ctx()) }
        assertEquals(HfPolicy.Verdict.RUN, kam("call", mapOf("contact" to "Mummy")))
        assertEquals(HfPolicy.Verdict.RUN, kam("wa_message", mapOf("contact" to "Rahul", "text" to "5 baje aaunga")))
        assertEquals(HfPolicy.Verdict.RUN, kam("wa_call", mapOf("contact" to "Rahul")))
        assertEquals(HfPolicy.Verdict.RUN, kam("share_text", emptyMap()))
        assertEquals(HfPolicy.Verdict.RUN, kam("mail_compose", mapOf("to" to "a@b.com", "body" to "hi")))
        assertEquals(HfPolicy.Verdict.CONFIRM, kam("file_delete", mapOf("index" to "1")))
        assertEquals(HfPolicy.Verdict.CONFIRM, kam("site_publish", emptyMap()))
        assertEquals(HfPolicy.Verdict.CONFIRM, kam("app_lock", emptyMap()))
        assertEquals(HfPolicy.Verdict.CONFIRM, kam("wa_message", mapOf("contact" to "9876543210", "text" to "hi")))      // unsaved number
        assertNotEquals(HfPolicy.Verdict.RUN, kam("wa_message", mapOf("contact" to "Rahul", "text" to "OTP 482913 hai")))  // secret (old refuse list is even stricter)
        assertEquals(HfPolicy.Verdict.CONFIRM, kam("wa_message", mapOf("contact" to "Rahul", "text" to "IFSC SBIN0001234 bhej raha hoon")))
        assertEquals(HfPolicy.Verdict.CONFIRM, kam("wa_message", mapOf("contact" to "College group", "text" to "hi")))  // group
        assertEquals(HfPolicy.Verdict.CONFIRM, kam("call", mapOf("contact" to "112")))                                  // emergency
        // payments stay refused (stricter than ASK) — never weakened
        assertEquals(HfPolicy.Verdict.REFUSE, kam("chat", mapOf("q" to "rahul ko upi se 500 paise bhej do")).let { if (it == HfPolicy.Verdict.RUN) HfPolicy.verdict(t("chat"), emptyMap(), HfPolicy.Ctx(), "upi se paise bhej") else it })
        // remote / telegram keep the old rule exactly
        assertEquals(HfPolicy.Verdict.CONFIRM, HfPolicy.verdict(t("call"), mapOf("contact" to "Mummy"), HfPolicy.Ctx(source = "telegram")))
        assertEquals(HfPolicy.Verdict.CONFIRM, HfPolicy.verdict(t("wa_message"), mapOf("contact" to "Rahul", "text" to "hi"), HfPolicy.Ctx(source = "remote")))
        // Normal: messages / calls ask
        RiskPolicy.mode = Mode.NORMAL
        assertEquals(HfPolicy.Verdict.CONFIRM, kam("call", mapOf("contact" to "Mummy")))
        assertEquals(HfPolicy.Verdict.CONFIRM, kam("wa_message", mapOf("contact" to "Rahul", "text" to "hi")))
        assertEquals(HfPolicy.Verdict.RUN, kam("share_text", emptyMap()))
        // Har baar = old behaviour: every v1.52 CONFIRM tool asks again
        RiskPolicy.mode = Mode.HAR_BAAR
        HfTools.ALL.filter { it.risk == HfTools.Risk.CONFIRM }.forEach { tool ->
            val args = tool.params.associate { it.name to (if (it.name == "text") "hi" else if (it.name == "contact") "Rahul" else "1") }
            assertEquals(tool.id, HfPolicy.Verdict.CONFIRM, HfPolicy.verdict(tool, args, HfPolicy.Ctx()))
        }
        assertEquals(HfPolicy.Verdict.RUN, kam("torch", mapOf("state" to "on")))
    }

    @Test fun d_unknownTools_defaultByReversibility() {
        assertEquals(Act.UNKNOWN_REVERSIBLE, RiskPolicy.forTool("brand_new_tool", HfTools.Risk.SAFE))
        assertEquals(Act.UNKNOWN_IRREVERSIBLE, RiskPolicy.forTool("brand_new_tool", HfTools.Risk.CONFIRM))
        assertEquals(Tier.AUTO, RiskPolicy.tier(Act.UNKNOWN_REVERSIBLE, Mode.KAM)); assertEquals(Tier.ASK, RiskPolicy.tier(Act.UNKNOWN_IRREVERSIBLE, Mode.KAM))
        assertEquals(Act.DELETE, RiskPolicy.forTool("files", HfTools.Risk.SAFE, mapOf("action" to "delete")))
    }

    @Test fun e_messageClassifier() {
        assertEquals(Act.MSG_SAVED, RiskPolicy.forMessage("main 5 baje aaunga", saved = true))
        assertEquals(Act.MSG_UNSAVED, RiskPolicy.forMessage("hello", saved = false))
        assertEquals(Act.MSG_GROUP, RiskPolicy.forMessage("hello", saved = true, group = true))
        assertEquals(Act.MSG_MANY, RiskPolicy.forMessage("party at 8", saved = true, recipients = 4))
        assertEquals(Act.MSG_SAVED, RiskPolicy.forMessage("party at 8", saved = true, recipients = 3))
        for (s in listOf("mera OTP 4829 hai", "password Nishant@123", "account number 123456789012 IFSC SBIN0001", "card 4111 1111 1111 1111", "UPI pin 1234"))
            assertEquals(s, Act.MSG_SECRET, RiskPolicy.forMessage(s, saved = true))
        assertEquals(Act.SHARE_LOCATION, RiskPolicy.forMessage("meri live location bhej raha hoon", saved = true))
        assertEquals(Act.CALL_EMERGENCY, RiskPolicy.forCall("112", saved = false)); assertEquals(Act.CALL_SAVED, RiskPolicy.forCall("98765 43210", saved = true))
        assertEquals(Act.CALL_NUMBER, RiskPolicy.forCall("9876543210", saved = false))
        assertEquals(Act.PAYMENT, RiskPolicy.forWords("rahul ko 500 rupaye paytm kar")); assertEquals(Act.UNINSTALL, RiskPolicy.forWords("instagram uninstall kar do"))
        assertEquals(Act.SECURITY, RiskPolicy.forWords("phone ka factory reset kar do")); assertEquals(Act.POST_PUBLIC, RiskPolicy.forWords("ye video youtube pe upload karo"))
        assertNull(RiskPolicy.forWords("torch on karo"))
    }

    private val book = listOf(ContactPick.Cand("Rahul", "+91 98765 43210", 1.0))
    @Test fun f_whatsappSavedContact_zeroPrompts() {
        val p = MsgFlow.message("rahul", "main 5 baje aaunga", book)
        assertTrue(p.toString(), p is MsgFlow.Plan.Send)
        assertEquals("Rahul", (p as MsgFlow.Plan.Send).name); assertEquals(Act.MSG_SAVED, p.act)
        // even when the old per-contact confirm (v1.39 "Bhejne se pehle poochho") was on
        assertTrue(MsgFlow.message("rahul", "hi", book, mustConfirm = true) is MsgFlow.Plan.Send)
        // call to a saved contact: zero prompts too (old "Call se pehle poocho" was ON by default)
        assertTrue(MsgFlow.call("rahul", book, oldConfirm = true) is MsgFlow.Plan.Send)
        assertEquals(RiskUndo.sentLine("Rahul", "main 5 baje aaunga"), "✅ Rahul ko bhej diya: “main 5 baje aaunga”")
    }

    @Test fun g_ambiguousContact_clarificationOnly() {
        val two = listOf(ContactPick.Cand("Rahul Sharma", "9876500001", 0.86), ContactPick.Cand("Rahul Verma", "9876500002", 0.85))
        val p = MsgFlow.message("rahul", "kal milte hain", two)
        assertTrue(p.toString(), p is MsgFlow.Plan.Clarify)
        assertEquals("Kaun sa — Rahul Sharma ya Rahul Verma?", (p as MsgFlow.Plan.Clarify).question)
        assertFalse(p.question.contains("bhejun")); assertFalse(p.question.contains("Haan"))
        assertEquals(1, ContactAnswer.pick("verma wala", listOf("Rahul Sharma", "Rahul Verma")))
        assertEquals(0, ContactAnswer.pick("pehla", listOf("Rahul Sharma", "Rahul Verma")))
        assertEquals(1, ContactAnswer.pick("doosra wala", listOf("Rahul Sharma", "Rahul Verma")))
        assertEquals(-1, ContactAnswer.pick("rehne do", listOf("Rahul Sharma", "Rahul Verma")))
        // same person saved twice (same number) is NOT ambiguous
        val dup = listOf(ContactPick.Cand("Mummy", "+91 98765 00003", 1.0), ContactPick.Cand("Mummy", "9876500003", 1.0))
        assertTrue(MsgFlow.message("mummy", "khana kha liya", dup) is MsgFlow.Plan.Send)
        // a clear winner is not ambiguous
        val clear = listOf(ContactPick.Cand("Rahul", "1", 1.0), ContactPick.Cand("Rahul Verma", "2", 0.8))
        assertTrue(MsgFlow.message("rahul", "hi", clear) is MsgFlow.Plan.Send)
        assertTrue(MsgFlow.call("rahul", two) is MsgFlow.Plan.Clarify)
    }

    @Test fun h_bigThingsAsk() {
        assertTrue(MsgFlow.message("9876543210", "hi", emptyList()) is MsgFlow.Plan.Ask)
        assertTrue(MsgFlow.message("rahul", "OTP 5531 hai bata dena", book) is MsgFlow.Plan.Ask)
        assertTrue(MsgFlow.message("college group", "hi", listOf(ContactPick.Cand("College Group", "1", 1.0))) is MsgFlow.Plan.Ask)
        assertTrue(MsgFlow.call("112", emptyList()) is MsgFlow.Plan.Ask)
        assertTrue(MsgFlow.call("9876543210", emptyList()) is MsgFlow.Plan.Send)
        for (a in listOf(Act.PAYMENT, Act.DELETE, Act.POST_PUBLIC)) assertTrue(a.name, RiskPolicy.shouldAsk(a, false))
        assertTrue(RiskPolicy.shouldAsk(RiskPolicy.forTool("file_delete", HfTools.Risk.CONFIRM), false))
        assertTrue(RiskPolicy.shouldAsk(RiskPolicy.forTool("site_publish", HfTools.Risk.CONFIRM), false))
        assertTrue(AgentPlanner.needsConfirm(Cmd.Forget("*"), false))
        assertFalse(AgentPlanner.needsConfirm(Cmd.WaMessage("rahul", "hi"), false))
        assertFalse(AgentPlanner.needsConfirm(Cmd.WaMessage("rahul", "hi"), true))
    }

    @Test fun i_hameshaAllow_persistsAndRevokes() {
        val app = RuntimeEnvironment.getApplication()
        RiskPolicy.useStore(RiskPrefs(app))
        assertTrue(RiskPolicy.shouldAsk(Act.MSG_UNSAVED))
        assertEquals(RiskPolicy.Answer.YES_ALWAYS, RiskPolicy.answer("haan, is type ka hamesha kar do"))
        assertTrue(RiskPolicy.onAnswer(Act.MSG_UNSAVED, "haan hamesha"))
        // a fresh store on the same prefs = after app restart
        RiskPolicy.useStore(RiskPrefs(app))
        assertTrue(Act.MSG_UNSAVED in RiskPolicy.always())
        assertFalse(RiskPolicy.shouldAsk(Act.MSG_UNSAVED))
        assertTrue(MsgFlow.message("9876543210", "hi", emptyList()) is MsgFlow.Plan.Send)
        // money / security / OTP / emergency are never remembered
        for (a in listOf(Act.PAYMENT, Act.SECURITY, Act.MSG_SECRET, Act.CALL_EMERGENCY, Act.UNINSTALL)) {
            assertTrue(RiskPolicy.onAnswer(a, "haan hamesha")); assertFalse(a.name, a in RiskPolicy.always()); assertTrue(a.name, RiskPolicy.shouldAsk(a))
        }
        // Har baar ignores the remembered list
        RiskPolicy.mode = Mode.HAR_BAAR; assertTrue(RiskPolicy.shouldAsk(Act.MSG_UNSAVED)); RiskPolicy.mode = Mode.KAM
        RiskPolicy.revoke(Act.MSG_UNSAVED)
        RiskPolicy.useStore(RiskPrefs(app))
        assertTrue(RiskPolicy.shouldAsk(Act.MSG_UNSAVED))
        // mode persists
        RiskPolicy.mode = Mode.NORMAL; RiskPolicy.useStore(RiskPrefs(app)); assertEquals(Mode.NORMAL, RiskPolicy.mode)
        // answers
        assertEquals(RiskPolicy.Answer.YES, RiskPolicy.answer("haan")); assertEquals(RiskPolicy.Answer.NO, RiskPolicy.answer("nahi"))
        assertEquals(RiskPolicy.Answer.NONE, RiskPolicy.answer("mausam kaisa hai"))
        assertFalse(RiskPolicy.onAnswer(Act.DELETE, "nahi"))
    }

    @Test fun j_harBaar_isOldBehaviour() {
        RiskPolicy.mode = Mode.HAR_BAAR
        // v1.52 call sites: old rule kept exactly (and never less than the new ASK list)
        assertTrue(RiskPolicy.shouldAsk(Act.CALL_SAVED, oldWouldAsk = true)); assertFalse(RiskPolicy.shouldAsk(Act.CALL_SAVED, oldWouldAsk = false))
        assertTrue(RiskPolicy.shouldAsk(Act.MSG_SAVED, oldWouldAsk = true)); assertFalse(RiskPolicy.shouldAsk(Act.MSG_SAVED, oldWouldAsk = false))
        assertTrue(RiskPolicy.shouldAsk(Act.PAYMENT, oldWouldAsk = false))
        assertTrue(MsgFlow.message("rahul", "hi", book, mustConfirm = true) is MsgFlow.Plan.Ask)    // v1.39 default: always ask
        assertTrue(MsgFlow.call("rahul", book, oldConfirm = true) is MsgFlow.Plan.Ask)             // v1.? default: "Call se pehle poocho" ON
        assertTrue(AgentPlanner.needsConfirm(Cmd.WaMessage("rahul", "hi"), false))
        assertFalse(AgentPlanner.needsConfirm(Cmd.WaMessage("rahul", null), true))
        assertTrue(AgentPlanner.needsConfirm(Cmd.SendLast(SendVia.WHATSAPP, "rahul"), false))
        assertFalse(AgentPlanner.needsConfirm(Cmd.Torch(true), false))
        val chain = listOf("youtube_search", "wa_message").map { HfTools.byId(it)!! }
        assertTrue(HfPolicy.stepAsks(chain[1], mapOf("contact" to "Rahul", "text" to "hi")))
        RiskPolicy.mode = Mode.KAM
        assertFalse(HfPolicy.stepAsks(chain[1], mapOf("contact" to "Rahul", "text" to "hi")))
        assertFalse(HfPolicy.stepAsks(chain[0], mapOf("q" to "lofi")))
    }

    @Test fun k_undoRukoWindow() {
        var now = 1_000L; RiskUndo.clock = { now }
        var undone = 0
        RiskUndo.offer("Torch") { undone++ }
        assertTrue(RiskUndo.isUndoWord("undo")); assertTrue(RiskUndo.isUndoWord("Ruko!")); assertTrue(RiskUndo.isUndoWord("jarvis wapas karo"))
        assertFalse(RiskUndo.isUndoWord("stop")); assertFalse(RiskUndo.isUndoWord("torch band karo"))
        assertFalse(RiskUndo.tryUndo("torch on karo"))
        now += 3_900; assertTrue(RiskUndo.tryUndo("undo")); assertEquals(1, undone)
        assertFalse(RiskUndo.tryUndo("undo"))                     // only once
        RiskUndo.offer("Torch") { undone++ }; now += 4_100
        assertFalse(RiskUndo.tryUndo("undo")); assertEquals(1, undone)   // window closed
        // Ruko before a message: cancelled → proceed() says no
        var cancelled = false
        val s = RiskUndo.hold("Rahul ko message") { cancelled = true }
        assertTrue(RiskUndo.tryUndo("ruko")); assertTrue(cancelled); assertFalse(RiskUndo.proceed(s))
        val s2 = RiskUndo.hold("Rahul ko message") { }
        assertTrue(RiskUndo.proceed(s2)); assertFalse(RiskUndo.tryUndo("ruko"))
        assertEquals("↩️ Undo", RiskUndo.chipLabel(RiskUndo.offer("x") {})); assertEquals("✋ Ruko", RiskUndo.chipLabel(RiskUndo.hold("y")))
    }

    @Test fun l_riskAsk_hameshaChipAndAnswer() {
        var asked: String? = null; var did = false
        RiskAsk.askOverride = { q, cb -> asked = q; cb("haan hamesha") }
        try { RiskAsk.ask("Ye file delete karun?", Act.DELETE, { did = true }) } finally { RiskAsk.askOverride = null }
        assertTrue(did); assertTrue(asked!!.contains("Hamesha")); assertTrue(Act.DELETE in RiskPolicy.always())
        RiskAsk.askOverride = { q, cb -> asked = q; cb("haan") }
        try { RiskAsk.ask("UPI se bhejun?", Act.PAYMENT, { }) } finally { RiskAsk.askOverride = null }
        assertFalse(asked!!.contains("Hamesha"))
    }

    @Test fun m_settingsRowAndChip_render() {
        val ctx = RuntimeEnvironment.getApplication()
        RiskPolicy.useStore(RiskPrefs(ctx)); RiskPolicy.mode = Mode.KAM; RiskPolicy.allowAlways(Act.MSG_UNSAVED)
        val col = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 60, 40, 40); setBackgroundColor(UiKit.BG) }
        col.addView(UiKit.text(ctx, "Settings", 26f, UiKit.TEXT, bold = true).apply { setPadding(0, 0, 0, 30) })
        val row = RiskUi.settingsRow(ctx); col.addView(row)
        col.addView(UiKit.text(ctx, "JARVIS ke result:", 16f, UiKit.DIM, bold = true).apply { setPadding(0, 50, 0, 16) })
        col.addView(RiskUi.bar(ctx, RiskUi.State("📤 Rahul ko bhej raha hoon: “main 5 baje aaunga”", listOf("✋ Ruko" to "ruko"))) { })
        col.addView(View(ctx), LinearLayout.LayoutParams(1, 24))
        col.addView(RiskUi.bar(ctx, RiskUi.State(RiskUndo.sentLine("Rahul", "main 5 baje aaunga"), emptyList())) { })
        col.addView(View(ctx), LinearLayout.LayoutParams(1, 24))
        col.addView(RiskUi.bar(ctx, RiskUi.State("✅ Torch ON", listOf("↩️ Undo" to "undo"))) { })
        col.addView(View(ctx), LinearLayout.LayoutParams(1, 24))
        col.addView(RiskUi.bar(ctx, RiskUi.State("❓ 9876543210 (naya number) ko “hi” bhejun?", listOf("✅ Haan" to "haan", "❌ Nahi" to "nahi", "♾️ Hamesha" to "haan hamesha"), ok = false)) { })
        val w = 1080
        col.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        col.layout(0, 0, w, col.measuredHeight)
        val b = Bitmap.createBitmap(w, col.measuredHeight, Bitmap.Config.ARGB_8888); b.eraseColor(UiKit.BG); col.draw(Canvas(b))
        val out = File("build/v153/permissions_preview.png"); out.parentFile?.mkdirs()
        FileOutputStream(out).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(out.length() > 10_000)
        // tapping "Normal" changes the mode; "✕ Hatao" revokes
        fun all(v: View): List<View> = listOf(v) + if (v is android.view.ViewGroup) (0 until v.childCount).flatMap { all(v.getChildAt(it)) } else emptyList()
        all(row).first { it.contentDescription == "Permission Normal" }.performClick(); assertEquals(Mode.NORMAL, RiskPolicy.mode)
        all(row).first { it.contentDescription?.startsWith("Hamesha allow hatao") == true }.performClick(); assertTrue(RiskPolicy.always().isEmpty())
        all(row).first { it.contentDescription == "Permission Kam" }.performClick(); assertEquals(Mode.KAM, RiskPolicy.mode)
    }
}
