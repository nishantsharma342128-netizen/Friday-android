package com.nishant.jarvis

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.os.StatFs
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.widget.LinearLayout
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Bot token encrypted on-device with an Android Keystore AES-GCM key (never in plain prefs, never logged, never sent anywhere but api.telegram.org). */
object TgVault {
    interface Codec { fun enc(plain: String): String; fun dec(blob: String): String }
    private const val ALIAS = "jarvis_telegram_v1"
    @Volatile var codec: Codec = object : Codec {
        private fun key(): SecretKey {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
            val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            g.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
            return g.generateKey()
        }
        override fun enc(plain: String): String { val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key())
            return Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(c.doFinal(plain.toByteArray()), Base64.NO_WRAP) }
        override fun dec(blob: String): String { val (iv, ct) = blob.split(":", limit = 2); val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP))); return String(c.doFinal(Base64.decode(ct, Base64.NO_WRAP))) }
    }
    val TOKEN_SHAPE = Regex("^\\d{6,12}:[A-Za-z0-9_\\-]{30,}$")
    fun looksLikeToken(t: String) = TOKEN_SHAPE.matches(t.trim())
    fun save(ctx: Context, token: String): Boolean = try { TgStore.sp(ctx).edit().putString("token_enc", codec.enc(token.trim())).apply(); true } catch (_: Throwable) { false }
    fun token(ctx: Context): String? = try { TgStore.sp(ctx).getString("token_enc", null)?.let { codec.dec(it) }?.takeIf { it.isNotBlank() } } catch (_: Throwable) { null }
    fun clear(ctx: Context) { TgStore.sp(ctx).edit().remove("token_enc").apply() }
    fun has(ctx: Context) = TgStore.sp(ctx).getString("token_enc", null) != null
}

object TgStore {
    fun sp(ctx: Context) = ctx.getSharedPreferences("jarvis_telegram", Context.MODE_PRIVATE)
    fun pairing(ctx: Context) = TgPairing.parse(sp(ctx).getString("pairing", null))
    fun savePairing(ctx: Context, s: TgPairing.State) { sp(ctx).edit().putString("pairing", TgPairing.json(s)).apply(); try { HomeBus.changed() } catch (_: Throwable) {} }
    /** Code shown in the app; renewed when stale. */
    fun code(ctx: Context, now: Long = System.currentTimeMillis()): String { val s = pairing(ctx); if (s.paired) return ""; if (TgPairing.codeValid(s, now)) return s.code; val f = TgPairing.fresh(s, now); savePairing(ctx, f); return f.code }
    fun renewCode(ctx: Context) { savePairing(ctx, TgPairing.fresh(pairing(ctx).copy(lockedUntil = 0), System.currentTimeMillis())) }
    fun unpair(ctx: Context) { savePairing(ctx, TgPairing.fresh(TgPairing.State(), System.currentTimeMillis())) }
    fun enabled(ctx: Context) = sp(ctx).getBoolean("enabled", false)
    fun setEnabled(ctx: Context, v: Boolean) { sp(ctx).edit().putBoolean("enabled", v).apply(); try { HomeBus.changed() } catch (_: Throwable) {} }
    fun offset(ctx: Context) = sp(ctx).getLong("offset", 0L)
    fun setOffset(ctx: Context, o: Long) { sp(ctx).edit().putLong("offset", o).apply() }
    fun botName(ctx: Context) = sp(ctx).getString("bot", "") ?: ""
    fun setBot(ctx: Context, n: String) { sp(ctx).edit().putString("bot", n).apply() }
    fun status(ctx: Context) = sp(ctx).getString("status", "") ?: ""
    fun setStatus(ctx: Context, s: String) { sp(ctx).edit().putString("status", s).putLong("status_at", System.currentTimeMillis()).apply(); try { HomeBus.changed() } catch (_: Throwable) {} }
    fun persona(ctx: Context) = sp(ctx).getString("persona", Persona.JARVIS) ?: Persona.JARVIS
    fun setPersona(ctx: Context, p: String) { sp(ctx).edit().putString("persona", p).apply() }
    fun doc(ctx: Context): String? = sp(ctx).getString("doc", null)?.takeIf { System.currentTimeMillis() - sp(ctx).getLong("doc_at", 0) < 60 * 60_000L }
    fun setDoc(ctx: Context, id: String?) { sp(ctx).edit().putString("doc", id).putLong("doc_at", System.currentTimeMillis()).apply() }
    fun wakeAlways(ctx: Context) = sp(ctx).getBoolean("wake_always", false)
    fun setWakeAlways(ctx: Context, v: Boolean) { sp(ctx).edit().putBoolean("wake_always", v).apply() }
    /** Secrets that must never appear in a Telegram reply. */
    /** (The Remote PIN is only kept as a salted hash — there is no plain PIN to leak; asks for it are refused by [TgSafety].) */
    fun secrets(ctx: Context): List<String> = listOfNotNull(Prefs.apiKey, TgVault.token(ctx))
}

