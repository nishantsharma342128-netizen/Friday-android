package com.nishant.jarvis

import android.content.Context

/**
 * v1.46 Telegram / Remote JARVIS: any registry tool by phrase through the same HfRouter + HfPolicy.
 *  - NEVER_AUTO (payments / passwords / PIN / security off) → refused, always.
 *  - CONFIRM → "Haan / Nahi?" in the chat; runs only on a Haan reply (10 min, same chat).
 *  - SAFE headless tools → run on the phone, the result text comes back to the chat.
 *  - Anything else (chat, screens, legacy phrases) → null = the existing Telegram flow keeps it.
 */
object J1Remote {
    sealed class Plan {
        data class Run(val tool: String, val args: Map<String, String>) : Plan()
        data class Ask(val tool: String, val args: Map<String, String>, val question: String) : Plan()
        data class Refuse(val msg: String) : Plan()
        data class Cancelled(val msg: String) : Plan()
        object Pass : Plan()
    }
    data class Pending(val tool: String, val args: Map<String, String>, val text: String, val at: Long)
    private val pending = HashMap<String, Pending>()
    @Volatile var clock: () -> Long = { System.currentTimeMillis() }
    private val SKIP = setOf("chat", "default_assistant", "camera_look", "listen_stop", "clear_chat", "persona_switch")
    /** CONFIRM tools the v1.31 Telegram flow already confirms with inline ✅/❌ buttons — kept there (one tap beats typing Haan). */
    private val BUTTON_FLOW = setOf("call", "wa_message", "wa_call")
    @Synchronized private fun drop(chat: String) { pending.remove(chat) }
    const val REFUSE = "🔒 Paise, password, PIN ya security band karne wale kaam main remote se kabhi nahi karta. Ye phone pe apne haath se karo."

    /** Pure decision (unit-tested). [chat] = Telegram chat id / remote sender. */
    @Synchronized fun decide(chat: String, text: String, confirmed: Boolean = false): Plan {
        val now = clock()
        pending.entries.removeIf { now - it.value.at > 10 * 60_000L }
        pending[chat]?.let { p -> when (HfPolicy.answer(text)) {
            true -> { pending.remove(chat); return Plan.Run(p.tool, p.args) }
            false -> { pending.remove(chat); return Plan.Cancelled("❌ Theek hai, nahi kiya.") }
            null -> pending.remove(chat)          // a new command replaces the old question
        } }
        val r = try { HfRouter.route(text) } catch (_: Throwable) { null } ?: return if (HfPolicy.verdict(HfTools.byId("chat")!!, emptyMap(), HfPolicy.Ctx(source = "telegram"), text) == HfPolicy.Verdict.REFUSE) Plan.Refuse(REFUSE) else Plan.Pass
        val t = HfTools.byId(r.tool) ?: return Plan.Pass
        val (args, _) = HfTools.validate(t, r.args)
        val v = HfPolicy.verdict(t, args, HfPolicy.Ctx(locked = false, source = "telegram", lockScreenOn = false), text)
        if (v == HfPolicy.Verdict.REFUSE) return Plan.Refuse(if (t.id == "camera_look") CameraVision.TELEGRAM_REPLY else REFUSE)
        if (t.id in SKIP || !t.exec.startsWith("n:") || !t.headless) return Plan.Pass
        val risky = v == HfPolicy.Verdict.CONFIRM || (t.id == "files" && args["action"] in setOf("share", "delete"))
        if (risky && !confirmed) {
            pending[chat] = Pending(t.id, args, text, now)
            return Plan.Ask(t.id, args, "⚠️ ${t.title}: \"${text.take(160)}\"\nPhone pe asli kaam hoga. Karun? Haan / Nahi likho.")
        }
        return Plan.Run(t.id, args)
    }

    /** Telegram hook (TelegramAndroid.ask, PATCHES.md): reply text, or null to let the old flow run. */
    fun telegram(ctx: Context, chat: Long, text: String, confirmed: Boolean): String? = when (val p = decide("tg:$chat", text, confirmed)) {
        is Plan.Pass -> null
        is Plan.Refuse -> p.msg
        is Plan.Cancelled -> p.msg
        is Plan.Ask -> if (p.tool in BUTTON_FLOW) { drop("tg:$chat"); null } else p.question   // the old flow asks with ✅/❌ buttons for these
        is Plan.Run -> { val t = HfTools.byId(p.tool)!!
            val act = p.args["action"]
            val r = try { if (t.id == "files" && act in setOf("open", "share", "delete")) {
                    val list = HandsFree.exec(ctx, t, p.args + ("action" to "list"), text)       // the Haan in the chat was the confirmation
                    if (J1Files.hasList()) HandsFree.exec(ctx, HfTools.byId("file_$act")!!, mapOf("index" to "1"), text) else list
                } else HandsFree.exec(ctx, t, p.args, text) } catch (e: Throwable) { null }
            (r?.text?.takeIf { it.isNotBlank() } ?: "✅ ${t.title}: ho gaya.") }
    }
}
