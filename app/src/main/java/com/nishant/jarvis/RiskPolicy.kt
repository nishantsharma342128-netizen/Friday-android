package com.nishant.jarvis

import java.util.Locale

/**
 * v1.53 "kam poochho" — his words (Nov 1, 12:28 PM): "har chij mai pehle permission manta hai bs jo bhot badi chaijen hai unme hi permission
 * mange mujhse baki pehli baar mai hi task pura kare" + "Baki msg bhejna ho call karni ho inme na mange".
 *
 * ONE central policy every action path asks before it puts a yes/no question to him (HfPolicy / HandsFree chains, Actions call + WhatsApp,
 * PowerPack.confirmCall, MCU AgentPlanner steps, BrainEngine memory, FRIDAY post queue). Pure + unit-tested (V153Test).
 *  - AUTO = do it on the first command, then show a short result (+ 4 s "Undo"/"Ruko" chip where undo is possible — [RiskUndo]).
 *  - ASK  = one short Haan/Nahi (voice or tap). "Hamesha" remembers that action type (revocable in Settings) — except money / security /
 *           OTP-password messages / emergency calls, which always ask.
 * Clarifications ("kaun sa — Rahul Sharma ya Rahul Verma?") are NOT permissions: they are asked in every mode when the contact is unclear.
 * Never touched: Remote JARVIS PIN, Android's own runtime permission dialogs, accessibility safety, HfPolicy's refuse list (payments by
 * voice/remote stay refused — that is stricter than ASK).
 */
object RiskPolicy {
    enum class Tier { AUTO, ASK }

    enum class Mode(val label: String, val help: String) {
        KAM("Kam", "Sirf badi cheezein poochega (paise, delete, public post, naya number/group, OTP)"),
        NORMAL("Normal", "Upar wala + message/call se pehle bhi poochega"),
        HAR_BAAR("Har baar", "Purana tareeka — lagbhag har kaam se pehle poochega");
        companion object { fun of(s: String?): Mode = values().firstOrNull { it.name == s } ?: KAM }
    }