/** Real HTTP for [TgClient] (HttpURLConnection, multipart for photos / documents). */
object TgNetHttp : TgHttp {
    private fun open(url: String, method: String, timeoutMs: Int) = (URL(url).openConnection() as HttpURLConnection).apply { requestMethod = method; connectTimeout = 15_000; readTimeout = timeoutMs; setRequestProperty("User-Agent", "Karen-Android/1.31") }
    private fun read(c: HttpURLConnection): String { val code = c.responseCode; val s = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        if (code !in 200..299) throw NetError(code, try { JSONObject(s).optString("description", "http $code") } catch (_: Exception) { "http $code" }); return s }
    override fun get(url: String, timeoutMs: Int): String { val c = open(url, "GET", timeoutMs); try { return read(c) } finally { c.disconnect() } }
    override fun postJson(url: String, body: JSONObject, timeoutMs: Int): String { val c = open(url, "POST", timeoutMs)
        try { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json; charset=utf-8"); c.outputStream.use { it.write(body.toString().toByteArray()) }; return read(c) } finally { c.disconnect() } }
    override fun postFile(url: String, fields: Map<String, String>, fileField: String, fileName: String, mime: String, bytes: ByteArray, timeoutMs: Int): String {
        val b = "----jarvis" + System.nanoTime(); val c = open(url, "POST", timeoutMs)
        try { c.doOutput = true; c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$b")
            c.outputStream.use { o -> fields.forEach { (k, v) -> o.write("--$b\r\nContent-Disposition: form-data; name=\"$k\"\r\n\r\n$v\r\n".toByteArray()) }
                o.write("--$b\r\nContent-Disposition: form-data; name=\"$fileField\"; filename=\"${fileName.replace("\"", "")}\"\r\nContent-Type: $mime\r\n\r\n".toByteArray()); o.write(bytes); o.write("\r\n--$b--\r\n".toByteArray()) }
            return read(c) } finally { c.disconnect() }
    }
    override fun getBytes(url: String, timeoutMs: Int): ByteArray { val c = open(url, "GET", timeoutMs); try { if (c.responseCode !in 200..299) throw NetError(c.responseCode, "download"); return c.inputStream.use { it.readBytes() } } finally { c.disconnect() } }
}

/** Foreground service: long-polls Telegram (getUpdates, 50 s), restarts itself (START_STICKY + boot). */
class TelegramBotService : Service() {
    companion object {
        const val NID = 7311; const val CH = "jarvis_telegram"
        @Volatile var running = false
        fun start(ctx: Context) { try { val i = Intent(ctx, TelegramBotService::class.java); if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i) } catch (e: Exception) { TgStore.setStatus(ctx, "❌ Start nahi hua: ${e.message?.take(60)}") } }
        fun stop(ctx: Context) { try { ctx.stopService(Intent(ctx, TelegramBotService::class.java)) } catch (_: Exception) {} }
        fun sync(ctx: Context) { if (TgStore.enabled(ctx) && TgVault.has(ctx)) start(ctx) else stop(ctx) }
    }
    @Volatile private var loop: Thread? = null
    private val work = Executors.newFixedThreadPool(2)
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() { super.onCreate(); Prefs.init(this); try { Assistant.init(this) } catch (_: Throwable) {} }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm?.createNotificationChannel(NotificationChannel(CH, "Karen Telegram bot", NotificationManager.IMPORTANCE_MIN))
        val pi = PendingIntent.getActivity(this, 7311, Intent(this, TelegramActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CH).setSmallIcon(R.drawable.ic_stat_jarvis).setContentTitle("Karen Telegram bot ON").setContentText("Telegram se baat kar sakte ho").setContentIntent(pi).setOngoing(true).build()
        try { if (Build.VERSION.SDK_INT >= 34) startForeground(NID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(NID, n) } catch (e: Exception) { TgStore.setStatus(this, "❌ ${e.message?.take(60)}"); stopSelf(); return START_NOT_STICKY }
        if (!TgStore.enabled(this) || !TgVault.has(this)) { stopSelf(); return START_NOT_STICKY }
        if (TgStore.wakeAlways(this) && wake == null) wake = (getSystemService(PowerManager::class.java))?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jarvis:telegram")?.apply { setReferenceCounted(false); acquire() }
        if (loop?.isAlive != true) loop = Thread({ poll() }, "telegram-poll").also { it.start() }
        running = true
        return START_STICKY
    }
    override fun onDestroy() { running = false; loop?.interrupt(); loop = null; try { wake?.release() } catch (_: Exception) {}; wake = null; work.shutdownNow(); super.onDestroy() }

    private fun poll() {
        var backoff = 2_000L; var webhookCleared = false
        while (!Thread.currentThread().isInterrupted && TgStore.enabled(this)) {
            val token = TgVault.token(this) ?: run { TgStore.setStatus(this, "❌ Token nahi mila, dobara paste karo"); stopSelf(); return }
            val client = TgClient(token, TgNetHttp)
            try {
                val ups = client.getUpdates(TgStore.offset(this), 50)
                TgStore.sp(this).edit().putLong("poll_at", System.currentTimeMillis()).apply()
                if (TgStore.status(this).startsWith("⚠️") || TgStore.status(this).isBlank()) TgStore.setStatus(this, "✅ Chal raha hai")
                backoff = 2_000L
                for (u in ups) { TgStore.setOffset(this, u.updateId + 1); work.execute { TgBrain.handle(this, client, u) } }
            } catch (e: InterruptedException) { return
            } catch (e: NetError) {
                when (e.code) {
                    401, 404 -> { TgStore.setStatus(this, "❌ Token galat/band (BotFather se naya token lo)"); TgStore.setEnabled(this, false); stopSelf(); return }
                    409 -> { if (!webhookCleared) { client.deleteWebhook(); webhookCleared = true }; TgStore.setStatus(this, "⚠️ Bot kahin aur bhi chal raha tha, rok diya") }
                    else -> TgStore.setStatus(this, "⚠️ Internet/Telegram issue, ${backoff / 1000}s mein dobara")
                }
                try { Thread.sleep(backoff) } catch (_: InterruptedException) { return }; backoff = (backoff * 2).coerceAtMost(60_000L)
            } catch (e: Exception) {
                TgStore.setStatus(this, "⚠️ Internet nahi, ${backoff / 1000}s mein dobara")
                try { Thread.sleep(backoff) } catch (_: InterruptedException) { return }; backoff = (backoff * 2).coerceAtMost(60_000L)
            }
        }
    }
}

