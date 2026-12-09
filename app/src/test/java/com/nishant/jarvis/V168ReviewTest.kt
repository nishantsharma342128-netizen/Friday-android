package com.nishant.jarvis

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** v1.68 review fixes: version, manifest permissions, intent validation, encrypted key storage (fallback), error logging. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V168ReviewTest {
    private fun file(vararg p: String) = p.map { File(it) }.first { it.exists() }

    @Test fun versionIs168() {
        assertTrue(AppVersion.CODE >= 83)   // v1.69 bumps on top of the v1.68 fixes
        val g = file("build.gradle", "app/build.gradle").let { f -> if (f.readText().contains("versionName")) f else File("app/build.gradle") }.readText()
        assertTrue(g.contains("versionName '${AppVersion.NAME}'") && g.contains("versionCode ${AppVersion.CODE}"))
        assertEquals(1, Regex("com.tom-roush:pdfbox-android").findAll(g).count())
    }

    @Test fun manifestPermissions() {
        val m = file("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml").readText()
        assertEquals(1, Regex("REQUEST_IGNORE_BATTERY_OPTIMIZATIONS").findAll(m).count())
        assertTrue(m.contains("""android.permission.READ_EXTERNAL_STORAGE" android:maxSdkVersion="32""""))
        assertTrue(m.contains("""android.permission.WRITE_EXTERNAL_STORAGE" android:maxSdkVersion="29""""))
    }

    @Test fun intentGuard() {
        assertNull(IntentGuard.cleanText(null)); assertNull(IntentGuard.cleanText("   "))
        assertEquals("hi", IntentGuard.cleanText("  hi "))
        assertEquals(20_000, IntentGuard.cleanText("x".repeat(50_000))!!.length)
        assertTrue(IntentGuard.schemeOk("CONTENT", setOf("content")))
        assertFalse(IntentGuard.schemeOk("file", setOf("content")))
        assertFalse(IntentGuard.schemeOk(null, setOf("content")))
        val i = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("file:///data/data/x/secret.pdf"))
        assertNull(IntentGuard.data(i))
        val ok = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("content://media/external/file/1"))
        assertEquals("content", IntentGuard.data(ok)!!.scheme)
    }

    @Test fun secretsMigrateAndFallBackToPlainPrefs() {
        val ctx = RuntimeEnvironment.getApplication()
        val plain = ctx.getSharedPreferences("t_plain", Context.MODE_PRIVATE)
        val enc = ctx.getSharedPreferences("t_enc", Context.MODE_PRIVATE)
        plain.edit().putString("gemini_key", "AIza-test").putString("name", "Nishant").commit()
        SecretPrefs.migrate(plain, enc)
        assertEquals("AIza-test", enc.getString("gemini_key", null))
        assertNull(plain.getString("gemini_key", null)); assertEquals("Nishant", plain.getString("name", null))
        // Robolectric has no AndroidKeyStore → open() falls back to the plain prefs and the Prefs API keeps working
        Prefs.init(ctx)
        Prefs.apiKey = " key123 "
        assertEquals("key123", Prefs.apiKey)
        Prefs.youtubeKey = "yt"; assertEquals("yt", Prefs.youtubeKey)
    }

    @Test fun errLogNeverThrows() {
        val n = Err.count
        Err.log("Test", IllegalStateException("boom"))
        assertEquals(n + 1, Err.count); assertTrue(Err.last!!.contains("boom"))
    }
}