    /**
     * Action types. [base] = tier in Kam mode. [msgOrCall] = Normal mode asks for these too. [oldAsked] = v1.52 and earlier asked by default
     * (Har baar mode = old behaviour). [alwaysOk] = "Hamesha allow" may remember it. [undo] = a 4 s Undo/Ruko is offered after it runs.
     */
    enum class Act(val label: String, val base: Tier, val msgOrCall: Boolean = false, val oldAsked: Boolean = false, val alwaysOk: Boolean = true, val undo: Boolean = false) {
        // ---------------- AUTO (no question)
        APP_OPEN("App kholna / band karna", Tier.AUTO),
        SEARCH("Search (web / YouTube / screen)", Tier.AUTO),
        MEDIA("Music / video play-pause", Tier.AUTO),
        TOGGLE("Volume / brightness / torch / wifi / bluetooth / DND", Tier.AUTO, undo = true),
        ALARM("Alarm / timer / reminder", Tier.AUTO),
        NOTE("Notes / to-do / yaad rakhna", Tier.AUTO),
        READ_ALOUD("Notification / message padhke sunana", Tier.AUTO),
        CAMERA("Camera / photo / screenshot", Tier.AUTO),
        NAVIGATION("Navigation / maps", Tier.AUTO),
        CREATOR_EDIT("Karen edit + Gallery mein export", Tier.AUTO),
        TRANSLATE("Translate", Tier.AUTO),
        CALL_SAVED("Saved contact ko call", Tier.AUTO, msgOrCall = true, oldAsked = true, undo = true),
        CALL_NUMBER("Bola hua number dial", Tier.AUTO, msgOrCall = true, undo = true),
        MSG_SAVED("Saved contact (ek) ko WhatsApp / SMS", Tier.AUTO, msgOrCall = true, oldAsked = true, undo = true),
        SHARE_SHEET("Share sheet kholna (bhejne wala app tum chunte ho)", Tier.AUTO, oldAsked = true),
        DRAFT("Draft kholna (Gmail / Tab — Send tum dabate ho)", Tier.AUTO, oldAsked = true),
        DRIVE_SAVE("Apni Google Drive mein save", Tier.AUTO, oldAsked = true),
        MEMORY_FORGET("Ek yaad bhoolna", Tier.AUTO, oldAsked = true),
        POST_QUEUE("Post queue + reminder (upload tumhare tap se)", Tier.AUTO, oldAsked = true),
        SETUP_SCREEN("Setup screen kholna (Telegram / Remote)", Tier.AUTO, oldAsked = true),
        UNKNOWN_REVERSIBLE("Naya kaam (wapas ho sakta hai)", Tier.AUTO),
        // ---------------- ASK (one short Haan/Nahi)
        PAYMENT("Paise / UPI / payment / kharidna", Tier.ASK, alwaysOk = false),
        DELETE("Delete (file / photo / message / saari yaadein)", Tier.ASK, oldAsked = true),
        UNINSTALL("App uninstall", Tier.ASK, alwaysOk = false),
        SECURITY("Reset / lock / security / app-lock / lock-out settings", Tier.ASK, oldAsked = true, alwaysOk = false),
        POST_PUBLIC("Public post (YouTube / Insta upload, publish, comment)", Tier.ASK, oldAsked = true),
        MSG_UNSAVED("Naye (unsaved) number ko message", Tier.ASK, msgOrCall = true, oldAsked = true),
        MSG_GROUP("Group ko message", Tier.ASK, msgOrCall = true, oldAsked = true),
        MSG_MANY("3 se zyada logon ko ek saath message", Tier.ASK, msgOrCall = true, oldAsked = true),
        MSG_SECRET("OTP / password / bank wala message", Tier.ASK, msgOrCall = true, oldAsked = true, alwaysOk = false),
        SHARE_LOCATION("Location kisi ko bhejna", Tier.ASK, oldAsked = true),
        SHARE_CONTACT("Contact kisi ko bhejna", Tier.ASK, oldAsked = true),
        CALL_EMERGENCY("Emergency call (112 / 100 / 108…)", Tier.ASK, msgOrCall = true, oldAsked = true, alwaysOk = false),
        UNKNOWN_IRREVERSIBLE("Naya kaam (wapas nahi ho sakta)", Tier.ASK, oldAsked = true);
        companion object { fun of(s: String): Act? = values().firstOrNull { it.name == s } }
    }

    // ------------------------------------------------------------------ settings (pluggable store; Android glue = RiskPrefs)
    interface Store { fun mode(): String?; fun setMode(m: String); fun always(): Set<String>; fun setAlways(s: Set<String>) }
    class MemStore(var m: String? = null, var a: Set<String> = emptySet()) : Store {
        override fun mode() = m; override fun setMode(m: String) { this.m = m }
        override fun always() = a; override fun setAlways(s: Set<String>) { a = s }
    }
    @Volatile var store: Store = MemStore()
    @Volatile private var storeReady = false
    /** Android: lazily binds SharedPreferences the first time (tests set [store] directly). */
    @Volatile var binder: (() -> Store?)? = null
    private fun st(): Store { if (!storeReady) { storeReady = true; try { binder?.invoke()?.let { store = it } } catch (_: Throwable) {} }; return store }
    fun useStore(s: Store) { store = s; storeReady = true }

    var mode: Mode
        get() = Mode.of(try { st().mode() } catch (_: Throwable) { null })
        set(v) { try { st().setMode(v.name) } catch (_: Throwable) {} }
    fun always(): Set<Act> = try { st().always().mapNotNull { Act.of(it) }.filter { it.alwaysOk }.toSet() } catch (_: Throwable) { emptySet() }
    fun allowAlways(a: Act): Boolean { if (!a.alwaysOk) return false; try { st().setAlways(st().always() + a.name) } catch (_: Throwable) { return false }; return true }
    fun revoke(a: Act) { try { st().setAlways(st().always() - a.name) } catch (_: Throwable) {} }