/** Handles one Telegram update: pairing → callbacks → voice/doc/photo → text through the same tool layer as in-app chat. */
object TgBrain {
    data class Pending(val persona: String, val text: String, val at: Long)
    private val pending = ConcurrentHashMap<String, Pending>()
    private val lock = Any()
    @Volatile var now: () -> Long = { System.currentTimeMillis() }

    fun handle(ctx: Context, c: TgClient, u: TgUpdate) {
        val (v, st) = synchronized(lock) { TgPairing.check(TgStore.pairing(ctx), u, now()).also { TgStore.savePairing(ctx, it.second) } }
        when (v) {
            TgPairing.Verdict.IGNORE -> return
            TgPairing.Verdict.ASK_CODE -> { reply(ctx, c, u, "🔒 Ye ek private Karen bot hai. Owner ho to Karen app → ⚙️ → Telegram bot pe jo 6-digit code dikh raha hai, wahi yahan bhejo."); return }
            TgPairing.Verdict.WRONG_CODE -> { reply(ctx, c, u, "❌ Code galat. App mein abhi jo code dikh raha hai wahi bhejo."); return }
            TgPairing.Verdict.LOCKED -> { reply(ctx, c, u, "⏳ Bahut baar galat code. 10 minute baad, app mein naya code dekh ke bhejo."); return }
            TgPairing.Verdict.PAIRED_NOW -> { reply(ctx, c, u, "✅ Pair ho gaya, ${st.name.ifBlank { "Boss" }}! Ab sirf tum is bot se baat kar sakte ho.\n\n" + TgHelp.text("@" + TgStore.botName(ctx))); TgStore.setStatus(ctx, "✅ Paired: ${st.name}"); return }
            TgPairing.Verdict.ALLOW -> {}
        }
        try {
            when {
                u.isCallback -> callback(ctx, c, u)
                u.voiceFileId != null -> voice(ctx, c, u)
                u.docFileId != null -> document(ctx, c, u)
                u.photoFileId != null -> photo(ctx, c, u)
                u.text.isNotBlank() -> text(ctx, c, u, u.text)
            }
        } catch (e: Exception) { reply(ctx, c, u, "⚠️ Abhi nahi ho paya: ${e.message?.take(80) ?: "error"}") }
    }

    fun reply(ctx: Context, c: TgClient, u: TgUpdate, text: String, kb: JSONObject? = null) { try { c.sendMessage(u.chatId, TgSafety.redact(text, TgStore.secrets(ctx)), kb) } catch (_: Exception) {} }

    fun text(ctx: Context, c: TgClient, u: TgUpdate, text: String, confirmed: Boolean = false) {
        if (TgSafety.asksForSecret(text)) { reply(ctx, c, u, TgSafety.REFUSE); return }
        when (val r = TgRoute.parse(text, TgStore.persona(ctx))) {
            is TgRoute.R.Switch -> { TgStore.setPersona(ctx, r.persona); reply(ctx, c, u, when (r.persona) { Persona.FRIDAY -> "🎬 Karen here. Video, posts, captions — bolo."; Persona.EDITH -> "💻 Karen here. Kya banana hai? Code files bhej dungi."; else -> "🤖 Karen here, Boss. Bolo." }) }
            is TgRoute.R.Command -> command(ctx, c, u, r)
            is TgRoute.R.Ask -> ask(ctx, c, u, r.persona, r.text, confirmed)
        }
    }

    private fun command(ctx: Context, c: TgClient, u: TgUpdate, r: TgRoute.R.Command) {
        when (r.name) {
            "start", "help" -> reply(ctx, c, u, TgHelp.text("@" + TgStore.botName(ctx)))
            "status", "phone" -> reply(ctx, c, u, TgTools.phoneStatus(ctx))
            "queue", "posts" -> reply(ctx, c, u, "🗓️ " + try { PostScheduler.summary(ctx) } catch (e: Exception) { "Queue nahi khuli" })
            "autopilot" -> reply(ctx, c, u, TgTools.autopilot(ctx))
            "wallpaper" -> if (r.arg.isBlank()) reply(ctx, c, u, "🖼️ Bolo kya chahiye, jaise: /wallpaper neon Iron Man helmet") else TgTools.wallpaper(ctx, c, u, WallPrompt.build(r.arg))
            "live" -> reply(ctx, c, u, LiveWall.set(ctx, WallCmd.parse("live wallpaper " + r.arg).let { (it as? WallCmd.Cmd.Live)?.style?.ifBlank { "hud" } ?: "hud" }))
            "pdf" -> reply(ctx, c, u, "📄 PDF (ya .txt/.docx) yahan bhejo, phir uske baare mein kuch bhi poochho. Jawab page number ke saath.")
            "cancel" -> { TgStore.setDoc(ctx, null); pending.clear(); reply(ctx, c, u, "👍 Theek hai, PDF mode band, pending kaam cancel.") }
            "unpair" -> { TgStore.unpair(ctx); reply(ctx, c, u, "👋 Unpair ho gaya. Dobara jodne ke liye app wala naya code bhejo.") }
        }
    }

