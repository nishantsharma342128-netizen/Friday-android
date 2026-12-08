package com.nishant.jarvis

import android.Manifest
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import android.os.Looper
import android.provider.ContactsContract
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V1671HonestTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun install(pkg: String, label: String) {
        val pm = shadowOf(app.packageManager)
        val ai = ApplicationInfo().apply { packageName = pkg; name = label; nonLocalizedLabel = label }
        pm.installPackage(PackageInfo().apply { packageName = pkg; applicationInfo = ai })
        pm.addResolveInfoForIntent(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), ResolveInfo().apply {
            nonLocalizedLabel = label
            activityInfo = ActivityInfo().apply { packageName = pkg; name = "$pkg.Main"; applicationInfo = ai; nonLocalizedLabel = label } })
    }
    private fun drain(): List<Intent> { val l = ArrayList<Intent>(); while (true) { val i = shadowOf(app).nextStartedActivity ?: break; l.add(i) }; return l }
    private fun idle() { val s = shadowOf(Looper.getMainLooper()); s.idleFor(Duration.ofMillis(200)); s.idle() }
    @Before fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE)
        Prefs.onboarded = true
        Assistant.init(app)
        listOf("com.whatsapp" to "WhatsApp", "com.google.android.youtube" to "YouTube").forEach { (p, l) -> install(p, l) }
        Actions.clearAppCache()
        ShadowContentResolver.registerProviderInternal(ContactsContract.AUTHORITY, V1613CmdReplayTest.FakeContacts().also { it.onCreate() })
        File(app.filesDir, "forge").deleteRecursively(); app.getSharedPreferences("jarvis_v140", 0).edit().clear().commit()
    }
    @After fun tearDown() { repeat(5) { idle() }; McuAgent.cancelForNew(); PowerPack.cancelForNew(); PowerPack.chainRunning = false; BrainEngine.freeChat = null; BrainEngine.hfTools = null; Prefs.bossMode = false; Persona.set(Persona.JARVIS); drain() }

    data class R(val started: List<Intent>, val log: List<String>, val route: List<String>) {
        fun wa() = started.firstOrNull { it.action == Intent.ACTION_VIEW && (it.`package` ?: "").startsWith("com.whatsapp") && it.dataString?.contains("whatsapp.com/send") == true }
        fun opened(pkg: String) = started.any { (it.`package` ?: it.component?.packageName) == pkg && it.action == Intent.ACTION_MAIN }
        fun agentScreen() = started.any { it.component?.className?.endsWith("AgentActivity") == true }
        val text get() = log.joinToString(" || ")
    }
    private fun go(t: String, boss: Boolean = true, voice: Boolean = true): R {
        Prefs.bossMode = boss; Persona.set(if (boss) Persona.EDITH else Persona.JARVIS)
        McuAgent.cancelForNew(); PowerPack.cancelForNew(); PowerPack.chainRunning = false; Assistant.pendingFollowUp = null; ActionLog.clear(); Assistant.log.clear(); Actions.bgOverride = false
        drain(); RouteProbe.take(); PersonaGate.newTurn()
        Assistant.handleText(t, fromVoice = voice)
        val st = ArrayList<Intent>(); repeat(20) { idle(); st.addAll(drain()); Thread.sleep(40) }
        return R(st, Assistant.log.map { it.who + ":" + it.text }, RouteProbe.take())
    }
    private fun ishaStillBoss(t: String, r: R) {
        assertEquals("$t → persona flipped: ${r.text}", Persona.EDITH, Prefs.persona)
        assertTrue("$t → boss mode went dead", IshaBoss.active())
        assertFalse("$t → split into fake tasks: ${r.text}", r.text.contains("kaam:") || r.agentScreen())
        assertFalse("$t → coder greeting: ${r.text}", r.text.contains("website ya app chahiye"))
        assertFalse("$t → false 'ho gaye': ${r.text}", r.text.contains("kaam ho gaye"))
    }

    // ---------------------------------------------------------------- the bug, reproduced (failed on v1.67)
    @Test fun ishaCommaWhatsAppSendsUnderBoss() {
        for (t in listOf("Karen, Rahul ko WhatsApp pe hi bhejo", "Hey Karen, Rahul ko WhatsApp pe hi bhejo", "karen: rahul ko whatsapp pe hi bhejo", "कैरन, राहुल को व्हाट्सएप पे हाय भेजो", "Karen Rahul ko WhatsApp pe hi bhejo", "Rahul ko WhatsApp pe hi bhejo")) {
            val r = go(t)
            val w = r.wa()
            assertTrue("$t → WhatsApp never opened: ${r.text} / ${r.started}", w != null)
            assertEquals(t, "919811111111", w!!.data?.getQueryParameter("phone"))
            assertEquals(t, "hi", w.data?.getQueryParameter("text"))
            ishaStillBoss(t, r)
            // no Screen Control on this phone → she says the truth (chat opened, press Send), never "bhej diya"
            assertTrue("$t → ${r.text}", r.log.any { it.startsWith("Karen:") && it.contains("Send dabao") })
        }
    }

    @Test fun everyPhoneActionRunsUnderIsha() {
        val cases = listOf<Pair<String, (R) -> Boolean>>(
            "Karen, YouTube kholo" to { r -> r.opened("com.google.android.youtube") },
            "YouTube kholo" to { r -> r.opened("com.google.android.youtube") },
            "Hey Karen, WhatsApp kholo" to { r -> r.opened("com.whatsapp") },
            "Karen, call mummy" to { r -> r.started.any { it.action == Intent.ACTION_CALL && it.dataString?.contains("919822222222") == true } },
            "call mummy" to { r -> r.started.any { it.action == Intent.ACTION_CALL } },
            "karen, mummy ko call karo" to { r -> r.started.any { it.action == Intent.ACTION_CALL } },
            "Karen, alarm 6 baje laga do" to { r -> r.started.any { it.action == android.provider.AlarmClock.ACTION_SET_ALARM } },
            "alarm 6 baje laga do" to { r -> r.started.any { it.action == android.provider.AlarmClock.ACTION_SET_ALARM } },
            "Karen, camera kholo" to { r -> r.started.any { it.action == android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA } },
            "Karen, volume badha do" to { r -> r.route.any { it.contains("volume") } },
            "Karen, torch on karo" to { r -> r.route.any { it.contains("torch") } },
        )
        for ((t, ok) in cases) { val r = go(t); assertTrue("$t → ${r.route} ${r.started} ${r.text}", ok(r)); ishaStillBoss(t, r) }
    }

    @Test fun realChainUnderBossStaysIsha() {
        val r = go("Karen, whatsapp kholo aur screenshot lo")
        assertEquals(r.text, Persona.EDITH, Prefs.persona); assertTrue(IshaBoss.active())
        assertFalse(r.text, r.text.contains("JARVIS: whatsapp"))
        assertFalse(r.text, Regex("\\d\\. \\w+: edith(\\n|$)").containsMatchIn(r.text))
        assertTrue(r.text, r.text.contains("WhatsApp khol rahi"))
    }

    @Test fun bossOffStillWorks() {
        val r = go("Karen, Rahul ko WhatsApp pe hi bhejo", boss = false)
        assertTrue(r.text, r.wa() != null)
    }

    // ---------------------------------------------------------------- no false success
    @Test fun addressStrip() {
        assertEquals("edith call mummy", HonestGuard.stripAddress("edith, call mummy"))
        assertEquals("hey edith call mummy", HonestGuard.stripAddress("hey edith: call mummy"))
        assertEquals("edith", HonestGuard.stripAddress("edith,"))
        assertEquals("rahul ko hi bhejo, aur call karo", HonestGuard.stripAddress("rahul ko hi bhejo, aur call karo"))
        assertEquals("edith ek website bana", HonestGuard.stripAddress("edith ek website bana"))
        val p = AgentPlanner.plan("edith, call mummy", McuStore.roles) { CommandParser.parse(it) }
        assertNull("one ask, not a plan: $p", p)
    }

    @Test fun guardCatchesDoneClaims() {
        fun yes(q: String, a: String) = assertTrue("should catch: '$q' → '$a' (norm '${TextUtil.normalize(q)}' / '${TextUtil.normalize(a)}')", HonestGuard.fix(q, a) != null)
        fun no(q: String, a: String) = assertNull("should pass: '$q' → '$a'", HonestGuard.fix(q, a))
        yes("Rahul ko whatsapp pe hi bhejo", "Ok Sir, Rahul ko message bhej diya ✅")
        yes("isha mere bhai ko whatsapp kar do", "Ho gaya Sir!")
        yes("youtube kholo", "YouTube khol diya Sir")
        yes("राहुल को व्हाट्सएप पे हाय भेजो", "हो गया सर, भेज दिया")
        no("whatsapp kya hai", "WhatsApp ek chat app hai")
        no("Rahul ko whatsapp pe hi bhejo", "Sir, Screen Control band hai, isliye nahi bhej payi")
        no("python kya hai samjhao", "Python ek language hai, done?")
        for (p in listOf(Persona.EDITH, Persona.JARVIS, Persona.FRIDAY)) assertTrue(p, McuStyle.prompt(p, "x", "", "", "").contains("mat bolo jab tak tool"))
        assertTrue("hf prompt", HfBrain.system(Persona.EDITH, null).contains("Never say an action is done"))
    }

    @Test fun chatCannotFakeAnAction() {
        Prefs.bossMode = true; Persona.set(Persona.EDITH)
        BrainEngine.hfTools = null
        BrainEngine.freeChat = { _, _ -> "Ho gaya Sir, maine message bhej diya ✅" to "test-ai" }
        Assistant.log.clear(); drain()
        BrainEngine.ask(app, "mere bhai ko whatsapp pe wo wala message bhej do")
        val st = ArrayList<Intent>(); repeat(25) { idle(); st.addAll(drain()); Thread.sleep(40) }
        val log = Assistant.log.map { it.who + ":" + it.text }
        assertFalse("fake success reached him: $log", log.any { (it.startsWith("ISHA:") || it.startsWith("Karen:")) && it.contains("bhej diya") })
        assertTrue("$log", log.any { it.contains("🛡️") || it.contains("hua nahi") || it.contains("nahi mila") })
    }
}