    // ------------------------------------------------------------------ the decision
    /** Tier for [act] under [mode] with the remembered "Hamesha allow" set [always]. */
    fun tier(act: Act, mode: Mode, always: Set<Act> = emptySet()): Tier = when (mode) {
        Mode.HAR_BAAR -> if (act.base == Tier.ASK || act.oldAsked) Tier.ASK else Tier.AUTO
        Mode.NORMAL -> if ((act.base == Tier.ASK || act.msgOrCall) && !(act.alwaysOk && act in always)) Tier.ASK else Tier.AUTO
        Mode.KAM -> if (act.base == Tier.ASK && !(act.alwaysOk && act in always)) Tier.ASK else Tier.AUTO
    }
    fun tier(act: Act): Tier = tier(act, mode, always())

    /**
     * For call sites that had their own old rule: should JARVIS ask now? [oldWouldAsk] = what v1.52 did here (Har baar keeps it exactly,
     * and also asks for anything this policy rates ASK — never less safe than before).
     */
    fun shouldAsk(act: Act, oldWouldAsk: Boolean = act.oldAsked, mode: Mode = this.mode, always: Set<Act> = always()): Boolean =
        if (mode == Mode.HAR_BAAR) oldWouldAsk || act.base == Tier.ASK else tier(act, mode, always) == Tier.ASK

    // ------------------------------------------------------------------ classifying an action
    private fun n(s: String) = s.lowercase(Locale.ROOT)
    /** OTP / password / PIN / CVV / bank details / card-like numbers in a message → always ask. */
    private val SECRET = Regex("(?i)\\b(?:otp|o\\.t\\.p|password|passwd|pass ?word|pin|mpin|upi pin|atm pin|cvv|ifsc|account (?:no|number)|a/c|khata (?:number|no)|bank (?:details|account|khata)|net ?banking|card (?:no|number)|debit card|credit card|aadhaar|aadhar|pan card)\\b|\\b(?:\\d[ -]?){12,19}\\b|पासवर्ड|ओटीपी|पिन")
    private val LOCATION = Regex("(?i)\\b(?:live location|meri location|my location|location bhej|location share|location send|current location|lokeshan|लोकेशन)\\b")
    private val CONTACT_CARD = Regex("(?i)\\b(?:ka (?:number|contact) bhej|contact (?:card|share|bhej)|number share)\\b")
    fun isSecret(text: String): Boolean = SECRET.containsMatchIn(text)

    /** A message (WhatsApp / SMS / Telegram). [saved] = the recipient is a phone contact, [recipients] = how many people, [group] = a group chat. */
    fun forMessage(text: String, saved: Boolean, recipients: Int = 1, group: Boolean = false): Act = when {
        isSecret(text) -> Act.MSG_SECRET
        LOCATION.containsMatchIn(text) -> Act.SHARE_LOCATION
        CONTACT_CARD.containsMatchIn(text) -> Act.SHARE_CONTACT
        group -> Act.MSG_GROUP
        recipients > 3 -> Act.MSG_MANY
        !saved -> Act.MSG_UNSAVED
        else -> Act.MSG_SAVED
    }

    private val EMERGENCY = setOf("100", "101", "102", "108", "112", "911", "1091", "1098", "1930", "14567", "999", "1033")
    fun isEmergency(number: String): Boolean = number.filter { it.isDigit() }.let { it in EMERGENCY || (it.length in 3..5 && it.startsWith("91") && it.drop(2) in EMERGENCY) }
    /** A call. [saved] = a phone contact (else a number he spoke). */
    fun forCall(number: String, saved: Boolean): Act = when {
        isEmergency(number) -> Act.CALL_EMERGENCY
        saved -> Act.CALL_SAVED
        else -> Act.CALL_NUMBER
    }

