package com.nishant.jarvis

import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/** v1.46 J1 natives on Robolectric: storage, "Rahul — 2 mile", memory v2 + yearly birthday reminder, files, screen follow-ups, lock schedule, voice, Telegram policy, HUD card. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class V146J1AndroidTest {
    private val app: Application = org.robolectric.RuntimeEnvironment.getApplication()
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private val legacy = ArrayList<String>(); private val asked = ArrayList<String>()
    private var answers = ArrayList<String>()
    private val BOOK = listOf(J1Contacts.C("Rahul Sharma", "+91 98765 43210"), J1Contacts.C("Rahul Gym", "98111 22233"), J1Contacts.C("Mummy", "9000000001"), J1Contacts.C("Amit Kumar", "9000000005"), J1Contacts.C("Amit Kumar", "9333333333"))

    @Before fun setUp() {
        Prefs.init(app); Assistant.init(app); AppCtx.ctx = app; Prefs.apiKey = ""; Assistant.log.clear(); Prefs.persona = Persona.JARVIS
        HandsFree.syncForTests = true; HandsFree.lockOverride = false; HandsFree.aiOverride = null; HfResults.clear()
        app.getSharedPreferences("hands_free", Context.MODE_PRIVATE).edit().clear().commit(); app.getSharedPreferences("v146_j1", Context.MODE_PRIVATE).edit().clear().commit()
        File(File(app.filesDir, "brain"), "memory_cat.json").delete(); BrainEngine.memory.clear(); J1Screen.clear(); J1Voice.reset()
        legacy.clear(); asked.clear(); answers = arrayListOf()
        V146J1.contactsOverride = BOOK; V146J1.legacySink = { legacy.add(it) }; V146J1.askOverride = { q, cb -> asked.add(q); if (answers.isNotEmpty()) cb(answers.removeAt(0)) }
    }
    @After fun tearDown() { HandsFree.syncForTests = false; HandsFree.lockOverride = null; V146J1.contactsOverride = null; V146J1.legacySink = null; V146J1.askOverride = null
        J1ScreenAct.readOverride = null; J1ScreenAct.aiOverride = null; J1FilesAct.queryOverride = null; J1FilesAct.startOverride = null; J1LockAct.appsOverride = null; J1LockAct.minuteOverride = null; J1Screen.clear(); J1Voice.reset() }

    @Test fun storageIsSpokenNotACall() {
        assertTrue(HandsFree.handle(app, "phone me kitna storage bacha hai")); idle()
        val r = HfResults.last()!!; assertEquals("device_info", r.tool); assertTrue(r.text, r.text.contains("Storage:") && r.text.contains("khaali") && r.text.contains("total"))
        assertTrue(legacy.isEmpty())
    }
    @Test fun contactDisambiguationAsksThenCallsTheChosenOne() {
        answers.add("doosra"); assertTrue(HandsFree.handle(app, "rahul ko call karo")); idle()
        assertTrue(HfResults.all().any { it.text.contains("2 mile") }); assertEquals(1, asked.size); assertEquals(listOf("Rahul Sharma ko call karo"), legacy)
        legacy.clear(); asked.clear(); V146J1.callPick(app, "mummy"); assertEquals(listOf("Mummy ko call karo"), legacy); assertTrue(asked.isEmpty())
        legacy.clear(); answers.add("2"); V146J1.callPick(app, "amit"); assertEquals(listOf("9333333333 ko call karo"), legacy)       // same name → the number
        legacy.clear(); answers.add("nahi"); V146J1.callPick(app, "rahul"); assertTrue(legacy.isEmpty()); assertTrue(HfResults.last()!!.text.contains("nahi kiya"))
        assertEquals(listOf("1 · Rahul Gym", "2 · Rahul Sharma"), J1Hud.chips(listOf("Rahul Gym", "Rahul Sharma")).map { it.label })
    }
    @Test fun memoryV2CategoriesWhenAndYearlyBirthday() {
        BrainEngine.memory.add("mujhe chai pasand hai")        // a fact from before v1.46
        assertTrue(HandsFree.handle(app, "yaad rakhna mummy ka birthday 5 may hai")); idle()
        val r = HfResults.last()!!; assertEquals("memory_remember", r.tool); assertEquals("dates", r.data["category"]); assertTrue(r.text, r.text.contains("Har saal"))
        val rem = HfReminders.all(app).single(); assertEquals("yearly", rem.repeat); assertTrue(rem.text.contains("mummy ka birthday"))
        val next = HfReminders.next(rem, rem.at + 1000); val c = java.util.Calendar.getInstance().apply { timeInMillis = next }; val c0 = java.util.Calendar.getInstance().apply { timeInMillis = rem.at }
        assertEquals(c0.get(java.util.Calendar.YEAR) + 1, c.get(java.util.Calendar.YEAR)); assertEquals(c0.get(java.util.Calendar.DAY_OF_YEAR) <= 366, true)
        J1MemStore.save(app, "mummy ka birthday 5 may hai", null); assertEquals(1, HfReminders.all(app).size)      // no duplicate reminder
        val cats = J1MemStore.cats(app); assertEquals(2, cats.size); assertTrue(cats.values.containsAll(listOf("dates", "preferences")))   // old fact migrated, kept
        assertEquals(2, BrainEngine.memory.size)
        HandsFree.handle(app, "dates wali yaadein batao"); idle(); assertTrue(HfResults.last()!!.text.contains("mummy ka birthday")); assertFalse(HfResults.last()!!.text.contains("chai"))
        HandsFree.handle(app, "mummy ka birthday kab bataya tha"); idle(); assertTrue(HfResults.last()!!.text, HfResults.last()!!.text.contains("bataya tha"))
        J1MemStore.save(app, "mera atm pin 1234 hai", null); assertEquals(2, BrainEngine.memory.size)        // never stores a PIN
        val blk = J1MemStore.block("chai ya coffee kya lu"); assertNotNull(blk); assertTrue(blk!!, blk.lines()[1].contains("chai"))
    }
    @Test fun filesByVoiceListOpenDelete() {
        val now = System.currentTimeMillis()
        J1FilesAct.queryOverride = { q -> assertEquals("pdf", q.kind); listOf(J1Files.F(11, "Physics_notes.pdf", "application/pdf", "Download/", 2_400_000, now - 3_600_000, "content://media/external/file/11"), J1Files.F(12, "bill.pdf", "application/pdf", "Download/", 80_000, now - 7_200_000, "content://media/external/file/12")) }
        val started = ArrayList<Intent>(); J1FilesAct.startOverride = { started.add(it) }
        HandsFree.handle(app, "kal ki pdf dikhao"); idle()
        val r = HfResults.last()!!; assertEquals("files", r.tool); assertTrue(r.text, r.text.contains("1. Physics_notes.pdf") && r.text.contains("2. bill.pdf"))
        HandsFree.handle(app, "doosri wali kholo"); idle(); assertEquals(Intent.ACTION_VIEW, started.last().action); assertEquals("content://media/external/file/12", started.last().data.toString())
        val del = HfTools.byId("file_delete")!!; assertEquals(HfTools.Risk.CONFIRM, del.risk); assertEquals(HfTools.Risk.CONFIRM, HfTools.byId("file_share")!!.risk)
        assertEquals(HfPolicy.Verdict.CONFIRM, HfPolicy.verdict(del, mapOf("index" to "1"), HfPolicy.Ctx()))
    }
    @Test fun screenFollowUpsUseTheSameText() {
        J1ScreenAct.readOverride = { "IMD: Monsoon arrives early in Kerala this year, heavy rain expected.\nShare\nOTP 4821 for login" }
        var sent = ""; J1ScreenAct.aiOverride = { _, user -> sent = user; "IMD: केरल में मानसून जल्दी आया।" }
        J1ScreenAct.run(app, "screen_translate", mapOf("lang" to "Hindi"), "isko hindi mein translate karo")
        assertTrue(HfResults.last()!!.text.contains("मानसून")); assertFalse("OTP never sent to AI", sent.contains("4821"))
        J1ScreenAct.readOverride = { "CHANGED" }    // follow-ups act on the SAME screen text (kept 10 min)
        assertEquals("screen_copy", HfRouter.route("isko copy karo")?.tool)
        J1ScreenAct.run(app, "screen_copy", emptyMap(), "isko copy karo"); idle()
        val clip = (app.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip!!.getItemAt(0).text.toString(); assertTrue(clip, clip.contains("Monsoon")); assertFalse(clip.contains("4821"))
        J1ScreenAct.aiOverride = { _, _ -> null }; J1ScreenAct.run(app, "screen_summary", emptyMap(), ""); assertTrue(HfResults.last()!!.text.contains("Monsoon arrives early"))
    }
    @Test fun lockScheduleBiometricNeverPin() {
        J1LockAct.appsOverride = listOf("Instagram" to "com.instagram.android", "YouTube" to "com.google.android.youtube")
        J1LockAct.schedule(app, "raat 10 se subah 7 tak instagram lock karo")
        assertEquals(1, J1LockAct.rules(app).size); assertTrue(Prefs.lockBiometric)
        J1LockAct.minuteOverride = 23 * 60; assertTrue(J1LockAct.lockedNow(app, "com.instagram.android")); assertFalse(J1LockAct.lockedNow(app, "com.google.android.youtube"))
        J1LockAct.minuteOverride = 12 * 60; assertFalse(J1LockAct.lockedNow(app, "com.instagram.android"))
        assertEquals(HfPolicy.Verdict.REFUSE, HfPolicy.verdict(HfTools.byId("app_lock")!!, emptyMap(), HfPolicy.Ctx(), "app lock band karo"))   // turning it off by voice stays refused
    }
    @org.junit.Ignore("v2.3 stale: asserts the old JARVIS/FRIDAY personas (one assistant since v2.1); rewrite pending")
    @Test fun perPersonaSpeedAndShortAnswers() {
        Prefs.persona = Persona.JARVIS; HandsFree.handle(app, "thoda dheere bolo"); idle()
        assertEquals(J1Voice.factor(app, Persona.JARVIS), J1Voice.factor(app, Persona.FRIDAY), 0.001f)   // v2.1: JARVIS and FRIDAY are ISHA, one speed
        Prefs.persona = Persona.FRIDAY; J1Voice.change(app, "faster"); assertEquals(1.15f, J1Voice.factor(app, Persona.FRIDAY), 0.001f)
        HandsFree.handle(app, "chhote jawab do"); idle(); assertEquals("One. Two.", J1Voice.spoken("One. Two. Three. Four.")); assertEquals(J1Short.PROMPT, J1Voice.promptLine())
        J1Voice.short(app, false); assertEquals("One. Two. Three.", J1Voice.spoken("One. Two. Three."))
    }
    @Test fun telegramFullRegistrySamePolicy() {
        val now = longArrayOf(1_000_000L); J1Remote.clock = { now[0] }
        assertTrue(J1Remote.decide("tg:1", "phone me kitna storage bacha hai") is J1Remote.Plan.Run)
        val a = J1Remote.decide("tg:1", "kal ki pdf delete karo"); assertTrue("$a", a is J1Remote.Plan.Ask)
        assertTrue(J1Remote.decide("tg:1", "nahi") is J1Remote.Plan.Cancelled)
        assertTrue(J1Remote.decide("tg:1", "rahul ko call karo") is J1Remote.Plan.Ask)
        val run = J1Remote.decide("tg:1", "haan"); assertTrue("$run", run is J1Remote.Plan.Run && run.tool == "call")
        assertTrue(J1Remote.decide("tg:1", "gpay se rahul ko 500 paise bhej do") is J1Remote.Plan.Refuse)
        assertTrue(J1Remote.decide("tg:1", "black hole kya hota hai") is J1Remote.Plan.Pass)
        J1Remote.decide("tg:2", "rahul ko call karo"); now[0] += 11 * 60_000L; assertTrue(J1Remote.decide("tg:2", "haan") !is J1Remote.Plan.Run)   // stale Haan does nothing
        val reply = J1Remote.telegram(app, 5L, "phone me kitna storage bacha hai", false); assertTrue(reply!!, reply.contains("Storage"))
        BrainEngine.memory.clear(); val y = J1Remote.telegram(app, 5L, "yaad rakhna meri bike ka number 4455 hai", false); assertTrue(y!!, y.contains("Yaad rakh liya"))
        J1Remote.clock = { System.currentTimeMillis() }
    }

    private fun save(v: View, w: Int, name: String) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = maxOf(v.measuredHeight, 200); v.layout(0, 0, w, h)
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); b.eraseColor(0xFF0B0F14.toInt()); v.draw(Canvas(b))
        val dir = File("/tmp/v146/j1/screens").let { if (it.parentFile?.exists() == true) it else File("build/screensJ1") }; dir.mkdirs()
        FileOutputStream(File(dir, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    @Test fun hudResultCardAndChoiceChipsScreens() {
        HandsFree.handle(app, "phone me kitna storage bacha hai"); idle()
        val real = HfResults.last()!!; assertEquals("device_info", real.tool)
        val r = HfResults.R("device_info", J1Route.storageText(23_400L * 1048576L, 64L * 1073741824L, 1_700L * 1048576L, 4L * 1073741824L, "Samsung SM-M065F", "16").first)   // sample numbers (Robolectric's disk reads 0).also { it.orb.animate = false; it.dotOrb.animate = false }
        val v = HudView(app).also { it.orb.animate = false; it.dotOrb.animate = false }
        v.heard("phone me kitna storage bacha hai"); v.replyText(r.text, v.clock() - 60_000); v.tick(); v.setChips(J1Card.chipsFor(r)); idle()
        assertEquals(listOf("📋 Copy", "📤 Share", "🔁 Dobara"), J1Card.chipsFor(r).map { it.label })
        assertEquals("clipboard_copy", HfRouter.route(J1Card.chipsFor(r)[0].command)?.tool); assertEquals("share_text", HfRouter.route(J1Card.chipsFor(r)[1].command)?.tool); assertEquals("last_result", HfRouter.route(J1Card.chipsFor(r)[2].command)?.tool)
        save(v, 720, "j1_hud_result_card.png")
        val v2 = HudView(app).also { it.orb.animate = false; it.dotOrb.animate = false }
        v2.heard("rahul ko call karo"); v2.replyText(now = v2.clock() - 60_000, text = J1Contacts.question("rahul", listOf(J1Contacts.C("Rahul Gym", "98111 22233"), J1Contacts.C("Rahul Sharma", "+919876543210")))); v2.setChips(J1Hud.chips(listOf("Rahul Gym", "Rahul Sharma"))); v2.tick(); idle()
        save(v2, 720, "j1_hud_contact_choices.png")
        assertTrue(File("/tmp/v146/j1/screens/j1_hud_result_card.png").length() > 1000 || File("build/screensJ1/j1_hud_result_card.png").length() > 1000)
    }
}
