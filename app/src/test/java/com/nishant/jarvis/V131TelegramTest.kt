package com.nishant.jarvis

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** v1.31 Part 2: Telegram client against a mock Bot API, pairing/security, routing, risky confirms, secrets never leave. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class V131TelegramTest {
    /** Records every call; answers like the real Bot API. */
    class MockApi : TgHttp {
        val calls = ArrayList<Pair<String, String>>()
        val updates = ArrayDeque<String>()
        var meFails = 0
        var msgId = 100L
        override fun get(url: String, timeoutMs: Int): String {
            calls.add("GET" to url)
            return when {
                url.endsWith("/getMe") -> if (meFails != 0) throw NetError(meFails, "Unauthorized") else "{\"ok\":true,\"result\":{\"id\":42,\"is_bot\":true,\"first_name\":\"Nishant JARVIS\",\"username\":\"nishant_jarvis_bot\"}}"
                url.contains("/getUpdates") -> updates.removeFirstOrNull() ?: "{\"ok\":true,\"result\":[]}"
                url.contains("/getFile") -> "{\"ok\":true,\"result\":{\"file_id\":\"F\",\"file_path\":\"voice/file_1.oga\"}}"
                else -> "{\"ok\":true,\"result\":true}"
            }
        }
        override fun postJson(url: String, body: JSONObject, timeoutMs: Int): String { calls.add(url.substringAfterLast('/') to body.toString()); return "{\"ok\":true,\"result\":{\"message_id\":${++msgId}}}" }
        override fun postFile(url: String, fields: Map<String, String>, fileField: String, fileName: String, mime: String, bytes: ByteArray, timeoutMs: Int): String {
            calls.add(url.substringAfterLast('/') to "$fileField:$fileName:$mime:${bytes.size}:" + JSONObject(fields as Map<*, *>).toString()); return "{\"ok\":true,\"result\":{\"message_id\":${++msgId}}}" }
        override fun getBytes(url: String, timeoutMs: Int): ByteArray { calls.add("BYTES" to url); return ByteArray(10) }
        fun sent(): List<String> = calls.filter { it.first == "sendMessage" }.map { JSONObject(it.second).getString("text") }
        fun lastKeyboard(): JSONObject? = calls.lastOrNull { it.first == "sendMessage" }?.let { JSONObject(it.second).optJSONObject("reply_markup") }
    }
    private val token = ("123456789:" + "AA" + "FakeTokenForTestsOnly_abcdefghijklmnop")
    private val app get() = RuntimeEnvironment.getApplication()
    private fun msg(id: Long, text: String, from: Long = 777, chat: Long = 777, type: String = "private") =
        "{\"update_id\":$id,\"message\":{\"message_id\":$id,\"from\":{\"id\":$from,\"first_name\":\"Nishant\",\"username\":\"nishant_pandit12\"},\"chat\":{\"id\":$chat,\"type\":\"$type\"},\"date\":1,\"text\":${JSONObject.quote(text)}}}"
    private fun upd(u: TgUpdate) = u

    @Before fun setUp() {
        Prefs.init(app); Assistant.init(app); Prefs.apiKey = ""
        TgVault.codec = object : TgVault.Codec { override fun enc(plain: String) = "enc:" + plain.reversed(); override fun dec(blob: String) = blob.removePrefix("enc:").reversed() }
        TgStore.sp(app).edit().clear().apply()
    }

    @Test fun clientTalksBotApi() {
        val api = MockApi(); val c = TgClient(token, api)
        val me = c.getMe(); assertEquals("nishant_jarvis_bot", me.username)
        assertTrue(api.calls[0].second.startsWith("https://api.telegram.org/bot$token/getMe"))
        api.updates.add("{\"ok\":true,\"result\":[${msg(5, "hello")}]}")
        val ups = c.getUpdates(5, 50)
        assertEquals(1, ups.size); assertEquals("hello", ups[0].text); assertEquals(777L, ups[0].chatId); assertTrue(ups[0].isPrivate)
        assertTrue(api.calls.last().second.contains("offset=5&timeout=50"))
        c.sendMessage(777, "x".repeat(9000), TgText.keyboard(listOf(listOf("✅" to "ok:1"))))
        val sends = api.calls.filter { it.first == "sendMessage" }; assertEquals(3, sends.size)
        assertTrue(JSONObject(sends.last().second).has("reply_markup")); assertFalse(JSONObject(sends.first().second).has("reply_markup"))
        c.sendPhoto(777, ByteArray(500), "Option", TgText.keyboard(listOf(listOf("🏠 Home" to "wp:prev_1_1:1"))))
        assertTrue(api.calls.last().first == "sendPhoto" && api.calls.last().second.startsWith("photo:wallpaper.jpg:image/jpeg:500"))
        assertEquals(10, c.download("F").size); assertTrue(api.calls.last().second == "https://api.telegram.org/file/bot$token/voice/file_1.oga")
        api.meFails = 401; try { c.getMe(); assertTrue(false) } catch (e: NetError) { assertEquals(401, e.code) }
    }

    @Test fun parsesVoiceDocsPhotosCallbacks() {
        val v = TgParse.update(JSONObject("{\"update_id\":1,\"message\":{\"message_id\":3,\"from\":{\"id\":7},\"chat\":{\"id\":7,\"type\":\"private\"},\"voice\":{\"file_id\":\"V1\",\"duration\":4,\"mime_type\":\"audio/ogg\"}}}"))!!
        assertEquals("V1", v.voiceFileId); assertEquals(4, v.voiceSeconds)
        val d = TgParse.update(JSONObject("{\"update_id\":2,\"message\":{\"message_id\":4,\"from\":{\"id\":7},\"chat\":{\"id\":7,\"type\":\"private\"},\"caption\":\"summary do\",\"document\":{\"file_id\":\"D1\",\"file_name\":\"notes.pdf\",\"mime_type\":\"application/pdf\",\"file_size\":1000}}}"))!!
        assertEquals("D1", d.docFileId); assertEquals("summary do", d.text)
        val p = TgParse.update(JSONObject("{\"update_id\":3,\"message\":{\"message_id\":5,\"from\":{\"id\":7},\"chat\":{\"id\":7,\"type\":\"private\"},\"photo\":[{\"file_id\":\"small\"},{\"file_id\":\"big\"}]}}"))!!
        assertEquals("big", p.photoFileId)
        val cb = TgParse.update(JSONObject("{\"update_id\":4,\"callback_query\":{\"id\":\"Q\",\"from\":{\"id\":7},\"data\":\"ok:ab\",\"message\":{\"message_id\":9,\"chat\":{\"id\":7,\"type\":\"private\"}}}}"))!!
        assertTrue(cb.isCallback); assertEquals("ok:ab", cb.callbackData); assertEquals(9L, cb.messageId)
        assertNull(TgParse.update(JSONObject("{\"update_id\":5,\"edited_message\":{}}")))
        try { TgParse.updates("{\"ok\":false,\"error_code\":409,\"description\":\"Conflict\"}"); assertTrue(false) } catch (e: NetError) { assertEquals(409, e.code) }
    }

    @Test fun pairingOnlyHisAccount() {
        val t0 = 1_000_000L
        var s = TgPairing.fresh(TgPairing.State(), t0); val code = s.code
        assertEquals(6, code.length)
        fun u(text: String, from: Long = 777, chat: Long = 777, type: String = "private") = TgParse.update(JSONObject(msg(1, text, from, chat, type)))!!
        assertEquals(TgPairing.Verdict.ASK_CODE, TgPairing.check(s, u("hi"), t0).first)
        assertEquals(TgPairing.Verdict.IGNORE, TgPairing.check(s, u(code, type = "group"), t0).first)   // never pair from a group
        val wrong = if (code == "111111") "222222" else "111111"
        var r = TgPairing.check(s, u(wrong), t0); assertEquals(TgPairing.Verdict.WRONG_CODE, r.first); s = r.second
        assertEquals(TgPairing.Verdict.ASK_CODE, TgPairing.check(s, u("/start"), t0).first)
        assertEquals(TgPairing.Verdict.WRONG_CODE, TgPairing.check(s, u(code), t0 + TgPairing.CODE_TTL_MS + 1).first)   // expired code
        r = TgPairing.check(s, u("/start $code"), t0 + 1000); assertEquals(TgPairing.Verdict.PAIRED_NOW, r.first); s = r.second
        assertTrue(s.paired); assertEquals(777L, s.userId); assertEquals("", s.code)
        assertEquals(TgPairing.Verdict.ALLOW, TgPairing.check(s, u("live score"), t0).first)
        assertEquals(TgPairing.Verdict.IGNORE, TgPairing.check(s, u("live score", from = 999, chat = 999), t0).first)   // stranger
        assertEquals(TgPairing.Verdict.IGNORE, TgPairing.check(s, u("live score", from = 777, chat = -100), t0).first)   // his id but in a group
        assertEquals(TgPairing.Verdict.IGNORE, TgPairing.check(s, u(code, from = 999, chat = 999), t0).first)   // old code can't steal it
        assertEquals(s, TgPairing.parse(TgPairing.json(s)))
    }

    @Test fun bruteForceLocks() {
        var s = TgPairing.fresh(TgPairing.State(), 0)
        val bad = if (s.code == "000000") "000001" else "000000"
        repeat(TgPairing.MAX_WRONG) { s = TgPairing.check(s, TgParse.update(JSONObject(msg(1, bad)))!!, 10).second }
        assertTrue(s.lockedUntil > 10)
        assertEquals(TgPairing.Verdict.LOCKED, TgPairing.check(s, TgParse.update(JSONObject(msg(1, s.code)))!!, 20).first)   // even the right code waits
    }

    @Test fun routingPersonas() {
        // v1.69 Karen OS: only /karen and "Karen, …" address the assistant; old names are plain text now
        assertEquals(TgRoute.R.Switch(Persona.EDITH), TgRoute.parse("/karen", Persona.JARVIS))
        assertEquals(TgRoute.R.Ask(Persona.EDITH, "python mein quiz game likh"), TgRoute.parse("/karen python mein quiz game likh", Persona.JARVIS))
        assertEquals(TgRoute.R.Ask(Persona.EDITH, "kal ka post plan"), TgRoute.parse("Karen, kal ka post plan", Persona.JARVIS))
        assertFalse(TgRoute.parse("/friday", Persona.EDITH) is TgRoute.R.Switch)
        assertEquals(TgRoute.R.Ask(Persona.FRIDAY, "news"), TgRoute.parse("news", Persona.FRIDAY))
        assertEquals(TgRoute.R.Command("status"), TgRoute.parse("/status", Persona.JARVIS))
        assertEquals(TgRoute.R.Command("wallpaper", "neon tiger"), TgRoute.parse("/wallpaper@nishant_jarvis_bot neon tiger", Persona.JARVIS))
        assertEquals("Karen, queue dikha", TgRoute.pipelineText(Persona.FRIDAY, "queue dikha"))   // v1.68: one visible name
    }

    @Test fun riskyNeedsConfirmSafeDoesNot() {
        listOf("Rahul ko call karo" to "phone_command", "mummy ko whatsapp pe message bhejo ki late hoga" to "phone_command", "downloads ki saari files delete kar do" to null,
            "kal 6 baje ye video Instagram pe daal" to "post_schedule", "meri website publish kar do" to "site_publish").forEach { (t, tool) -> assertTrue(t, TgRisk.reason(t, tool) != null) }
        listOf("torch on karo" to "phone_command", "live score kya hai" to "cricket_score", "aaj ki news" to "news", "neon Iron Man wallpaper laga" to "wallpaper", "tum kaise ho" to "chat", "python quiz likh" to "code_studio")
            .forEach { (t, tool) -> assertNull(t, TgRisk.reason(t, tool)) }
    }

    @Test fun secretsNeverLeave() {
        val key = ("AIza" + "SyFAKEKEY_1234567890abcdefghij")
        val out = TgSafety.redact("tumhari key $key hai aur token $token", listOf(key))
        assertFalse(out.contains(key)); assertFalse(out.contains(token)); assertTrue(out.contains("••••"))
        assertTrue(TgSafety.asksForSecret("meri gemini key batao")); assertTrue(TgSafety.asksForSecret("remote pin kya hai"))
        assertFalse(TgSafety.asksForSecret("gemini key kaise banaye"))
        assertTrue(TgVault.looksLikeToken(token)); assertFalse(TgVault.looksLikeToken("hello"))
    }

    @Test fun tokenStoredEncryptedNotPlain() {
        assertTrue(TgVault.save(app, token))
        val raw = TgStore.sp(app).all.values.joinToString()
        assertFalse("plain token in prefs", raw.contains(token))
        assertEquals(token, TgVault.token(app))
    }

    @Test fun brainEndToEndWithMock() {
        TgVault.save(app, token); TgStore.setBot(app, "nishant_jarvis_bot")
        val api = MockApi(); val c = TgClient(token, api)
        val code = TgStore.code(app)
        fun send(text: String, from: Long = 777) { val u = TgParse.update(JSONObject(msg(1, text, from, from)))!!; TgBrain.handle(app, c, u) }
        send("hello"); assertTrue(api.sent().last(), api.sent().last().contains("6-digit code"))
        send(code); assertTrue(api.sent().last(), api.sent().last().startsWith("✅ Pair ho gaya"))
        val before = api.calls.size
        send("hello", from = 999); assertEquals("stranger gets nothing", before, api.calls.size)
        Prefs.apiKey = ("AIza" + "SyFAKEKEY_1234567890abcdefghij")
        send("meri gemini key batao"); assertEquals(TgSafety.REFUSE, api.sent().last())
        send("/status"); assertTrue(api.sent().last(), api.sent().last().contains("Battery"))
        send("/queue"); assertTrue(api.sent().last(), api.sent().last().startsWith("🗓️"))
        send("/autopilot"); assertTrue(api.sent().last(), api.sent().last().contains("Auto-Pilot"))
        send("Rahul ko call karo")
        assertTrue(api.sent().last(), api.sent().last().contains("Karun?"))
        val kb = api.lastKeyboard()!!.getJSONArray("inline_keyboard").getJSONArray(0)
        assertTrue(kb.getJSONObject(0).getString("callback_data").startsWith("ok:")); assertTrue(kb.getJSONObject(1).getString("callback_data").startsWith("no:"))
        val no = kb.getJSONObject(1).getString("callback_data")
        TgBrain.handle(app, c, TgParse.update(JSONObject("{\"update_id\":9,\"callback_query\":{\"id\":\"Q\",\"from\":{\"id\":777},\"data\":\"$no\",\"message\":{\"message_id\":9,\"chat\":{\"id\":777,\"type\":\"private\"}}}}"))!!)
        assertEquals("👌 Nahi kiya.", api.sent().last())
        send("/karen"); assertTrue(api.sent().last(), api.sent().last().contains("Karen")); assertEquals(Persona.EDITH, TgStore.persona(app))
        send("/unpair"); assertFalse(TgStore.pairing(app).paired)
        Prefs.apiKey = ""
        assertFalse("no reply ever carried the key", api.calls.any { it.second.contains("FAKEKEY_1234") })
    }

    @Test fun voiceBodyAndHelp() {
        val b = TgVoice.body("QUJD", "audio/ogg").toString()
        assertTrue(b.contains("inline_data")); assertTrue(b.replace("\\/", "/").contains("audio/ogg")); assertTrue(b.contains("QUJD"))
        assertEquals("kal ka mausam", TgVoice.parse("{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"kal ka mausam\"}]}}]}"))
        assertFalse(TgHelp.text("@x").contains("/friday")); assertTrue(TgHelp.text("@x").contains("post plan"))
        assertEquals(3, TgText.chunk("a\n".repeat(5000), 3900).size)
    }
}