    private val PAY = Regex("(?i)\\b(?:pay|payment|paise bhej|paisa bhej|rupay bhej|rupaye bhej|upi|paytm|gpay|google pay|phonepe|bhim|buy now|order kar|order place|kharid|khareed|purchase|recharge kar|transfer kar|send money)\\b")
    private val UNINSTALL = Regex("(?i)\\b(?:uninstall|un install|app hata|app hatao|app delete)\\b")
    private val SECURITY_W = Regex("(?i)\\b(?:factory reset|reset kar|format kar|phone lock kar|screen lock (?:hata|band|off)|lock (?:hata|band|off)|app lock (?:band|hatao|off)|security (?:off|band)|pin (?:badal|change|hata)|password (?:badal|change)|remote (?:security|pin) (?:off|band))\\b")
    private val DELETE_W = Regex("(?i)\\b(?:delete|del kar|mita do|mitao|mita de|erase|saaf kar do sab|sab hata do|photos? hata|file hata|message hata)\\b")
    private val POST_W = Regex("(?i)\\b(?:upload kar|upload karo|publish|post kar|post karo|post daal|live kar|youtube pe daal|insta(?:gram)? pe daal|comment kar(?:o|do)?)\\b")

    /** Words alone (any path that only has the sentence): null = nothing risky in the words. */
    fun forWords(text: String): Act? = when {
        PAY.containsMatchIn(text) -> Act.PAYMENT
        UNINSTALL.containsMatchIn(text) -> Act.UNINSTALL
        SECURITY_W.containsMatchIn(text) -> Act.SECURITY
        DELETE_W.containsMatchIn(text) -> Act.DELETE
        POST_W.containsMatchIn(text) -> Act.POST_PUBLIC
        else -> null
    }

    /** v1.45 registry tools (HfTools ids) → action type. Unknown ids: SAFE → reversible AUTO, CONFIRM/NEVER → ASK. */
    private val TOOL = mapOf(
        "call" to Act.CALL_SAVED, "wa_call" to Act.CALL_SAVED, "wa_message" to Act.MSG_SAVED,
        "share_text" to Act.SHARE_SHEET, "file_share" to Act.SHARE_SHEET, "idea_pdf_share" to Act.SHARE_SHEET, "trip_pdf" to Act.SHARE_SHEET, "design_pdf_share" to Act.SHARE_SHEET,
        "mail_compose" to Act.DRAFT, "tab_build" to Act.DRAFT,
        "drive_save" to Act.DRIVE_SAVE, "drive_save_result" to Act.DRIVE_SAVE,
        "memory_forget" to Act.MEMORY_FORGET, "memory_remember" to Act.NOTE, "note_save" to Act.NOTE, "todo" to Act.NOTE,
        "post_schedule" to Act.POST_QUEUE, "post_queue" to Act.POST_QUEUE,
        "telegram" to Act.SETUP_SCREEN, "remote" to Act.SETUP_SCREEN,
        "file_delete" to Act.DELETE, "reminder_cancel" to Act.ALARM, "price_watch_stop" to Act.NOTE,
        "app_lock" to Act.SECURITY, "app_lock_schedule" to Act.SECURITY, "app_lock_bio" to Act.SECURITY,
        "site_publish" to Act.POST_PUBLIC, "autopilot" to Act.POST_PUBLIC,
        "open_app" to Act.APP_OPEN, "open_screen" to Act.APP_OPEN, "web_search" to Act.SEARCH, "youtube_search" to Act.SEARCH, "screen_search" to Act.SEARCH,
        "music_play" to Act.MEDIA, "music_control" to Act.MEDIA, "music_open" to Act.MEDIA, "youtube_play" to Act.MEDIA, "music_sleep_timer" to Act.ALARM,
        "torch" to Act.TOGGLE, "volume" to Act.TOGGLE, "brightness" to Act.TOGGLE, "dnd" to Act.TOGGLE, "settings_panel" to Act.TOGGLE,
        "alarm" to Act.ALARM, "timer" to Act.ALARM, "remind_at" to Act.ALARM, "calendar_add" to Act.ALARM,
        "read_notifications" to Act.READ_ALOUD, "notif_last" to Act.READ_ALOUD, "whatsapp_read" to Act.READ_ALOUD, "read_screen" to Act.READ_ALOUD,
        "camera_look" to Act.CAMERA, "look" to Act.CAMERA, "screen_copy" to Act.CAMERA,
        "earth_route" to Act.NAVIGATION, "earth_open" to Act.NAVIGATION, "earth_search" to Act.NAVIGATION, "phone_nav" to Act.NAVIGATION,
        "translate" to Act.TRANSLATE, "screen_translate" to Act.TRANSLATE, "ocr_translate" to Act.TRANSLATE, "translator_mode" to Act.TRANSLATE,
        "os_tasks" to Act.READ_ALOUD, "os_memory_search" to Act.SEARCH, "os_workspace_switch" to Act.APP_OPEN,   // v1.70 Karen OS tools
        "auto_edit" to Act.CREATOR_EDIT, "studio_enhance" to Act.CREATOR_EDIT, "edit_anything" to Act.CREATOR_EDIT, "friday_creator_reel" to Act.CREATOR_EDIT,
        "friday_today_reel" to Act.CREATOR_EDIT, "thumb_make" to Act.CREATOR_EDIT, "image_gen" to Act.CREATOR_EDIT, "edith_code" to Act.CREATOR_EDIT, "app_build" to Act.CREATOR_EDIT)

