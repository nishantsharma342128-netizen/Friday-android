package com.nishant.jarvis

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.text.InputType
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** v1.41: provider keys encrypted with an Android Keystore AES-GCM key (never in plain prefs, never logged, excluded from backup / device transfer). Gemini keeps its old key path. */
object AiKeys {
    interface Codec { fun enc(plain: String): String; fun dec(blob: String): String }
    private const val ALIAS = "jarvis_ai_keys_v1"
    const val PREFS = "jarvis_ai_keys"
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
    private fun sp(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun get(ctx: Context, id: String): String =
        if (id == "gemini") Prefs.apiKey else try { sp(ctx).getString("k_$id", null)?.let { codec.dec(it) }.orEmpty() } catch (_: Throwable) { "" }
    fun set(ctx: Context, id: String, key: String?): Boolean {
        val k = key?.trim().orEmpty()
        if (id == "gemini") { Prefs.apiKey = k; return true }
        return try { sp(ctx).edit().apply { if (k.isEmpty()) remove("k_$id") else putString("k_$id", codec.enc(k)) }.apply(); true } catch (_: Throwable) { false }
    }
    fun has(ctx: Context, id: String): Boolean = if (id == "gemini") Prefs.apiKey.isNotBlank() else sp(ctx).getString("k_$id", null) != null
    fun all(ctx: Context): List<String> = FreeAi.ALL.map { get(ctx, it.id) }.filter { it.isNotBlank() }
}

/** Non-secret AI Brain settings: on/off, model pick, custom endpoint, role order, cached model lists, last test, usage. */
object AiBrainStore {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("jarvis_ai_brain", Context.MODE_PRIVATE)
    fun enabled(ctx: Context, id: String) = sp(ctx).getBoolean("on_$id", true)
    fun setEnabled(ctx: Context, id: String, on: Boolean) = sp(ctx).edit().putBoolean("on_$id", on).apply()
    fun model(ctx: Context, id: String): String = sp(ctx).getString("model_$id", "auto") ?: "auto"
    fun setModel(ctx: Context, id: String, m: String) = sp(ctx).edit().putString("model_$id", m).apply()
    fun customBase(ctx: Context) = sp(ctx).getString("custom_base", "") ?: ""
    fun customName(ctx: Context) = sp(ctx).getString("custom_name", "") ?: ""
    fun setCustom(ctx: Context, base: String, name: String) = sp(ctx).edit().putString("custom_base", base.trim().trimEnd('/')).putString("custom_name", name.trim()).apply()
    fun order(ctx: Context, r: FreeAi.Role): List<String> = FreeAi.order(r, sp(ctx).getString("order_${r.name}", null)?.split(',')?.filter { it.isNotBlank() })
    fun setOrder(ctx: Context, r: FreeAi.Role, o: List<String>) = sp(ctx).edit().putString("order_${r.name}", o.joinToString(",")).apply()
    fun resetOrders(ctx: Context) = sp(ctx).edit().apply { FreeAi.Role.values().forEach { remove("order_${it.name}") } }.apply()
    fun models(ctx: Context, id: String): List<String> = try { JSONArray(sp(ctx).getString("models_$id", "[]")).let { a -> (0 until a.length()).map { a.getString(it) } } } catch (_: Exception) { emptyList() }
    fun modelsAt(ctx: Context, id: String) = sp(ctx).getLong("models_at_$id", 0L)
    fun setModels(ctx: Context, id: String, list: List<String>) = sp(ctx).edit().putString("models_$id", JSONArray(list).toString()).putLong("models_at_$id", System.currentTimeMillis()).apply()
    /** "ok|<ms>|<model>" or "<OUTCOME>|<time>|<model>". */
    fun lastTest(ctx: Context, id: String): String = sp(ctx).getString("test_$id", "") ?: ""
    fun setLastTest(ctx: Context, id: String, v: String) = sp(ctx).edit().putString("test_$id", v).apply()
    fun usage(ctx: Context): FreeAi.Usage = FreeAi.Usage.parse(sp(ctx).getString("usage", null))
    fun saveUsage(ctx: Context, u: FreeAi.Usage) = sp(ctx).edit().putString("usage", u.toJson()).apply()
}

class AiUrlHttp : FreeAi.Http {
    override fun post(url: String, headers: Map<String, String>, body: String, timeoutMs: Int): FreeAi.Resp = go("POST", url, headers, body, timeoutMs)
    override fun get(url: String, headers: Map<String, String>, timeoutMs: Int): FreeAi.Resp = go("GET", url, headers, null, timeoutMs)
    private fun go(m: String, url: String, headers: Map<String, String>, body: String?, timeoutMs: Int): FreeAi.Resp {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.requestMethod = m; c.connectTimeout = 20_000; c.readTimeout = timeoutMs
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            if (body != null) { c.doOutput = true; c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) } }
            val code = c.responseCode
            val txt = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            val hs = HashMap<String, String>(); c.headerFields?.forEach { (k, v) -> if (k != null && v != null && v.isNotEmpty()) hs[k.lowercase()] = v[0] }
            FreeAi.Resp(code, txt, hs)
        } catch (e: Exception) { FreeAi.Resp(0, e.javaClass.simpleName) } finally { c.disconnect() }
    }
}


