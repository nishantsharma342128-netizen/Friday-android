package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.Locale

/**
 * v1.31 JARVIS Telegram bot — pure parts (unit-tested in V131TelegramTest against a mock HTTP).
 * No server: the bot runs inside the app on his phone (TelegramBotService, long-polling getUpdates). Only his paired account is answered.
 */
interface TgHttp {
    /** GET → body text; throws [NetError] with the HTTP code on non-2xx. */
    fun get(url: String, timeoutMs: Int): String
    fun postJson(url: String, body: JSONObject, timeoutMs: Int): String
    fun postFile(url: String, fields: Map<String, String>, fileField: String, fileName: String, mime: String, bytes: ByteArray, timeoutMs: Int): String
    fun getBytes(url: String, timeoutMs: Int): ByteArray
}

data class TgUpdate(
    val updateId: Long, val chatId: Long, val chatType: String, val fromId: Long, val fromName: String, val username: String,
    val messageId: Long, val text: String,
    val voiceFileId: String? = null, val voiceSeconds: Int = 0, val voiceMime: String = "audio/ogg",
    val docFileId: String? = null, val docName: String = "", val docMime: String = "", val docSize: Long = 0,
    val photoFileId: String? = null,
    val callbackId: String? = null, val callbackData: String? = null
) {
    val isCallback get() = callbackId != null
    val isPrivate get() = chatType == "private"
}

object TgParse {
    fun updates(resp: String): List<TgUpdate> {
        val o = JSONObject(resp)
        if (!o.optBoolean("ok")) throw NetError(o.optInt("error_code", 500), o.optString("description", "telegram error"))
        val a = o.optJSONArray("result") ?: return emptyList()
        return (0 until a.length()).mapNotNull { update(a.getJSONObject(it)) }
    }
    fun update(u: JSONObject): TgUpdate? {
        val id = u.optLong("update_id")
        u.optJSONObject("callback_query")?.let { cq ->
            val from = cq.optJSONObject("from") ?: JSONObject(); val msg = cq.optJSONObject("message") ?: JSONObject(); val chat = msg.optJSONObject("chat") ?: JSONObject()
            return TgUpdate(id, chat.optLong("id"), chat.optString("type", "private"), from.optLong("id"), from.optString("first_name"), from.optString("username"), msg.optLong("message_id"), "",
                callbackId = cq.optString("id"), callbackData = cq.optString("data"))
        }
        val m = u.optJSONObject("message") ?: return null   // edited messages / channel posts are ignored
        val chat = m.optJSONObject("chat") ?: return null; val from = m.optJSONObject("from") ?: JSONObject()
        val voice = m.optJSONObject("voice") ?: m.optJSONObject("audio")
        val doc = m.optJSONObject("document")
        val photos = m.optJSONArray("photo")
        return TgUpdate(id, chat.optLong("id"), chat.optString("type"), from.optLong("id"), from.optString("first_name"), from.optString("username"), m.optLong("message_id"),
            m.optString("text").ifBlank { m.optString("caption") },
            voiceFileId = voice?.optString("file_id"), voiceSeconds = voice?.optInt("duration") ?: 0, voiceMime = voice?.optString("mime_type")?.ifBlank { null } ?: "audio/ogg",
            docFileId = doc?.optString("file_id"), docName = doc?.optString("file_name") ?: "", docMime = doc?.optString("mime_type") ?: "", docSize = doc?.optLong("file_size") ?: 0,
            photoFileId = photos?.let { if (it.length() > 0) it.getJSONObject(it.length() - 1).optString("file_id") else null })
    }
    fun ok(resp: String): JSONObject { val o = JSONObject(resp); if (!o.optBoolean("ok")) throw NetError(o.optInt("error_code", 500), o.optString("description")); return o }
}