    fun forTool(id: String, risk: HfTools.Risk, args: Map<String, String> = emptyMap(), words: String = ""): Act {
        val text = (args.values + words).joinToString(" ")
        when (id) {
            "wa_message" -> return forMessage(args["text"].orEmpty(), saved = !looksLikeNumber(args["contact"].orEmpty()), group = isGroupName(args["contact"].orEmpty()))
            "call", "wa_call" -> { val c = args["contact"].orEmpty(); return forCall(c, saved = !looksLikeNumber(c)) }
            "files" -> if (n(args["action"].orEmpty()) == "delete") return Act.DELETE
            // v1.70: listing approvals is reading; deciding one is never reversible → always his Haan (on top of his own spoken number)
            "os_approvals" -> return if (n(args["action"].orEmpty()) in setOf("approve", "reject")) Act.UNKNOWN_IRREVERSIBLE else Act.READ_ALOUD
        }
        TOOL[id]?.let { return it }
        forWords(text)?.let { if (risk != HfTools.Risk.SAFE) return it }
        return if (risk == HfTools.Risk.SAFE) Act.UNKNOWN_REVERSIBLE else Act.UNKNOWN_IRREVERSIBLE
    }

    /** Old command chain (CommandParser.Cmd). */
    fun forCmd(c: Cmd): Act = when (c) {
        is Cmd.Call -> forCall(c.name, saved = !looksLikeNumber(c.name))
        is Cmd.WaCall -> forCall(c.name, saved = !looksLikeNumber(c.name))
        is Cmd.WaMessage -> forMessage(c.message.orEmpty(), saved = !looksLikeNumber(c.name), group = isGroupName(c.name))
        is Cmd.SendLast -> if (c.to != null && looksLikeNumber(c.to)) Act.MSG_UNSAVED else Act.MSG_SAVED
        is Cmd.GenImage, is Cmd.Gen3D -> Act.CREATOR_EDIT
        is Cmd.Forget -> if (c.what == "*") Act.DELETE else Act.MEMORY_FORGET
        is Cmd.OpenApp -> Act.APP_OPEN
        is Cmd.Torch, is Cmd.Volume, is Cmd.Brightness, is Cmd.Panel -> Act.TOGGLE
        is Cmd.Alarm, is Cmd.Timer -> Act.ALARM
        is Cmd.YouTube, is Cmd.WebSearch, is Cmd.ScreenSearch -> Act.SEARCH
        is Cmd.Remember -> Act.NOTE
        is Cmd.ReadScreen -> Act.READ_ALOUD
        is Cmd.CameraLook, is Cmd.ImageAsk -> Act.CAMERA
        else -> Act.UNKNOWN_REVERSIBLE
    }