/** The app's router: slots from his keys + picks, Gemini through v1.40's streaming path, usage persisted. */
object AiBrainRuntime {
    @Volatile var http: FreeAi.Http = AiUrlHttp()
    /** Tests: point providers at mock servers. */
    @Volatile var baseOverride: Map<String, String> = emptyMap()
    @Volatile private var rt: FreeAi.Router? = null
    @Volatile var cancelFlag: () -> Boolean = { false }

    fun router(ctx: Context): FreeAi.Router = rt ?: synchronized(this) {
        rt ?: FreeAi.Router(http, AiBrainStore.usage(ctx)).also { r ->
            if (baseOverride["gemini"] == null) r.geminiDirect = { system, user, _, progress ->
                EdithGen.callGemini(system, user, { pr -> progress("Gemini · ${pr.model}") }, { cancelFlag() }, "build") }
            rt = r
        }
    }
    fun reset() { rt = null }

    fun base(ctx: Context, p: FreeAi.Prov): String = baseOverride[p.id] ?: if (p.custom) AiBrainStore.customBase(ctx) else p.baseUrl
    fun slot(ctx: Context, p: FreeAi.Prov, role: FreeAi.Role): FreeAi.Slot? {
        if (p.keyless) return if (KeylessPref.on(ctx)) FreeAi.Slot(p, "", KeylessAi.MODEL, p.baseUrl, p.name) else null   // v1.43
        if (!AiBrainStore.enabled(ctx, p.id)) return null
        val key = AiKeys.get(ctx, p.id); if (key.isBlank()) return null
        val base = base(ctx, p); if (base.isBlank()) return null
        val model = FreeAi.pickModel(p, AiBrainStore.models(ctx, p.id), role, AiBrainStore.model(ctx, p.id)) ?: return null
        return FreeAi.Slot(p, key, model, base, if (p.custom) AiBrainStore.customName(ctx).ifBlank { "Custom" } else p.name)
    }
    fun slots(ctx: Context, role: FreeAi.Role, exclude: Set<String> = emptySet()): List<FreeAi.Slot> =
        AiBrainStore.order(ctx, role).filter { it !in exclude && it != FreeAi.KEYLESS.id }.mapNotNull { id -> FreeAi.prov(id)?.let { slot(ctx, it, role) } } +
            (if (FreeAi.KEYLESS.id in exclude) emptyList() else listOfNotNull(slot(ctx, FreeAi.KEYLESS, role)))   // v1.43: keyless always last
    fun any(ctx: Context): Boolean = FreeAi.ALL.any { slot(ctx, it, FreeAi.Role.CODE) != null } || slot(ctx, FreeAi.KEYLESS, FreeAi.Role.CODE) != null
    fun hasOthers(ctx: Context): Boolean = FreeAi.ALL.any { it.id != "gemini" && slot(ctx, it, FreeAi.Role.CODE) != null }

    /** Blocking. Throws FreeAi.AllFailed / EdithGen.Cancelled. */
    fun call(ctx: Context, role: FreeAi.Role, system: String, user: String, maxTok: Int = 8000, accept: ((String) -> Boolean)? = null,
             progress: (String) -> Unit = {}, cancelled: () -> Boolean = { false }, exclude: Set<String> = emptySet()): FreeAi.Answer {
        val r = router(ctx)
        cancelFlag = cancelled
        try { return r.call(slots(ctx, role, exclude), system, user, maxTok, accept, progress, cancelled) }
        finally { AiBrainStore.saveUsage(ctx, r.usage) }
    }