    private fun ask(ctx: Context, c: TgClient, u: TgUpdate, persona: String, text: String, confirmed: Boolean) {
        // v1.37: "screen par kya hai" from Telegram → read the phone's screen (a11y text / OCR / Gemini) and reply with the card
        // v1.38: the camera never opens from Telegram (privacy; Android blocks background camera) — say so honestly
        if (CameraVisionParser.parse(text) != null) { reply(ctx, c, u, CameraVision.TELEGRAM_REPLY); return }
        // v1.39: "Tamil mein baat karo" / Auto language; connector info ("kaunse apps connected hain", "kal ka schedule", "latest video")
        try { LangRuntime.telegram(text) }  catch (_: Throwable) { null }?.let { reply(ctx, c, u, it); return }
        try { ForgeHub.telegram(ctx, text) } catch (_: Throwable) { null }?.let { reply(ctx, c, u, it); return }   // v1.40 app builder
        try { ConnectHub.telegram(ctx, text) } catch (_: Throwable) { null }?.let { reply(ctx, c, u, it); return }
        ScreenReadParser.parse(text)?.let { sa -> c.typing(u.chatId); ScreenReader.remote(ctx, sa) { a -> reply(ctx, c, u, "👁️ " + a.card + (if (a.source == ScreenReadEngine.Source.GEMINI) "" else "\n\n" + a.spoken)) }; return }
        try { J1Remote.telegram(ctx, u.chatId, text, confirmed) } catch (_: Throwable) { null }?.let { reply(ctx, c, u, it); return }   // v1.46: full registry + Haan/Nahi
        val pipe = TgRoute.pipelineText(persona, text)
        val call = try { ToolRouter.early(pipe, ToolRouter.Ctx(persona = persona)) } catch (_: Exception) { null }
        val tool = call?.tool ?: try { ToolRouter.featureOf(CommandParser.parse(text)) } catch (_: Exception) { null }
        val risk = TgRisk.reason(text, tool)
        if (risk != null && !confirmed) {
            val k = (now() % 1_000_000_000L).toString(36) + (pending.size % 36).toString(36)
            pending[k] = Pending(persona, text, now()); pending.entries.removeIf { now() - it.value.at > 10 * 60_000L }
            reply(ctx, c, u, "⚠️ Ye kaam phone pe asli action karega ($risk):\n\"${text.take(200)}\"\n\nKarun?", TgText.keyboard(listOf(listOf("✅ Haan, karo" to "ok:$k", "❌ Nahi" to "no:$k"))))
            return
        }
        c.typing(u.chatId)
        // PDF mode: questions go to the PDF he sent here (until /cancel or 1 hour)
        val doc = TgStore.doc(ctx)
        if (doc != null && (call == null || call.tool == "pdf_chat" || call.tool == "chat")) { TgTools.docAnswer(ctx, c, u, doc, text); return }
        when (call?.tool) {
            "cricket_score" -> { val r = CricketLive.fetch(call.arg("query").ifBlank { text }, ToolExec::get); reply(ctx, c, u, r.text) }
            "news" -> { val r = NewsLive.fetch(call.arg("topic").ifBlank { null }, Prefs.replyStyle == "hindi", ToolExec::get); reply(ctx, c, u, r.text) }
            "link_summary", "link_points", "link_caption", "link_script" -> TgTools.link(ctx, c, u, call)
            "code_studio", "edith_code" -> TgTools.code(ctx, c, u, text)
            "wallpaper" -> if (call.arg("ready").isNotBlank()) TgTools.ready(ctx, c, u, call.arg("ready"), ReadyTarget.parse(call.arg("target"))) else TgTools.wallpaper(ctx, c, u, WallPrompt.build(text))
            "wallpaper_undo" -> reply(ctx, c, u, WallApply.previous(ctx).second)
            "live_wallpaper", "wallpaper_3d" -> TgTools.liveOr3d(ctx, c, u, text)
            "post_queue" -> reply(ctx, c, u, "🗓️ " + PostScheduler.summary(ctx))
            "autopilot" -> if (call.arg("url").isBlank()) reply(ctx, c, u, TgTools.autopilot(ctx)) else TgTools.capture(ctx, c, u, pipe)
            "pdf_chat" -> reply(ctx, c, u, "📄 PDF yahan Telegram pe bhejo (document ki tarah), phir sawaal poochho — page number ke saath jawab dunga.")
            "telegram" -> reply(ctx, c, u, "🤖 Yahi to hoon! " + TgHelp.text("@" + TgStore.botName(ctx)))
            else -> if (Regex("\\b(?:battery|storage|phone (?:status|ka haal|kaisa))\\b").containsMatchIn(text.lowercase())) reply(ctx, c, u, TgTools.phoneStatus(ctx)) else TgTools.capture(ctx, c, u, pipe)
        }
    }

    private fun callback(ctx: Context, c: TgClient, u: TgUpdate) {
        val d = u.callbackData ?: return
        c.answerCallback(u.callbackId ?: "")
        when {
            d.startsWith("ok:") -> { val p = pending.remove(d.removePrefix("ok:")); c.removeKeyboard(u.chatId, u.messageId)
                if (p == null) reply(ctx, c, u, "⌛ Ye request purani ho gayi, dobara bolo.") else { reply(ctx, c, u, "👍 Kar raha hoon…"); ask(ctx, c, u, p.persona, p.text, confirmed = true) } }
            d.startsWith("no:") -> { pending.remove(d.removePrefix("no:")); c.removeKeyboard(u.chatId, u.messageId); reply(ctx, c, u, "👌 Nahi kiya.") }
            d.startsWith("wp:") -> { val parts = d.split(":"); val f = File(WallStore.dir(ctx), parts.getOrElse(1) { "" }.replace(Regex("[^A-Za-z0-9_]"), "") + ".jpg")
                val t = parts.getOrElse(2) { "3" }.toIntOrNull() ?: WallTarget.BOTH
                if (!f.isFile) reply(ctx, c, u, "Ye preview ab phone pe nahi hai, dobara banwao.") else reply(ctx, c, u, WallApply.apply(ctx, f, t, "telegram").second) }
            d.startsWith("wp3d:") -> { val f = File(WallStore.dir(ctx), d.removePrefix("wp3d:").replace(Regex("[^A-Za-z0-9_]"), "") + ".jpg")
                reply(ctx, c, u, if (f.isFile) LiveWall.parallax(ctx, f) + if (!LiveWall.isActive(ctx, "parallax")) "\n(Phone pe ek baar \"Set wallpaper\" dabana hoga.)" else "" else "Preview nahi mila.") }
        }
    }