    fun looksLikeNumber(s: String): Boolean { val d = s.replace(" ", "").replace("-", ""); return d.length >= 3 && d.all { it.isDigit() || it == '+' } }
    private val GROUP = Regex("(?i)\\b(?:group|grup|ग्रुप)\\b")
    fun isGroupName(s: String): Boolean = GROUP.containsMatchIn(s)

    // ------------------------------------------------------------------ answers
    enum class Answer { YES, YES_ALWAYS, NO, NONE }
    private val ALWAYS = Regex("(?i)\\b(?:hamesha|humesha|hamesa|always|har baar kar|aage se mat pooch|aage se mat puch|mat poochna|mat puchna|is type ka|हमेशा)\\b")
    fun answer(heard: String): Answer {
        val yesNo = try { HfPolicy.answer(heard) } catch (_: Throwable) { null } ?: if (WaSend.isYes(heard)) true else null
        val always = ALWAYS.containsMatchIn(heard)
        return when {
            yesNo == false && !always -> Answer.NO
            always -> Answer.YES_ALWAYS              // "haan, hamesha" / "mat poochna, kar do"
            yesNo == true -> Answer.YES
            else -> Answer.NONE
        }
    }
    /** Handles a yes/no answer for [act]: remembers "Hamesha" when allowed. Returns true = go ahead. */
    fun onAnswer(act: Act, heard: String): Boolean = when (answer(heard)) {
        Answer.YES_ALWAYS -> { allowAlways(act); true }
        Answer.YES -> true
        else -> false
    }
    /** The question ends with the "Hamesha" hint only where it can be remembered. */
    fun hint(act: Act): String = if (act.alwaysOk && mode != Mode.HAR_BAAR) " (Haan / Nahi / Hamesha)" else " (Haan / Nahi)"

    /** Clarification (not a permission): "Kaun sa — Rahul Sharma ya Rahul Verma?" */
    fun whichOne(names: List<String>): String = when (names.size) {
        0 -> "Kaun sa contact?"
        1 -> "${names[0]} — yahi?"
        2 -> "Kaun sa — ${names[0]} ya ${names[1]}?"
        else -> "Kaun sa — " + names.take(names.size.coerceAtMost(4) - 1).joinToString(", ") + " ya ${names[names.size.coerceAtMost(4) - 1]}?"
    }

    /** Settings row helper text for the remembered list. */
    fun alwaysSummary(): String = always().let { if (it.isEmpty()) "Koi nahi" else it.joinToString(", ") { a -> a.label } }
}

/** Contact match: which saved contacts fit what he said, and is it clear? Pure (V153Test). */
object ContactPick {
    data class Cand(val name: String, val number: String, val score: Double)
    /** Two different people within 0.08 of the best (both ≥ 0.7) = ambiguous → ask "kaun sa". Same name twice with the same number = one. */
    fun ambiguous(c: List<Cand>): List<Cand> {
        val good = c.filter { it.score >= 0.7 }.sortedByDescending { it.score }
        if (good.isEmpty()) return emptyList()
        val best = good.first()
        val distinct = LinkedHashMap<String, Cand>()
        good.filter { best.score - it.score <= 0.08 }.forEach { val key = it.number.filter { ch -> ch.isDigit() }.takeLast(10); if (key !in distinct) distinct[key] = it }
        if (distinct.size < 2) return emptyList()
        // an exact full-name match beats near ones ("Rahul Sharma" said, "Rahul Verma" also scored high)
        return distinct.values.toList()
    }
}

/**
 * 4 s "Undo" (after) / "Ruko" (before) window for AUTO actions. Pure core with a clock (V153Test); the HUD chip + voice word go through
 * Assistant.handleText → [tryUndo]. Only one window at a time (the newest).
 */