    /** Fetch a provider's live model list (OpenRouter's is public; others need the key). Cached. */
    fun refreshModels(ctx: Context, p: FreeAi.Prov): List<String> {
        val key = AiKeys.get(ctx, p.id)
        val base = base(ctx, p); if (base.isBlank()) return emptyList()
        if (key.isBlank() && p.id != "openrouter") return emptyList()
        val r = http.get(FreeAi.modelsUrl(p, base), if (key.isBlank()) emptyMap() else FreeAi.headersFor(p, key), 30_000)
        if (r.code !in 200..299) return emptyList()
        val list = FreeAi.parseModels(p, r.body)
        if (list.isNotEmpty()) AiBrainStore.setModels(ctx, p.id, list)
        return list
    }

    /** Test button: tiny call on that provider only → (ok, Hinglish line). Never shows the key. */
    fun test(ctx: Context, p: FreeAi.Prov): Pair<Boolean, String> {
        try { refreshModels(ctx, p) } catch (_: Throwable) {}
        val s = slot(ctx, p, FreeAi.Role.CODE) ?: return false to (if (AiKeys.get(ctx, p.id).isBlank()) "Pehle key daalo" else "URL / model set karo")
        router(ctx).clearBadKey(p.id)
        val t0 = System.currentTimeMillis()
        return try {
            val a = router(ctx).call(listOf(s), "Reply with exactly: OK", "Say OK", 64)
            val ms = System.currentTimeMillis() - t0
            AiBrainStore.setLastTest(ctx, p.id, "OK|$ms|${a.model}")
            true to "✅ Chal raha · ${a.by()} · ${ms / 100 / 10.0}s"
        } catch (e: FreeAi.AllFailed) {
            val o = e.attempts.lastOrNull()?.outcome ?: FreeAi.Outcome.SERVER
            AiBrainStore.setLastTest(ctx, p.id, "${o.name}|${System.currentTimeMillis()}|${s.model}")
            false to "❌ " + o.hi + (if (o == FreeAi.Outcome.BAD_KEY) " — key dobara copy karke paste karo" else if (o == FreeAi.Outcome.NO_MODEL) " — model badlo" else "")
        } catch (e: Exception) { false to "❌ ${FreeAi.redact(e.message ?: "error", AiKeys.all(ctx))}" }
        finally { AiBrainStore.saveUsage(ctx, router(ctx).usage) }
    }

    enum class Status(val chip: String) { NONE("⚪ Key nahi"), UNTESTED("🟡 Key hai · Test dabao"), READY("✅ Ready"), BAD("❌ Key galat"), LIMIT("⏳ Limit — kal tak"), WAIT("⏳ Thoda ruko"), OFF("⏸ Band"), TRIAL("🧪 Trial (card)") }
    fun status(ctx: Context, p: FreeAi.Prov): Status {
        if (!AiKeys.has(ctx, p.id)) return Status.NONE
        if (!AiBrainStore.enabled(ctx, p.id)) return Status.OFF
        val r = rt; val lt = AiBrainStore.lastTest(ctx, p.id).substringBefore('|')
        if ((r != null && p.id in r.badKey) || lt == "BAD_KEY") return Status.BAD
        if (r != null && r.cooling(p.id)) return if (((r.coolUntil[p.id] ?: 0L) - System.currentTimeMillis()) > 15 * 60_000L) Status.LIMIT else Status.WAIT
        return if (lt == "OK") Status.READY else Status.UNTESTED
    }
}