    private fun voice(ctx: Context, c: TgClient, u: TgUpdate) {
        if (Prefs.apiKey.isBlank()) { reply(ctx, c, u, TgVoice.NEED_KEY); return }
        if (u.voiceSeconds > 120) { reply(ctx, c, u, "🎙️ 2 minute se chhota voice note bhejo."); return }
        c.typing(u.chatId)
        val bytes = c.download(u.voiceFileId!!)
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        var heard = ""
        for (m in (listOf(Prefs.model) + Prefs.FALLBACK_MODELS).distinct()) {
            try { heard = TgVoice.parse(Net.postJson("https://generativelanguage.googleapis.com/v1beta/models/$m:generateContent", TgVoice.body(b64, u.voiceMime), mapOf("x-goog-api-key" to Prefs.apiKey), 60_000)); if (heard.isNotBlank()) break } catch (_: Exception) {}
        }
        if (heard.isBlank()) { reply(ctx, c, u, "🎙️ Voice samajh nahi aaya (ya Gemini quota khatam). Text mein likh do."); return }
        reply(ctx, c, u, "🎙️ Tune kaha: \"$heard\"")
        text(ctx, c, u, heard)
    }

    private fun document(ctx: Context, c: TgClient, u: TgUpdate) {
        val kind = DocImport.kindOf(u.docName, u.docMime)
        if (kind !in setOf("pdf", "txt", "md", "docx", "html")) { reply(ctx, c, u, "📎 Ye file type abhi nahi padh sakta. PDF, .txt, .md, .docx ya .html bhejo."); return }
        if (u.docSize > 20L * 1024 * 1024) { reply(ctx, c, u, "📎 Telegram bot 20 MB tak ki file hi le sakta hai."); return }
        reply(ctx, c, u, "📄 \"${u.docName}\" padh raha hoon…"); c.typing(u.chatId)
        val f = File(ctx.cacheDir, "tg_" + u.docName.replace(Regex("[^A-Za-z0-9._-]"), "_")); f.writeBytes(c.download(u.docFileId!!))
        val m = DocImport.importFile(ctx, f, u.docName, kind, "telegram") { }
        TgStore.setDoc(ctx, m.id); DocStore.setLast(ctx, m.id)
        reply(ctx, c, u, "✅ ${m.title}: ${m.pages} page padh liye. Ab kuch bhi poochho (jaise \"summary do\", \"article 21 kya kehta hai\"). /cancel = PDF mode band." + if (Prefs.apiKey.isBlank()) "\n(Gemini key nahi hai, isliye main sahi page ke hisse dikhaunga.)" else "")
        if (u.text.isNotBlank()) TgTools.docAnswer(ctx, c, u, m.id, u.text)
    }

    private fun photo(ctx: Context, c: TgClient, u: TgUpdate) {
        val t = u.text.lowercase()
        if (WallCmd.isWall(t)) {
            val f = File(WallStore.dir(ctx), "prev_tg_${now()}.jpg"); val bytes = c.download(u.photoFileId!!); val (w, h) = WallGen.size(ctx)
            val b = WallImg.finish(android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size), w, h, false)
            if (b == null) { reply(ctx, c, u, "Photo khul nahi rahi."); return }
            f.outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, it) }
            reply(ctx, c, u, "🖼️ Is photo ko kahan lagaun?", TgTools.wallKeyboard(f.nameWithoutExtension))
        } else reply(ctx, c, u, "🖼️ Photo mili. Caption mein \"wallpaper laga\" likhoge to ise wallpaper bana dunga.")
    }
}

/** Telegram versions of the app's tools: same engines, answers come back as text / photos / files. */
object TgTools {
    fun phoneStatus(ctx: Context): String {
        val bm = ctx.getSystemService(BatteryManager::class.java)
        val pct = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1; val charging = bm?.isCharging == true
        val st = try { StatFs(android.os.Environment.getDataDirectory().absolutePath) } catch (_: Throwable) { null }
        val free = st?.availableBytes ?: 0L; val total = st?.totalBytes ?: 0L
        val am = ctx.getSystemService(android.app.ActivityManager::class.java); val mi = android.app.ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
        fun gb(b: Long) = String.format(java.util.Locale.ENGLISH, "%.1f GB", b / 1e9)
        return "📱 Phone status\n🔋 Battery: ${if (pct >= 0) "$pct%" else "?"}${if (charging) " ⚡ charging" else ""}\n💾 Storage: ${gb(free)} khaali / ${gb(total)}\n🧠 RAM free: ${gb(mi.availMem)} / ${gb(mi.totalMem)}\n" +
            "🎙️ \"Karen\" wake word: ${if (Prefs.serviceWanted) "ON" else "OFF"}\n🖼️ Live wallpaper: ${if (LiveWall.isActive(ctx)) WallLive.label(WallStore.liveMode(ctx)) else "nahi"}\n🤖 Telegram bot: chal raha hai"
    }
    fun autopilot(ctx: Context): String = try {
        val c = AutoPilot.config(ctx); val last = AutoPilot.days(ctx).lastOrNull()
        if (c.folderId.isBlank()) "🤖 Auto-Pilot set nahi hai. Bolo: <Drive folder link> isme se roz 6 baje post kar"
        else "🤖 Karen Auto-Pilot: ${if (c.enabled) "ON" else "OFF"} · roz ${c.timeLabel} · ${c.platforms.joinToString(" + ") { PostPlatform.label(it) }}${if (c.approve) " · pehle tujhe dikhayegi" else ""}\n" +
            (AutoPilot.nextAt(ctx).takeIf { it > 0 }?.let { "Agla run: " + java.text.SimpleDateFormat("d MMM, h:mm a", java.util.Locale.ENGLISH).format(java.util.Date(it)) + "\n" } ?: "") +
            "Ho chuki: ${AutoPilot.done(ctx).size} videos" + (last?.let { "\nPichla (${it.day}): ${if (it.ok) "✅" else "❌"} ${it.text.take(150)}" } ?: "")
    } catch (e: Exception) { "Auto-Pilot status nahi mila." }