/** Telegram Bot API client (https://core.telegram.org/bots/api). The token never leaves this object's URLs and is never logged. */
class TgClient(private val token: String, private val http: TgHttp) {
    private val base get() = "https://api.telegram.org/bot$token/"
    data class Me(val id: Long, val username: String, val name: String)
    fun getMe(): Me { val r = TgParse.ok(http.get(base + "getMe", 20_000)).getJSONObject("result"); return Me(r.optLong("id"), r.optString("username"), r.optString("first_name")) }
    fun getUpdates(offset: Long, timeoutSec: Int = 50): List<TgUpdate> =
        TgParse.updates(http.get(base + "getUpdates?offset=$offset&timeout=$timeoutSec&allowed_updates=" + enc("[\"message\",\"callback_query\"]"), (timeoutSec + 15) * 1000))
    fun deleteWebhook() { try { http.get(base + "deleteWebhook", 20_000) } catch (_: Exception) {} }
    fun sendMessage(chatId: Long, text: String, keyboard: JSONObject? = null, replyTo: Long? = null): Long {
        var last = 0L
        val parts = TgText.chunk(text)
        parts.forEachIndexed { i, part ->
            val b = JSONObject().put("chat_id", chatId).put("text", part).put("disable_web_page_preview", true)
            if (i == parts.size - 1) keyboard?.let { b.put("reply_markup", it) }
            if (i == 0 && replyTo != null && replyTo > 0) b.put("reply_to_message_id", replyTo).put("allow_sending_without_reply", true)
            last = TgParse.ok(http.postJson(base + "sendMessage", b, 30_000)).optJSONObject("result")?.optLong("message_id") ?: 0L
        }
        return last
    }
    fun sendPhoto(chatId: Long, bytes: ByteArray, caption: String, keyboard: JSONObject? = null): Long {
        val f = linkedMapOf("chat_id" to chatId.toString(), "caption" to caption.take(1000)); keyboard?.let { f["reply_markup"] = it.toString() }
        return TgParse.ok(http.postFile(base + "sendPhoto", f, "photo", "wallpaper.jpg", "image/jpeg", bytes, 90_000)).optJSONObject("result")?.optLong("message_id") ?: 0L
    }
    fun sendDocument(chatId: Long, bytes: ByteArray, name: String, mime: String, caption: String = ""): Long {
        val f = linkedMapOf("chat_id" to chatId.toString(), "caption" to caption.take(1000))
        return TgParse.ok(http.postFile(base + "sendDocument", f, "document", name, mime, bytes, 120_000)).optJSONObject("result")?.optLong("message_id") ?: 0L
    }
    fun answerCallback(id: String, text: String = "") { try { http.postJson(base + "answerCallbackQuery", JSONObject().put("callback_query_id", id).put("text", text.take(190)), 15_000) } catch (_: Exception) {} }
    fun removeKeyboard(chatId: Long, messageId: Long) { try { http.postJson(base + "editMessageReplyMarkup", JSONObject().put("chat_id", chatId).put("message_id", messageId).put("reply_markup", JSONObject().put("inline_keyboard", JSONArray())), 15_000) } catch (_: Exception) {} }
    fun typing(chatId: Long, action: String = "typing") { try { http.postJson(base + "sendChatAction", JSONObject().put("chat_id", chatId).put("action", action), 10_000) } catch (_: Exception) {} }
    /** getFile → download bytes (bots can download up to 20 MB). */
    fun download(fileId: String): ByteArray {
        val path = TgParse.ok(http.get(base + "getFile?file_id=" + enc(fileId), 20_000)).getJSONObject("result").getString("file_path")
        return http.getBytes("https://api.telegram.org/file/bot$token/$path", 120_000)
    }
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
}

object TgText {
    const val MAX = 3900
    fun chunk(t: String, max: Int = MAX): List<String> {
        val s = t.ifBlank { "…" }; if (s.length <= max) return listOf(s)
        val out = ArrayList<String>(); var rest = s
        while (rest.length > max) { var cut = rest.lastIndexOf('\n', max); if (cut < max / 2) cut = rest.lastIndexOf(' ', max); if (cut < max / 2) cut = max
            out.add(rest.substring(0, cut).trimEnd()); rest = rest.substring(cut).trimStart() }
        if (rest.isNotBlank()) out.add(rest); return out
    }
    fun keyboard(rows: List<List<Pair<String, String>>>): JSONObject = JSONObject().put("inline_keyboard", JSONArray().apply {
        rows.forEach { r -> put(JSONArray().apply { r.forEach { (label, data) -> put(JSONObject().put("text", label).put("callback_data", data.take(64))) } }) } })
}