/** Settings → 🧠 AI Brain (also from EDITH App Builder): providers with key, Test, status, model, free-key steps; role order; today's usage. */
class AiBrainActivity : Activity() {
    companion object {
        /** Tests / sheet: SIMULATED statuses + usage (never real keys). */
        @Volatile var demo: Map<String, Pair<AiBrainRuntime.Status, String>>? = null
        @Volatile var demoModels: Map<String, String>? = null
    }
    lateinit var body: LinearLayout
    private lateinit var footer: LinearLayout
    val testMsg = HashMap<String, String>()
    var open: String? = null
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        AppCtx.ctx = applicationContext
        val (root, bd, ft) = UiKit.screen(this)
        body = bd; footer = ft
        setContentView(root)
        if (focusKey == "gemini") open = "gemini"
        render()
    }

    /** v1.43: optional keyless AI (Pollinations) — OFF by default, experimental, always the last fallback. */
    private var keylessTest: String? = null
    private fun keylessBox(): View {
        val box = UiKit.box(this, warn = true)
        box.tag = "keyless_box"
        box.addView(UiKit.text(this, "🌸 Bina key wala AI (experimental)", 16f, bold = true))
        box.addView(UiKit.text(this, "Koi key nahi. Free rule: ~30 sec mein 1 request, isliye bada app dheere banega. Sabse aakhri fallback (pehle tumhari key wale AI).", 13f, UiKit.DIM))
        box.addView(UiKit.text(this, KeylessAi.NOTE, 13f, UiKit.ACCENT))
        box.addView(UiKit.toggleRow(this, "🌸", "Bina key AI ON", "OFF = kabhi use nahi hoga", KeylessPref.on(this)) { KeylessPref.set(this, it); render() })
        keylessTest?.let { box.addView(UiKit.text(this, it, 13.5f, UiKit.TEXT)) }
        box.addView(UiKit.secondary(this, "🧪 Test (1 chhota sawal)") {
            keylessTest = "⏳ Test chal raha hai…"; render()
            Thread {
                val msg = try { KeylessPref.test() } catch (e: Exception) { "❌ " + (e.message ?: "fail") }
                runOnUiThread { keylessTest = msg; render() }
            }.start()
        })
        return box
    }

    fun render() {
        body.removeAllViews(); footer.removeAllViews()
        body.addView(UiKit.appBar(this, "🧠 AI Brain", { finish() }, if (demo != null) UiKit.chip(this, "SIMULATED", UiKit.ChipKind.WARN) else null))
        body.addView(UiKit.helper(this, "Friday ab sirf Gemini pe nahi chalti. Free AI ki apni key daalo — ek ki limit khatam to Friday khud agle pe shift. Keys sirf is phone pe, encrypted. Kisi ko bhejna mat."))
        GroqBrain.hint(this)?.let { body.addView(UiKit.text(this, it, 14.5f, UiKit.ACCENT, bold = true).apply { tag = "groq_hint" }, UiKit.lp(this, 8)) }   // v1.57
        body.addView(keylessBox(), UiKit.lp(this, 8))   // v1.43
        body.addView(UiKit.section(this, "Free AI providers"))
        for (p in FreeAi.ALL) body.addView(card(p), UiKit.lp(this, 8))
        body.addView(UiKit.section(this, "Kaunsa kaam kis AI se (pehla try, phir agla)"))
        body.addView(UiKit.helper(this, "Chip tap karo → wo us kaam mein sabse pehle. Sirf jinki key hai wahi chalte hain."))
        for (r in FreeAi.Role.values()) body.addView(roleRow(r), UiKit.lp(this, 6))
        body.addView(UiKit.ghost(this, "↺ Default order") { AiBrainStore.resetOrders(this); render() })
        body.addView(UiKit.helper(this, "GitHub Models band ho chuka hai (Jul 2026), isliye list mein nahi. Bada/mushkil app? Friday App Builder mein \"📨 Tab se banwao\"."))
        // v1.53: every other key (Pixabay, HF, Telegram, Kaggle) lives here too — one place for all keys
        val kb = KeyHome.box(this, focusKey) { render() }
        body.addView(kb, UiKit.lp(this, 8))
        if (focusKey != null && focusKey != "gemini" && !scrolled) { scrolled = true; kb.post { (body.parent as? android.widget.ScrollView)?.smoothScrollTo(0, kb.top); kb.findViewWithTag<View>("key_field_$focusKey")?.requestFocus() } }
    }
    /** v1.53: KeyHome.open(…, focus) — "gemini" opens the Gemini card, other ids scroll to that key box. */
    private val focusKey: String? get() = intent?.getStringExtra("focus")
    private var scrolled = false

    private fun card(p: FreeAi.Prov): View {
        val d = demo?.get(p.id)
        val st = d?.first ?: AiBrainRuntime.status(this, p)
        val box = UiKit.box(this, ok = st == AiBrainRuntime.Status.READY)
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(UiKit.text(this, "${p.emoji} ${if (p.custom) AiBrainStore.customName(this).ifBlank { p.name } else p.name}", 17f, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(UiKit.chip(this, st.chip, when (st) { AiBrainRuntime.Status.READY -> UiKit.ChipKind.OK; AiBrainRuntime.Status.NONE, AiBrainRuntime.Status.OFF -> UiKit.ChipKind.NORMAL; else -> UiKit.ChipKind.WARN }))
        box.addView(head)
        box.addView(UiKit.text(this, (if (p.trial) "🧪 " else "✅ ") + p.free, 13.5f, if (p.trial) 0xFFFFB74D.toInt() else UiKit.DIM))
        val use = if (d != null) d.second else AiBrainStore.usage(this).of(p.id, System.currentTimeMillis()).let { u -> if (u.calls == 0) "" else "Aaj: ${u.calls} call · ${u.ok} ok · ${u.limit} limit · ${u.fail} fail" }
        val model = demoModels?.get(p.id) ?: AiBrainStore.model(this, p.id).let { m -> if (m == "auto") "Auto" + (FreeAi.pickModel(p, AiBrainStore.models(this, p.id), FreeAi.Role.CODE, null)?.takeIf { it != "auto" }?.let { " ($it)" } ?: " (best free)") else m }
        if (AiKeys.has(this, p.id) || d != null) box.addView(UiKit.text(this, "Model: $model" + (if (use.isNotBlank()) "\n$use" else ""), 13.5f, UiKit.TEXT))
        testMsg[p.id]?.let { box.addView(UiKit.text(this, it, 14f, if (it.startsWith("✅")) UiKit.OK else 0xFFFF8A80.toInt(), bold = true)) }
        if (open == p.id) {
            box.addView(UiKit.text(this, "Free key kaise banaye:", 14f, bold = true))
            p.steps.forEachIndexed { i, s -> box.addView(UiKit.text(this, "${i + 1}. $s", 13.5f, UiKit.TEXT)) }
            if (p.keyUrl.isNotBlank()) box.addView(UiKit.secondary(this, "🌐 Key wala page kholo") { try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(p.keyUrl))) } catch (_: Exception) {} })
            var baseEd: EditText? = null; var nameEd: EditText? = null
            if (p.custom) {
                baseEd = UiKit.field(this, "Base URL (https://…/v1)", AiBrainStore.customBase(this)); box.addView(baseEd, UiKit.lp(this, 6))
                nameEd = UiKit.field(this, "Naam (jaise: Together)", AiBrainStore.customName(this)); box.addView(nameEd, UiKit.lp(this, 6))
            }
            val has = AiKeys.has(this, p.id)
            val keyEd = UiKit.field(this, if (has) "Key saved ${FreeAi.mask(AiKeys.get(this, p.id))} — nayi paste karo to badlegi" else "Key yahan paste karo", "", password = true)
            keyEd.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            box.addView(keyEd, UiKit.lp(this, 6))
            val modelEd = UiKit.field(this, "Model (khali = Auto best free)", AiBrainStore.model(this, p.id).takeIf { it != "auto" } ?: "")
            box.addView(modelEd, UiKit.lp(this, 6))
            val live = AiBrainStore.models(this, p.id)
            if (live.isNotEmpty()) {
                box.addView(UiKit.text(this, "Live list (${live.size}) — tap karke chuno:", 13f, UiKit.DIM))
                box.addView(UiKit.chips(this, (listOf("auto") + live.take(14)).map { m -> UiKit.chip(this, m.substringAfter('/'), if (AiBrainStore.model(this, p.id) == m) UiKit.ChipKind.OK else UiKit.ChipKind.NORMAL).apply { setOnClickListener { AiBrainStore.setModel(this@AiBrainActivity, p.id, m); render() } } }))
            }
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(UiKit.primary(this, "💾 Save + Test") {
                val k = keyEd.text.toString().trim()
                if (p.custom) AiBrainStore.setCustom(this, baseEd?.text?.toString().orEmpty(), nameEd?.text?.toString().orEmpty())
                if (k.isNotEmpty()) {
                    if (!FreeAi.looksLikeKey(p, k)) Toast.makeText(this, "Ye ${p.name} ki key jaisi nahi lag rahi — phir bhi test kar raha hoon", Toast.LENGTH_SHORT).show()
                    AiKeys.set(this, p.id, k); AiBrainStore.setLastTest(this, p.id, "")
                }
                AiBrainStore.setModel(this, p.id, modelEd.text.toString().trim().ifBlank { "auto" })
                runTest(p)
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = UiKit.dp(this@AiBrainActivity, 6) })
            if (has) row.addView(UiKit.secondary(this, "🗑 Key hatao") {
                AlertDialog.Builder(this).setMessage("${p.name} ki key hata du?").setPositiveButton("Haan") { _, _ -> AiKeys.set(this, p.id, null); AiBrainStore.setLastTest(this, p.id, ""); testMsg.remove(p.id); render() }.setNegativeButton("Nahi", null).show()
            }, LinearLayout.LayoutParams(0, -2, 1f))
            box.addView(row, UiKit.lp(this, 6))
            box.addView(UiKit.toggleRow(this, "⚡", "Friday isko use kare", null, AiBrainStore.enabled(this, p.id)) { AiBrainStore.setEnabled(this, p.id, it) })
        } else {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(UiKit.secondary(this, if (AiKeys.has(this, p.id) || (d != null && st != AiBrainRuntime.Status.NONE)) "⚙️ Key / model" else "➕ Key daalo") { open = p.id; render() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = UiKit.dp(this@AiBrainActivity, 6) })
            if (AiKeys.has(this, p.id)) row.addView(UiKit.secondary(this, "🧪 Test") { runTest(p) }, LinearLayout.LayoutParams(0, -2, 1f))
            box.addView(row, UiKit.lp(this, 6))
            box.addView(UiKit.toggleRow(this, "⚡", "Friday isko use kare", null, AiBrainStore.enabled(this, p.id)) { AiBrainStore.setEnabled(this, p.id, it) })   // v0.9.4: switch on every API
        }
        return box
    }

    private fun runTest(p: FreeAi.Prov) {
        testMsg[p.id] = "⏳ Test chal raha…"; render()
        Thread { val (_, m) = try { AiBrainRuntime.test(this, p) } catch (e: Throwable) { false to "❌ test nahi hua" }; main.post { testMsg[p.id] = m; render() } }.start()
    }

    private fun roleRow(r: FreeAi.Role): View {
        val box = UiKit.box(this)
        box.addView(UiKit.text(this, "${r.emoji} ${r.label} — ${r.sub}", 15f, bold = true))
        val order = AiBrainStore.order(this, r)
        val usable = order.filter { id -> demo?.get(id)?.first?.let { it != AiBrainRuntime.Status.NONE && it != AiBrainRuntime.Status.OFF } ?: (FreeAi.prov(id)?.let { AiBrainRuntime.slot(this, it, r) } != null) }
        val views = order.mapIndexed { i, id ->
            val p = FreeAi.prov(id)!!
            val on = id in usable
            UiKit.chip(this, "${if (on) "${usable.indexOf(id) + 1}." else "–"} ${p.emoji} ${p.name.substringBefore(' ')}", if (on && usable.indexOf(id) == 0) UiKit.ChipKind.OK else UiKit.ChipKind.NORMAL).apply {
                alpha = if (on) 1f else 0.45f
                setOnClickListener { AiBrainStore.setOrder(this@AiBrainActivity, r, FreeAi.moveFirst(order, id)); render() }
            }
        }
        box.addView(UiKit.chips(this, views))
        return box
    }
}