    fun link(ctx: Context, c: TgClient, u: TgUpdate, call: ToolRouter.Call) {
        val m = LinkTools.fetch(call.arg("url"), ToolExec::get)
        if (!m.ok) { TgBrain.reply(ctx, c, u, "🔗 ❌ ${m.label}. Andaza nahi lagaunga."); return }
        if (Prefs.apiKey.isBlank()) { TgBrain.reply(ctx, c, u, LinkTools.header(m) + "\n\n" + m.body.take(1500) + "\n\n(Summary ke liye app mein Gemini key daalo.)"); return }
        val t = try { Gemini.chat(LinkTools.prompt(call.tool, m, call.arg("instruction")), "", emptyList(), false, BrainEngine.meter).text.trim() } catch (e: NetError) { GeminiErr.hinglish(e, BrainEngine.meter.resetIst()) }
        TgBrain.reply(ctx, c, u, LinkTools.header(m) + "\n\n" + t)
    }

    fun docAnswer(ctx: Context, c: TgClient, u: TgUpdate, id: String, q: String) {
        val m = DocStore.meta(ctx, id) ?: run { TgStore.setDoc(ctx, null); TgBrain.reply(ctx, c, u, "PDF nahi mili, dobara bhejo."); return }
        val chunks = DocStore.chunks(ctx, id)
        val r = DocEngine.answer(m, chunks, Bm25(chunks), DocStore.vecs(ctx, id), q, Prefs.apiKey.isNotBlank())
        TgBrain.reply(ctx, c, u, "📄 " + r.text + if (r.pages.isNotEmpty()) "\n\n📑 Pages: " + r.pages.take(6).joinToString(", ") else "")
    }

    fun code(ctx: Context, c: TgClient, u: TgUpdate, text: String) {
        val t = HomeText.norm(text)
        val kind = CodeLang.detect(t) ?: if (Regex("\\b(?:website|web site|html|landing page|portfolio|webpage)\\b").containsMatchIn(t)) "html" else "python"
        val now = System.currentTimeMillis()
        val p = CodeTemplates.newProject(kind, text.take(36).ifBlank { "Karen project" }, now)
        if (Prefs.apiKey.isBlank()) {
            CodeStore.save(ctx, p); c.sendDocument(u.chatId, CodeFiles.zip(p), p.name.replace(Regex("[^A-Za-z0-9]+"), "_").take(30) + ".zip", "application/zip", "💻 ${p.lang.label} template (Gemini key nahi hai, isliye Karen ne custom code nahi likha).")
            return
        }
        TgBrain.reply(ctx, c, u, "💻 Karen ${p.lang.label} mein likh rahi hai…"); c.typing(u.chatId, "upload_document")
        val res = try { val r = CodeGen.parse(com.nishant.jarvis.os.KarenAi.raw("telegramandroid", CodeGen.system(p.lang), CodeGen.user(p, text, null), Gemini.CODE_MODELS, maxTokens = 16000, temperature = 0.3)); CodeGen.apply(p, r, now) to r.summary } catch (e: NetError) { null to GeminiErr.hinglish(e, BrainEngine.meter.resetIst()) }
        val np = res.first ?: run { TgBrain.reply(ctx, c, u, "❌ " + res.second); return }
        CodeStore.save(ctx, np)
        val main = np.files[np.lang.main]
        if (main != null && main.length < 3000) TgBrain.reply(ctx, c, u, "📄 ${np.lang.main}\n\n$main")
        c.sendDocument(u.chatId, CodeFiles.zip(np), np.name.replace(Regex("[^A-Za-z0-9]+"), "_").take(30) + ".zip", "application/zip", "✅ ${res.second.take(300)}\n📁 ${np.files.size} files · app ke Code Studio mein bhi hai (Run/Publish wahan).")
    }

    fun wallKeyboard(id: String) = TgText.keyboard(listOf(listOf("🏠 Home" to "wp:$id:1", "🔒 Lock" to "wp:$id:2", "📱 Dono" to "wp:$id:3"), listOf("🪟 3D depth bana ke lagao" to "wp3d:$id")))