object RiskUndo {
    const val WINDOW_MS = 4_000L
    enum class Kind { UNDO, RUKO }
    class Slot(val id: Long, val label: String, val kind: Kind, val until: Long, val action: () -> Unit) { @Volatile var used = false }
    @Volatile var clock: () -> Long = { System.currentTimeMillis() }
    @Volatile var current: Slot? = null; private set
    @Volatile var ui: ((Slot?) -> Unit)? = null       // Android: show / clear the chip
    private var seq = 0L
    private val WORDS = Regex("^(?:jarvis |friday |edith )?(?:undo|und|ruko|ruk|ruk ja|ruk jao|rukk|wapas|wapas karo|wapas kar do|cancel|mat bhejo|mat karo|mat bhej|rehne do|nahi nahi|no no|ulta karo|पलटो|रुको)(?: karo| kar do| please| jarvis)?$")
    fun isUndoWord(text: String): Boolean = WORDS.matches(text.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N} ]"), " ").replace(Regex("\\s+"), " ").trim())

    /** After an AUTO action that can be reversed: [undo] runs if he says/taps Undo within 4 s. */
    @Synchronized fun offer(label: String, ms: Long = WINDOW_MS, undo: () -> Unit): Slot = Slot(++seq, label, Kind.UNDO, clock() + ms, undo).also { current = it; show(it) }
    /** Before an AUTO action that cannot be reversed once done (message sent, call placed): call [proceed] when the grace ends; "Ruko" in time cancels. */
    @Synchronized fun hold(label: String, ms: Long = WINDOW_MS, onCancel: () -> Unit = {}): Slot = Slot(++seq, label, Kind.RUKO, clock() + ms, onCancel).also { current = it; show(it) }
    /** true = go ahead (not cancelled). Closes the Ruko window. */
    @Synchronized fun proceed(s: Slot): Boolean { if (s.used) return false; s.used = true; if (current === s) { current = null; show(null) }; return true }
    fun active(): Slot? = current?.takeIf { !it.used && clock() <= it.until }
    /** "undo" / "ruko" said or tapped: reverses / cancels the open window. false = nothing open (let the old chain handle the word). */
    @Synchronized fun tryUndo(text: String): Boolean {
        if (!isUndoWord(text)) return false
        val s = active() ?: return false
        s.used = true; current = null; show(null)
        try { s.action() } catch (_: Throwable) {}
        return true
    }
    @Synchronized fun clear() { current = null; show(null) }
    private fun show(s: Slot?) { try { ui?.invoke(s) } catch (_: Throwable) {} }
    /** Chip label for the HUD / result card: "↩️ Undo" or "✋ Ruko". */
    fun chipLabel(s: Slot): String = if (s.kind == Kind.UNDO) "↩️ Undo" else "✋ Ruko"
    fun chipCommand(s: Slot): String = if (s.kind == Kind.UNDO) "undo" else "ruko"
    /** Result line shown with the chip: "✅ Rahul ko bhej diya: “5 baje aaunga”". */
    fun sentLine(name: String, text: String): String = "✅ $name ko bhej diya: “${text.take(80)}${if (text.length > 80) "…" else ""}”"
}