/** v1.43 keyless AI switch + a direct one-shot test (no key anywhere). */
object KeylessPref {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("jarvis_v143", Context.MODE_PRIVATE)
    fun on(ctx: Context): Boolean = sp(ctx).getBoolean("keyless_ai", false)
    fun set(ctx: Context, v: Boolean) { sp(ctx).edit().putBoolean("keyless_ai", v).apply() }
    fun test(): String {
        val c = java.net.URL(FreeAi.KEYLESS.baseUrl + "/chat/completions").openConnection() as java.net.HttpURLConnection
        c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 15000; c.readTimeout = 60000
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        val t0 = System.currentTimeMillis()
        c.outputStream.use { it.write(KeylessAi.body("Reply in one short line.", "Say OK", 50).toByteArray(Charsets.UTF_8)) }
        val code = c.responseCode
        val body = (if (code in 200..299) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
        FreeAi.keylessLast = System.currentTimeMillis()
        return when {
            code == 402 -> "⏳ Free limit: ${c.getHeaderField("Retry-After") ?: "30"} sec baad try karo"
            code in 200..299 -> KeylessAi.parse(body)?.let { "✅ Chal raha hai (${System.currentTimeMillis() - t0} ms): ${it.take(60)}" } ?: "❌ Jawab samajh nahi aaya"
            else -> "❌ HTTP $code"
        }
    }
}
