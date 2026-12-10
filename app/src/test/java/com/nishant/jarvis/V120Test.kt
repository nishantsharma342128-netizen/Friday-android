package com.nishant.jarvis

import android.content.Context
import android.content.pm.PackageManager
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** v1.20 audit regression tests: one per bug fixed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V120Test {
    private fun fx(n: String) = javaClass.getResource("/v120/$n")!!.readText()
    private val manifest by lazy { listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml")).first { it.exists() }.readText() }
    private fun src(n: String) = listOf(File("src/main/java/com/nishant/jarvis/$n"), File("app/src/main/java/com/nishant/jarvis/$n")).first { it.exists() }.readText()

    // 1. bad key 400 -> 401 (real Gemini wording)
    @Test fun badKey400BecomesAuthError() {
        val e = GeminiErr.classify(400, fx("gemini_400_badkey.json"), "https://generativelanguage.googleapis.com/v1beta/models/x:generateContent")
        assertEquals(401, e.code)
        assertTrue(GeminiErr.hinglish(e).contains("galat"))
        assertTrue(GeminiErr.hinglish(e).contains("aistudio.google.com"))
        // a normal 400 (bad request) stays 400, and non-Gemini URLs are untouched
        assertEquals(400, GeminiErr.classify(400, "{\"error\":{\"message\":\"Invalid JSON payload\"}}", "https://generativelanguage.googleapis.com/x").code)
        assertEquals(400, GeminiErr.classify(400, fx("gemini_400_badkey.json"), "https://api.example.com").code)
    }

    // 2. empty key never hits the network
    @Test fun emptyKeyShortCircuits() {
        val e = try { Net.postJson("https://generativelanguage.googleapis.com/v1beta/models/m:generateContent", JSONObject(), mapOf("x-goog-api-key" to "")); null } catch (x: NetError) { x }
        assertNotNull(e); assertEquals(-1, e!!.code)
        assertTrue(GeminiErr.hinglish(e).contains("nahi daali"))
    }

    // 3. per-day vs per-minute 429 (real per-day body from the live API)
    @Test fun perDayVsPerMinute() {
        val day = fx("gemini_429_perday.json"); val min = fx("gemini_429_perminute.json")
        assertTrue(GeminiErr.isPerDay(day)); assertFalse(GeminiErr.isPerMinute(day))
        assertTrue(GeminiErr.isPerMinute(min)); assertFalse(GeminiErr.isPerDay(min))
        assertTrue(GeminiErr.hinglish(NetError(429, min)).contains("1 minute"))
        assertTrue(GeminiErr.hinglish(NetError(429, day), "kal 12:30 PM").contains("quota khatam"))
    }

    // 3b. chat walk: per-minute 429 on every model -> rpm error and the day meter is NOT marked exhausted
    @Test fun chatPerMinuteDoesNotBurnDay() {
        Prefs.init(RuntimeEnvironment.getApplication()); Prefs.apiKey = "AIzaTEST"
        val meter = QuotaMeter(null)
        val min = fx("gemini_429_perminute.json")
        val e = try { Gemini.chat("hi", "", emptyList(), false, meter, listOf("a", "b")) { _, _ -> throw NetError(429, min) }; null } catch (x: NetError) { x }
        assertEquals(429, e!!.code); assertTrue(GeminiErr.isPerMinute(e.message))
        assertEquals(0, meter.exhaustedCount())
        val day = fx("gemini_429_perday.json")
        val e2 = try { Gemini.chat("hi", "", emptyList(), false, meter, listOf("a", "b")) { _, _ -> throw NetError(429, day) }; null } catch (x: NetError) { x }
        assertEquals(429, e2!!.code); assertFalse(GeminiErr.isPerMinute(e2.message)); assertEquals(2, meter.exhaustedCount())
    }

    // 3c. request shape matches the real REST API
    @Test fun chatBodyShape() {
        Prefs.init(RuntimeEnvironment.getApplication())
        val b = Gemini.chatBody("sys", emptyList(), "score kya hai", "gemini-3.5-flash", grounded = true, thinking = true)
        assertTrue(b.has("system_instruction")); assertEquals("user", b.getJSONArray("contents").getJSONObject(0).getString("role"))
        assertTrue(b.getJSONArray("tools").getJSONObject(0).has("google_search"))
        assertEquals("low", b.getJSONObject("generationConfig").getJSONObject("thinkingConfig").getString("thinkingLevel"))
        assertFalse(Gemini.chatBody("s", emptyList(), "x", "gemini-flash-latest", false, true).getJSONObject("generationConfig").has("thinkingConfig"))
    }

    // 4. no-key message in the chat brain says "nahi daali", not "galat"
    @Test fun noKeyMessageIsHonest() {
        val s = src("BrainEngine.kt")
        assertTrue(s.contains("-1 -> Result(\"Gemini key abhi nahi daali hai"))
        assertFalse(Regex("401, -1 ->").containsMatchIn(s))
    }

    // 5. no dead model names (404 "no longer available to new users", verified live 27 Oct)
    @Test fun noDeadFallbackModels() {
        assertFalse(src("FridaySeo.kt").contains("\"gemini-2.5-flash-lite\""))
        for (m in EdithGen.AUTO_MODELS + Prefs.FALLBACK_MODELS + PowerPack.ROUTER_MODELS) assertFalse(m, m.startsWith("gemini-2.") || m.startsWith("gemini-1."))
    }

    // 8. precise location declared (remote location needs it)
    @Test fun fineLocationDeclared() {
        assertTrue(manifest.contains("android.permission.ACCESS_FINE_LOCATION"))
        assertTrue(manifest.contains("android.permission.ACCESS_BACKGROUND_LOCATION"))
    }

    // 9. unlock listener registered at runtime in the always-on remote service
    @Test fun unlockRegisteredAtRuntime() {
        val s = src("RemoteDevices.kt")
        val svc = s.substring(s.indexOf("class RemoteWatchService"), s.indexOf("class RemoteSmsReceiver"))
        assertTrue(svc.contains("ACTION_USER_PRESENT")); assertTrue(svc.contains("unregisterReceiver"))
    }

    // 10. every runtime receiver goes through Rx (explicit export flag) except null battery sticky reads
    @Test fun receiversHaveFlags() {
        val dir = listOf(File("src/main/java/com/nishant/jarvis"), File("app/src/main/java/com/nishant/jarvis")).first { it.exists() }
        dir.listFiles()!!.filter { it.name.endsWith(".kt") && it.name != "V120.kt" }.forEach { f ->
            Regex("(?<![a-zA-Z])registerReceiver\\(([^,)]+),").findAll(f.readText()).forEach { m -> assertEquals("${f.name}: ${m.value}", "null", m.groupValues[1].trim().substringAfterLast('(')) }
        }
    }

    // 11. camera asks permission before ACTION_IMAGE_CAPTURE
    @Test fun cameraAsksPermissionFirst() {
        val s = src("ImageAskActivity.kt")
        val open = s.substring(s.indexOf("private fun openCamera"))
        assertTrue(open.indexOf("requestPermissions") in 1 until open.indexOf("ACTION_IMAGE_CAPTURE"))
    }

    // 12. exact alarm permission + no raw setAlarmClock left outside Compat
    @Test fun exactAlarmsSafe() {
        assertTrue(manifest.contains("android.permission.USE_EXACT_ALARM"))
        assertTrue(manifest.contains("android.permission.SCHEDULE_EXACT_ALARM"))
        assertFalse(src("RemoteAlarm.kt").contains(".setAlarmClock(")); assertFalse(src("RemoteSchedule.kt").contains(".setAlarmClock("))
    }

    // 13. compat helpers don't throw
    @Test fun compatLocation() {
        val c = RuntimeEnvironment.getApplication()
        Compat.locationOn(c.getSystemService(android.location.LocationManager::class.java)); assertFalse(Compat.locationOn(null))
    }

    // 15. Self-check: report text + every free API covered + activity registered
    @Test fun selfCheckCoverage() {
        val c: Context = RuntimeEnvironment.getApplication(); Prefs.init(c); Prefs.apiKey = ""
        val titles = SelfCheck.PROBES.joinToString { it.title }
        for (w in listOf("Open-Meteo", "OSRM", "Nominatim", "Cricinfo", "CoinGecko", "er-api", "Pollinations")) assertTrue(w, titles.contains(w))
        val local = SelfCheck.local(c)
        assertTrue(local.any { it.title.startsWith("Gemini key") && it.ok == false })
        assertTrue(local.filter { it.ok == false }.all { it.fix != null || it.optional })
        val rep = SelfCheck.report(local)
        assertTrue(rep.contains("JARVIS v" + AppVersion.NAME)); assertTrue(rep.contains("❌"))
        assertTrue(manifest.contains(".SelfCheckActivity"))
        assertTrue(FeatureHub.byId("self_check") != null)   // v1.53: Self-check lives once in Saare features (Settings links there)
        assertFalse(SelfCheck.geminiPing("").first)
    }

    // 16. router: new self-check voice command doesn't collide with trip / rates / score
    @Test fun routerSelfCheckAndCollisions() {
        Prefs.init(RuntimeEnvironment.getApplication())
        for (t in listOf("self check karo", "JARVIS self-check chalao", "app ka check karo", "diagnose karo")) assertEquals(t, Cmd.SelfCheck, CommandParser.parse(t))
        assertTrue(CommandParser.parse("bitcoin ka rate") is Cmd.Rates)
        assertTrue(CommandParser.parse("Manali trip plan kar bike se 3 din 8000 budget") is Cmd.Trip)
        assertFalse(CommandParser.parse("IND NZ score kya hai") is Cmd.Trip)
        assertFalse(CommandParser.parse("mera phone check karo battery kitni hai") is Cmd.SelfCheck)
    }

    // 17. R8: every @JavascriptInterface method name survives in the release dex (bridges break silently if renamed)
    @Test fun releaseKeepsJsBridgeMethods() {
        val dir = listOf(File("src/main/java/com/nishant/jarvis"), File("app/src/main/java/com/nishant/jarvis")).first { it.exists() }
        val names = dir.listFiles()!!.filter { it.name.endsWith(".kt") }.flatMap { Regex("@JavascriptInterface\\s+fun\\s+([a-zA-Z]+)").findAll(it.readText()).map { m -> m.groupValues[1] }.toList() }.toSet()
        assertTrue(names.size >= 10)
        val gradle = listOf(File("build.gradle"), File("app/build.gradle")).first { it.exists() && it.readText().contains("minifyEnabled") }.readText()
        assertTrue(gradle.contains("proguard-android-optimize.txt"))   // default file keeps @JavascriptInterface members
        val apk = listOf(File("build/outputs/apk/release/app-release.apk"), File("app/build/outputs/apk/release/app-release.apk")).firstOrNull { it.exists() } ?: return
        val dex = java.util.zip.ZipFile(apk).use { z -> z.entries().toList().filter { it.name.matches(Regex("classes\\d*\\.dex")) }.map { e -> String(z.getInputStream(e).readBytes(), Charsets.ISO_8859_1) } }.joinToString("")
        for (n in names) assertTrue("JS bridge method renamed/stripped in release: $n", dex.contains(n))
    }
}