/** v1.53: what a "X ko WhatsApp/SMS bhejo ki …" / "X ko call karo" does — pure (V153Test), executed by Actions. */
object MsgFlow {
    sealed class Plan {
        data class Send(val name: String, val number: String, val act: RiskPolicy.Act) : Plan()          // AUTO: no question
        data class Ask(val name: String, val number: String, val act: RiskPolicy.Act) : Plan()           // ASK: one Haan / Nahi
        data class Clarify(val choices: List<ContactPick.Cand>, val question: String) : Plan()            // "kaun sa — A ya B?" (not a permission)
        data class NeedText(val name: String, val number: String) : Plan()
        object NotFound : Plan()
    }
    fun message(spoken: String, message: String?, cands: List<ContactPick.Cand>, mustConfirm: Boolean = false,
                mode: RiskPolicy.Mode = RiskPolicy.mode, always: Set<RiskPolicy.Act> = RiskPolicy.always()): Plan {
        val msg = message.orEmpty()
        if (RiskPolicy.looksLikeNumber(spoken)) {
            val num = spoken.replace(" ", "")
            if (msg.isBlank()) return Plan.NeedText(num, num)
            val act = RiskPolicy.forMessage(msg, saved = false)
            return if (RiskPolicy.shouldAsk(act, true, mode, always)) Plan.Ask(num, num, act) else Plan.Send(num, num, act)
        }
        val amb = ContactPick.ambiguous(cands)
        if (amb.size >= 2) return Plan.Clarify(amb, RiskPolicy.whichOne(amb.map { it.name }))
        val best = cands.filter { it.score >= 0.7 }.maxByOrNull { it.score } ?: return Plan.NotFound
        if (msg.isBlank()) return Plan.NeedText(best.name, best.number)
        val act = RiskPolicy.forMessage(msg, saved = true, group = RiskPolicy.isGroupName(best.name))
        val confident = try { WaSend.confident(spoken, best.name) } catch (_: Throwable) { best.score >= 0.85 }
        val old = !confident || mustConfirm
        if (RiskPolicy.shouldAsk(act, old, mode, always)) return Plan.Ask(best.name, best.number, act)
        if (!confident) return Plan.Clarify(listOf(best), RiskPolicy.whichOne(listOf(best.name)))
        return Plan.Send(best.name, best.number, act)
    }
    fun call(spoken: String, cands: List<ContactPick.Cand>, oldConfirm: Boolean = true,
             mode: RiskPolicy.Mode = RiskPolicy.mode, always: Set<RiskPolicy.Act> = RiskPolicy.always()): Plan {
        if (RiskPolicy.looksLikeNumber(spoken)) {
            val num = spoken.replace(" ", ""); val act = RiskPolicy.forCall(num, saved = false)
            return if (RiskPolicy.shouldAsk(act, act == RiskPolicy.Act.CALL_EMERGENCY, mode, always)) Plan.Ask(num, num, act) else Plan.Send(num, num, act)
        }
        val amb = ContactPick.ambiguous(cands)
        if (amb.size >= 2) return Plan.Clarify(amb, RiskPolicy.whichOne(amb.map { it.name }))
        val best = cands.filter { it.score >= 0.7 }.maxByOrNull { it.score } ?: return Plan.NotFound
        val act = RiskPolicy.forCall(best.number, saved = true)
        return if (RiskPolicy.shouldAsk(act, oldConfirm, mode, always)) Plan.Ask(best.name, best.number, act) else Plan.Send(best.name, best.number, act)
    }
}

/** Picks a contact from his answer to "kaun sa — A ya B?": "pehla"/"1"/"doosra"/a name part. null = not understood, -1 = cancel. */
object ContactAnswer {
    private val ORD = listOf(
        Regex("(?i)\\b(?:1|ek|pehla|pehle|pahla|pahle|first|one|पहला)\\b"), Regex("(?i)\\b(?:2|do|doosra|dusra|doosre|dusre|second|two|दूसरा)\\b"),
        Regex("(?i)\\b(?:3|teen|teesra|tisra|third|three|तीसरा)\\b"), Regex("(?i)\\b(?:4|char|chautha|fourth|four|चौथा)\\b"))
    fun pick(ans: String, names: List<String>): Int? {
        val a = ans.lowercase(java.util.Locale.ROOT).trim()
        if (Regex("^(?:nahi|nahin|no|cancel|rehne do|chhodo|mat|koi nahi)\\b").containsMatchIn(a)) return -1
        // a distinctive name word wins ("Verma wala")
        val words = a.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 3 }
        val hits = names.indices.filter { i -> val nw = names[i].lowercase(java.util.Locale.ROOT).split(" "); words.any { w -> nw.any { it == w } && names.count { n -> n.lowercase(java.util.Locale.ROOT).split(" ").contains(w) } == 1 } }
        if (hits.size == 1) return hits[0]
        ORD.forEachIndexed { i, r -> if (i < names.size && r.containsMatchIn(a)) return i }
        if (names.size == 1 && (WaSend.isYes(a) || (try { HfPolicy.answer(a) } catch (_: Throwable) { null }) == true)) return 0
        return null
    }
}