/** Pairing: the first message must be the 6-digit code shown in the app; afterwards only that account (user id + private chat) is answered. */
object TgPairing {
    data class State(val chatId: Long = 0, val userId: Long = 0, val name: String = "", val code: String = "", val codeAt: Long = 0, val wrong: Int = 0, val lockedUntil: Long = 0) {
        val paired get() = chatId != 0L && userId != 0L
    }
    enum class Verdict { ALLOW, PAIRED_NOW, WRONG_CODE, ASK_CODE, LOCKED, IGNORE }
    const val CODE_TTL_MS = 15 * 60_000L
    const val MAX_WRONG = 5
    const val LOCK_MS = 10 * 60_000L
    private val rnd = SecureRandom()
    fun newCode(): String = (100000 + rnd.nextInt(900000)).toString()
    fun fresh(s: State, now: Long): State = s.copy(code = newCode(), codeAt = now, wrong = 0)
    fun codeValid(s: State, now: Long) = s.code.length == 6 && now - s.codeAt <= CODE_TTL_MS
    /** Decides what to do with an incoming update; returns the new state too (pairing / wrong counter). */
    fun check(s: State, u: TgUpdate, now: Long): Pair<Verdict, State> {
        if (s.paired) return (if (u.fromId == s.userId && u.chatId == s.chatId) Verdict.ALLOW else Verdict.IGNORE) to s
        if (!u.isPrivate || u.isCallback) return Verdict.IGNORE to s
        if (now < s.lockedUntil) return Verdict.LOCKED to s
        val digits = u.text.trim().removePrefix("/start").trim().replace(" ", "")
        if (!Regex("^\\d{6}$").matches(digits)) return Verdict.ASK_CODE to s
        if (codeValid(s, now) && digits == s.code) return Verdict.PAIRED_NOW to s.copy(chatId = u.chatId, userId = u.fromId, name = u.fromName.ifBlank { u.username }, code = "", wrong = 0)
        val w = s.wrong + 1
        return Verdict.WRONG_CODE to (if (w >= MAX_WRONG) s.copy(wrong = 0, lockedUntil = now + LOCK_MS, code = newCode(), codeAt = now) else s.copy(wrong = w))
    }
    fun json(s: State): String = JSONObject().put("chat", s.chatId).put("user", s.userId).put("name", s.name).put("code", s.code).put("codeAt", s.codeAt).put("wrong", s.wrong).put("locked", s.lockedUntil).toString()
    fun parse(j: String?): State = try { JSONObject(j ?: "{}").let { State(it.optLong("chat"), it.optLong("user"), it.optString("name"), it.optString("code"), it.optLong("codeAt"), it.optInt("wrong"), it.optLong("locked")) } } catch (_: Exception) { State() }
}

/** Which persona + text a Telegram message means. "/friday kal ka plan", "FRIDAY, …", "/edith" (switch for the next messages). */
object TgRoute {
    sealed class R {
        data class Ask(val persona: String, val text: String) : R()
        data class Switch(val persona: String) : R()
        data class Command(val name: String, val arg: String = "") : R()
    }
    val COMMANDS = setOf("start", "help", "status", "phone", "queue", "posts", "autopilot", "wallpaper", "live", "unpair", "pdf", "cancel")
    fun parse(text: String, current: String): R {
        val t = text.trim()
        val m = Regex("^/([a-zA-Z_]+)(?:@\\w+)?\\s*([\\s\\S]*)$").find(t)
        if (m != null) {
            val cmd = m.groupValues[1].lowercase(Locale.ROOT); val arg = m.groupValues[2].trim()
            val p = when (cmd) { "jarvis" -> Persona.JARVIS; "friday" -> Persona.FRIDAY; "karen", "edith", "isha", "ishaa" -> Persona.EDITH; else -> null }
            if (p != null) return if (arg.isBlank()) R.Switch(p) else R.Ask(p, arg)
            if (cmd in COMMANDS) return R.Command(cmd, arg)
            return R.Ask(current, arg.ifBlank { cmd })
        }
        val who = Regex("^(?:hey |ok |oye )?(karen|jarvis|friday|edith|isha|ishaa)\\b[\\s,:!-]*", RegexOption.IGNORE_CASE).find(t)
        if (who != null) {
            val p = when (who.groupValues[1].lowercase(Locale.ROOT)) { "friday" -> Persona.FRIDAY; "karen", "edith", "isha", "ishaa" -> Persona.EDITH; else -> Persona.JARVIS }
            val rest = t.substring(who.range.last + 1).trim()
            return if (rest.isBlank()) R.Switch(p) else R.Ask(p, rest)
        }
        return R.Ask(current, t)
    }
    /** Text handed to the app's normal chat pipeline: persona name in front so FRIDAY/EDITH answer as themselves. */
    fun pipelineText(persona: String, text: String): String = when (persona) { Persona.FRIDAY -> "Karen, $text"; Persona.EDITH -> "Karen, $text"; else -> text }
}