    fun wallpaper(ctx: Context, c: TgClient, u: TgUpdate, spec: WallSpec) {
        TgBrain.reply(ctx, c, u, "🎨 \"${(if (spec.surprise) "surprise" else spec.subject).take(60)}\" — 2-3 unique wallpaper bana raha hoon (15–40 sec)…"); c.typing(u.chatId, "upload_photo")
        val done = java.util.concurrent.CountDownLatch(1)
        WallGen.previews(ctx, spec, 3, onPreview = { pv -> try { c.sendPhoto(u.chatId, scaled(pv.file), "Option (${pv.source})", wallKeyboard(pv.id)) } catch (_: Exception) {} },
            onDone = { list, note -> TgBrain.reply(ctx, c, u, if (list.isEmpty()) "❌ Wallpaper nahi bana." else "👆 $note Button dabao, phone pe lag jayega."); done.countDown() })
        done.await(170, java.util.concurrent.TimeUnit.SECONDS)
    }
    /** v1.35: READY gallery wallpaper from Telegram ("anime wallpaper laga do") → applied on the phone + the picture sent back. */
    fun ready(ctx: Context, c: TgClient, u: TgUpdate, category: String, target: Int?) {
        val cat = ReadyCats.of(category)?.id ?: ReadyCats.fromWords(category)?.id ?: ReadyCats.TRENDING
        val r = ReadyApply.applyNow(ctx, cat, target)
        val f = r.third
        if (f != null) try { c.sendPhoto(u.chatId, scaled(f), r.second.take(900)) ; return } catch (_: Exception) {}
        TgBrain.reply(ctx, c, u, r.second)
    }
    private fun scaled(f: File): ByteArray { val b = WallImg.load(f, 720) ?: return f.readBytes(); return ByteArrayOutputStream().also { b.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray() }

    fun liveOr3d(ctx: Context, c: TgClient, u: TgUpdate, text: String) {
        val msg = when (val w = WallCmd.parse(text)) {
            is WallCmd.Cmd.Live -> when (w.style) { "", "video" -> LiveWall.set(ctx, "hud") + "\n(Apni video ke liye app → Wallpaper → \"Apni video chuno\".)"
                "friday" -> LiveWall.fridayVideo(ctx)?.let { LiveWall.useVideo(ctx, it) } ?: "Karen ki koi edit video nahi mili."; else -> LiveWall.set(ctx, w.style) }
            is WallCmd.Cmd.ThreeD -> when { w.style == "ready" -> "🪟 Ready 3D wallpapers (4K wale bhi) app mein: Wallpaper → 🪟 3D tab. Tap karke Home / Lock / Dono."
                w.style == "reactor" || w.style == "planet" -> LiveWall.set(ctx, w.style)
                w.spec != null -> { wallpaper(ctx, c, u, w.spec); "Upar wale option pe \"🪟 3D depth\" dabao." }
                else -> WallStore.lastImage(ctx)?.let { LiveWall.parallax(ctx, it) } ?: LiveWall.set(ctx, "reactor") }
            else -> "Bolo: live wallpaper laga / 3D wallpaper laga"
        }
        val mode = WallStore.liveMode(ctx)
        TgBrain.reply(ctx, c, u, msg + if (!LiveWall.isActive(ctx, mode)) "\n📱 Android ka rule: live wallpaper pehli baar phone pe khud \"Set wallpaper\" dabake lagta hai. Preview na dikhe to app → Wallpaper → Live se ek baar set karo; uske baad Telegram se style turant badlega." else "")
    }

    /** Everything else: the same chat pipeline as the app (tool layer → registry → router → Gemini with tools); his reply is collected from the chat log. */
    fun capture(ctx: Context, c: TgClient, u: TgUpdate, pipe: String) {
        val got = StringBuilder(); var lastAt = 0L
        val l: (LogEntry) -> Unit = { e -> if (e.who != "YOU" && !e.text.startsWith("🔀")) synchronized(got) { if (got.isNotEmpty()) got.append("\n\n"); got.append(e.text); lastAt = System.currentTimeMillis() } }
        synchronized(TgTools) {
            val wasQuiet = Assistant.quiet
            Assistant.post { Assistant.quiet = true; Assistant.onLog(l) }
            Assistant.handleText(pipe, false, source = ActionSource.TELEGRAM)
            val t0 = System.currentTimeMillis()
            while (System.currentTimeMillis() - t0 < 60_000) {
                Thread.sleep(300)
                val quietFor = System.currentTimeMillis() - lastAt
                if (lastAt > 0 && quietFor > 3_500) break
                if (System.currentTimeMillis() - t0 > 6_000 && lastAt == 0L && Assistant.state != JState.THINKING) { Thread.sleep(1500); if (lastAt == 0L) break }
            }
            Assistant.post { Assistant.offLog(l); Assistant.quiet = wasQuiet }
        }
        val out = synchronized(got) { got.toString() }
        TgBrain.reply(ctx, c, u, out.ifBlank { "✅ Phone pe kar diya (screen pe dikh raha hoga)." })
    }
}

/** Setup screen: BotFather steps, token (encrypted), Test (getMe), pairing code, start/stop, battery guidance. */
class TelegramActivity : Activity() {
    private lateinit var body: LinearLayout
    private var msg = ""
    private val onBus: () -> Unit = { if (!isFinishing) render() }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); Prefs.init(this)
        val (root, c, _) = UiKit.screen(this); setContentView(root); try { Perms.applyInsets(root) } catch (_: Throwable) {}
        body = c; render()
        if (intent?.getBooleanExtra("testToken", false) == true) saveTest("")   // v1.53: saved from AI Brain → test here
    }
    override fun onResume() { super.onResume(); HomeBus.on(onBus); render() }
    override fun onPause() { super.onPause(); HomeBus.off(onBus) }

    fun render() {
        val c = body; c.removeAllViews()
        c.addView(UiKit.appBar(this, "🤖 Karen Telegram bot", { finish() }))
        c.addView(UiKit.helper(this, "Telegram pe Karen se seedha chat. Free, koi server nahi — bot tere phone pe isi app ke andar chalta hai. Sirf tera Telegram account chalega."))
        val has = TgVault.has(this); val st = TgStore.pairing(this)
        c.addView(UiKit.section(this, "Setup (2 minute)"))
        c.addView(UiKit.text(this, "1️⃣ Telegram mein @BotFather kholo\n2️⃣ /newbot bhejo → naam do (jaise \"Nishant Karen\") → username jo \"bot\" pe khatam ho (jaise nishant_karen_bot)\n3️⃣ BotFather ek token dega (123456789:ABC…) — copy karo\n4️⃣ Neeche paste karo → \"Save + Test\"", 15f, UiKit.TEXT))
        c.addView(UiKit.secondary(this, "📲 @BotFather kholo") { try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/BotFather"))) } catch (_: Exception) { msg = "Telegram app install karo."; render() } }.apply { layoutParams = UiKit.lp(this@TelegramActivity, 8) })
        // v1.53: the token box moved to 🧠 AI Brain (all keys in one place); this screen tests it
        c.addView(UiKit.text(this, if (has) "🔑 Token saved 🔒" else "🔑 Token abhi nahi daala", 15f, if (has) UiKit.OK else UiKit.TEXT, bold = true))
        c.addView(KeyHome.link(this, "telegram", if (has) "Token badlo" else "Token daalo"))
        if (has) c.addView(UiKit.primary(this, "🧪 Test") { saveTest("") }.apply { layoutParams = UiKit.lp(this@TelegramActivity, 8) })
        if (msg.isNotBlank()) c.addView(UiKit.text(this, msg, 14f, if (msg.startsWith("✅")) UiKit.OK else UiKit.ACCENT, bold = true))
        val bot = TgStore.botName(this)
        if (has) {
            c.addView(UiKit.section(this, "Bot"))
            c.addView(UiKit.toggleRow(this, "🟢", "Bot chalu", if (bot.isNotBlank()) "@$bot · ${TgStore.status(this).ifBlank { "—" }}" else TgStore.status(this), TgStore.enabled(this)) { on ->
                TgStore.setEnabled(this, on); if (on) TelegramBotService.start(this) else TelegramBotService.stop(this); render() })
            c.addView(UiKit.section(this, "Pairing"))
            if (st.paired) {
                c.addView(UiKit.text(this, "✅ Paired: ${st.name.ifBlank { "tumhara account" }}\nBaaki sab log ignore honge.", 16f, UiKit.OK, bold = true))
                c.addView(UiKit.ghost(this, "Unpair (account hatao)") { TgStore.unpair(this); render() })
            } else {
                val code = TgStore.code(this)
                c.addView(UiKit.helper(this, "Apne bot ko Telegram pe ye code bhejo (15 min valid). Pehla sahi code bhejne wala account hi jud jayega:"))
                c.addView(UiKit.text(this, code.chunked(3).joinToString(" "), 40f, UiKit.ACCENT, black = true).apply { contentDescription = "pairing code" })
                c.addView(UiKit.ghost(this, "🔄 Naya code") { TgStore.renewCode(this); render() })
                if (bot.isNotBlank()) c.addView(UiKit.secondary(this, "💬 @$bot kholo") { try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/$bot"))) } catch (_: Exception) {} })
            }
            c.addView(UiKit.section(this, "Battery (zaroori)"))
            c.addView(UiKit.helper(this, "Android band na kare isliye: \"Battery restriction hatao\" → Allow. Samsung: Settings → Apps → Karen → Battery → Unrestricted. Phone restart pe bot khud chalu hota hai."))
            c.addView(UiKit.secondary(this, "🔋 Battery restriction hatao") { try { startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))) } catch (_: Exception) {
                try { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } catch (_: Exception) {} } })
            c.addView(UiKit.toggleRow(this, "⚡", "Hamesha jaga rakho", "Screen band hone pe bhi turant jawab (thodi zyada battery). OFF = kabhi kabhi jawab der se.", TgStore.wakeAlways(this)) { TgStore.setWakeAlways(this, it); if (TgStore.enabled(this)) { TelegramBotService.stop(this); TelegramBotService.start(this) } })
        }
        c.addView(UiKit.section(this, "Kya kar sakta hai"))
        c.addView(UiKit.text(this, TgHelp.text(if (bot.isNotBlank()) "@$bot" else "tumhara bot"), 14f, UiKit.DIM))
        c.addView(UiKit.helper(this, "Sach: phone ON + internet ho tabhi jawab aata hai. Android service band kare to khud dobara chalu hoti hai. Token sirf is phone mein encrypted rehta hai."))
    }

    private fun saveTest(input: String) {
        if (input.isNotBlank() && !TgVault.looksLikeToken(input)) { msg = "⚠️ Ye token jaisa nahi lag raha (123456789:ABC… jaisa hota hai). Poora copy karo."; render(); return }
        if (input.isNotBlank() && !TgVault.save(this, input)) { msg = "❌ Token save nahi hua (phone ka secure storage)."; render(); return }
        val token = TgVault.token(this) ?: run { msg = "Pehle token paste karo."; render(); return }
        msg = "Test kar raha hoon…"; render()
        Thread {
            val r = try { val me = TgClient(token, TgNetHttp).getMe(); TgStore.setBot(this, me.username); TgStore.setEnabled(this, true); TelegramBotService.start(this); "✅ @${me.username} jud gaya! Ab neeche wala code apne bot ko bhejo." }
                catch (e: NetError) { if (e.code == 401 || e.code == 404) "❌ Token galat hai. BotFather se dobara copy karo." else "⚠️ Telegram se baat nahi hui (${e.code}). Internet check karo." }
                catch (e: Exception) { "⚠️ Internet nahi mila." }
            runOnUiThread { msg = r; render() }
        }.start()
    }
}