/** Risky phone actions need a ✅ tap in Telegram first (then the app's own confirm rules still apply). */
object TgRisk {
    private val RISKY = listOf(
        Regex("\\b(?:call|phone|fone|dial)\\b.*\\b(?:kar|karo|lagao|laga|milao|do)\\b|\\bko call\\b|\\bcall kar") to "call",
        Regex("\\b(?:message|msg|sms|whatsapp|watsapp|whats app)\\b.*\\b(?:bhej|bhejo|send|kar|karo|daal|likh)|\\b(?:bhej do|bhejdo|send kar)\\b") to "message bhejna",
        Regex("\\b(?:delete|del|mita|mitao|mita do|hata do|hatao|uninstall|format|reset|saaf kar)\\b") to "delete / hatana",
        Regex("\\b(?:post|upload|publish|daal do|daal de|live kar)\\b") to "post / publish",
        Regex("\\b(?:kharid|khareed|buy|order|pay|payment|paise bhej|transfer|upi)\\b") to "kharidna / paise",
        Regex("\\b(?:lost mode|alarm baja|siren|lock kar|phone lock)\\b") to "phone lock / alarm")
    private val RISKY_TOOLS = mapOf("phone_command" to "", "post_schedule" to "post schedule", "site_publish" to "website publish", "browser_agent" to "browser mein kaam", "autopilot" to "Auto-Pilot set", "lost_phone" to "lost mode")
    /** null = safe; else a short Hinglish reason shown on the confirm buttons. */
    fun reason(text: String, tool: String?): String? {
        val t = text.lowercase(Locale.ROOT)
        val hit = RISKY.firstOrNull { it.first.containsMatchIn(t) }?.second
        if (tool == "phone_command") return hit   // torch / volume / brightness are safe; call / message need a tap
        if (tool != null && tool in RISKY_TOOLS) return hit ?: RISKY_TOOLS[tool]
        if (tool in setOf("cricket_score", "news", "weather", "rates", "link_summary", "link_points", "link_caption", "link_script", "pdf_chat", "page_summary", "post_queue", "wallpaper", "wallpaper_undo",
                "live_wallpaper", "wallpaper_3d", "chat", "code_studio", "edith_code", "design", "design_picker", "video_pack", "trip", "radar", "self_check", "telegram")) return null
        return hit
    }
}

/** Never let a secret out: Gemini key, Remote PIN, the bot token (and anything shaped like a Google key / bot token). */
object TgSafety {
    private val GOOGLE_KEY = Regex("AIza[0-9A-Za-z_\\-]{20,}")
    private val BOT_TOKEN = Regex("\\b\\d{6,12}:[A-Za-z0-9_\\-]{30,}\\b")
    fun redact(text: String, secrets: List<String>): String {
        var s = text
        secrets.filter { it.length >= 4 }.sortedByDescending { it.length }.forEach { s = s.replace(it, "••••") }
        return s.replace(GOOGLE_KEY, "••••").replace(BOT_TOKEN, "••••")
    }
    private val ASK_SECRET = Regex("\\b(?:gemini|api|google)\\s*key\\b|\\bremote\\s*pin\\b|\\bpin (?:kya|batao|bata|dikha)|\\b(?:bot )?token (?:kya|batao|bata|dikha)|\\bpassword (?:kya|batao|bata|dikha)")
    fun asksForSecret(text: String): Boolean {
        val t = text.lowercase(Locale.ROOT)
        return ASK_SECRET.containsMatchIn(t) && Regex("\\b(?:kya|batao|bata|dikha|dikhao|bhejo|bhej|send|show|tell|de do|do|copy)\\b").containsMatchIn(t)
    }
    const val REFUSE = "🔒 Ye main Telegram pe kabhi nahi bhejta — Gemini key, Remote PIN aur bot token sirf tere phone mein rehte hain. App kholke Settings mein dekh lo."
}

/** Voice note → text with his own Gemini key (inline audio). */
object TgVoice {
    fun body(b64: String, mime: String): JSONObject = JSONObject()
        .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray()
            .put(JSONObject().put("text", "Transcribe this voice note exactly as spoken. He speaks Hinglish (Hindi + English); write Hindi words in Roman script. Reply with ONLY the transcript, nothing else."))
            .put(JSONObject().put("inline_data", JSONObject().put("mime_type", mime.ifBlank { "audio/ogg" }).put("data", b64))))))
        .put("generationConfig", JSONObject().put("temperature", 0).put("maxOutputTokens", 800))
    fun parse(resp: String): String = try {
        val parts = JSONObject(resp).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
        (0 until parts.length()).joinToString("") { parts.getJSONObject(it).optString("text") }.trim()
    } catch (_: Exception) { "" }
    const val NEED_KEY = "🎙️ Voice note samajhne ke liye app mein apni free Gemini key chahiye (Settings → Gemini key). Tab tak text mein likh do."
}

object TgHelp {
    fun text(bot: String): String = """🤖 Karen Telegram ($bot)
Seedha likho jaise app mein bolte ho:
• "live score kya hai", "aaj ki news", "aaj mausam"
• link bhejo + "iska summary"
• PDF bhejo → phir sawaal poochho (page number ke saath)
• /friday kal 6 baje ka post plan · /isha python mein quiz game likh (files aayengi)
• "neon Iron Man wallpaper laga" → photos + buttons
• /status phone ki battery/storage · /queue posts · /autopilot
• 🎙️ voice note bhi chalega (Gemini key se)
/jarvis /friday /isha = kisse baat karni hai. /unpair = is account ko hatao.
Call / message / delete / post jaise kaam se pehle main ✅ poochunga."""
}
