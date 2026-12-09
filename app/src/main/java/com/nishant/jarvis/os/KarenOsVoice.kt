package com.nishant.jarvis.os

import android.content.Context
import android.content.Intent
import com.nishant.jarvis.Actions
import com.nishant.jarvis.Assistant
import com.nishant.jarvis.Err
import com.nishant.jarvis.RouteProbe
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * v1.69 Karen OS by voice (Hinglish / English). Pure [parse] (unit-tested, anchored phrases only so it never steals other
 * commands) + [handleVoice] hooked once into Assistant.handleText.
 *  "approvals dikhao" · "kya approve karna hai" → Approval Inbox
 *  "tasks dikhao" · "kaun se kaam chal rahe hain" → open tasks spoken + OS home
 *  "karen os kholo" · "business os kholo" → OS home
 *  "audit log dikhao" → Audit log
 *  "memory mein dhundo <x>" · "<x> memory mein dhundo" → searchable memory
 *  "<naam> workspace kholo" · "workspace badlo <naam>" · "naya workspace banao <naam>"
 *  "aaj ka business report" · "karen os report" → today's real OS numbers
 */
object KarenOsVoice {
    sealed class Cmd {
        object Inbox : Cmd(); object Tasks : Cmd(); object Home : Cmd(); object Audit : Cmd(); object Report : Cmd()
        data class MemorySearch(val query: String) : Cmd()
        data class SwitchWorkspace(val name: String) : Cmd()
        data class NewWorkspace(val name: String) : Cmd()
        /** v1.70 "approval 3 approve karo" / "reject 3" — his own explicit decision on ONE request (runs through HandsFree os_approvals). */
        data class Decide(val id: Long, val approve: Boolean) : Cmd()
    }

    private fun rx(p: String) = Regex(p, RegexOption.IGNORE_CASE)
    private const val SHOW = "(?:dikhao|dikha do|dikhaao|batao|bata do|kholo|khol do|check karo|open karo|open|show)"
    private val INBOX = listOf(
        rx("^(?:pending |meri |mere |saari |sari )?(?:approvals?|approval inbox|approval requests?)(?: list)?(?: $SHOW)?$"),
        rx("^(?:show |open )(?:my )?(?:pending )?approvals?(?: inbox)?$"),
        rx("^kya (?:kya )?approve karna hai$"), rx("^kitne approvals? (?:pending )?(?:hain|hai|baaki hain)$"))
    private val TASKS = listOf(
        rx("^(?:karen os |os |background |saare |sare |mere )?tasks? $SHOW$"), rx("^(?:show |open )(?:my )?(?:running )?tasks$"),
        rx("^kaun ?se kaam chal rahe (?:hain|hai)$"), rx("^kaam ka status(?: $SHOW)?$"), rx("^background (?:mein |me )?kya chal raha (?:hai|h)$"))
    private val HOME = listOf(rx("^(?:karen os|business os|os dashboard|karen dashboard|business dashboard)(?: $SHOW)?$"), rx("^open (?:karen|business) os$"))
    private val AUDIT = listOf(rx("^(?:audit log|audit logs|karen ki activity|activity log)(?: $SHOW)?$"), rx("^(?:show |open )(?:the )?audit log$"))
    private val REPORT = listOf(rx("^aaj ka (?:business |os )?report(?: $SHOW| do| sunao)?$"), rx("^karen os report(?: $SHOW| sunao)?$"), rx("^(?:today'?s|daily) (?:business |os )?report$"))
    private val MEM = listOf(
        rx("^(?:memory|yaadon|yaadein|yaad) (?:mein|me|mai|se) (?:dhundo|dhoondo|dhoondho|search karo|khojo|nikalo) (.{2,80})$"),
        rx("^(.{2,80}?) (?:memory|yaadon) (?:mein|me|mai) (?:dhundo|dhoondo|dhoondho|search karo|khojo)$"),
        rx("^search (?:my )?memory (?:for )?(.{2,80})$"))
    private val SWITCH = listOf(
        rx("^(.{2,40}?) workspace (?:kholo|khol do|pe jao|par jao|switch karo|chalao|chuno)$"),
        rx("^workspace (?:badlo|switch karo|change karo) (?:to )?(.{2,40})$"), rx("^switch (?:to )?(.{2,40}?) workspace$"))
    private const val YESW = "approve|approved|accept|manzoor|allow"
    private const val NOW_ = "reject|rejected|deny|mana|na ?manzoor"
    private const val DO = "(?: karo| kar do| kardo| kar de| please)?"
    private val DECIDE = listOf(
        rx("^approval (?:number |no\\.? |#)?(\\d{1,6}) (?:ko )?($YESW|$NOW_)$DO$"),
        rx("^($YESW|$NOW_)(?: karo| kar do)? (?:approval |request )?(?:number |no\\.? |#)?(\\d{1,6})$"),
        rx("^(\\d{1,6}) (?:number )?(?:wala |wali |waala )?approval (?:ko )?($YESW|$NOW_)$DO$"))
    private val NEW = listOf(rx("^naya workspace (?:banao|bana do|banaao) (.{2,40})$"), rx("^(.{2,40}?) (?:naam ka )?naya workspace (?:banao|bana do)$"), rx("^create (?:a )?workspace (?:called )?(.{2,40})$"))

    fun parse(text0: String): Cmd? {
        val t = text0.trim().trimEnd('?', '.', '!', '।').replace(Regex("\\s+"), " ").replace(Regex("^(?:hey karen|ok karen|karen)(?![,\\s]+(?:os|dashboard|ki activity)\\b)[,\\s]+", RegexOption.IGNORE_CASE), "")
        if (t.length < 4 || t.length > 120) return null
        if (INBOX.any { it.matches(t) }) return Cmd.Inbox
        for (r in DECIDE) r.matchEntire(t)?.let { m ->
            val g = m.groupValues.drop(1)
            val num = g.first { it.all(Char::isDigit) }.toLong(); val verb = g.first { !it.all(Char::isDigit) }.lowercase(Locale.ROOT)
            return Cmd.Decide(num, Regex("^(?:$YESW)$").matches(verb))
        }
        if (TASKS.any { it.matches(t) }) return Cmd.Tasks
        if (HOME.any { it.matches(t) }) return Cmd.Home
        if (AUDIT.any { it.matches(t) }) return Cmd.Audit
        if (REPORT.any { it.matches(t) }) return Cmd.Report
        for (r in MEM) r.matchEntire(t)?.let { return Cmd.MemorySearch(it.groupValues[1].trim()) }
        for (r in NEW) r.matchEntire(t)?.let { return Cmd.NewWorkspace(it.groupValues[1].trim()) }
        for (r in SWITCH) r.matchEntire(t)?.let { m -> val n = m.groupValues[1].trim(); if (n.lowercase(Locale.ROOT) !in setOf("naya", "new", "ek")) return Cmd.SwitchWorkspace(n) }
        return null
    }

    /** Today's OS numbers — only real counts from the db. */
    fun report(db: KarenDb, workspaceId: Long, wsName: String): String {
        val since = KarenAi.startOfDay(KarenDb.now())
        val done = AuditLog.countSince(db, since, "task_done", workspaceId)
        val failed = AuditLog.countSince(db, since, "task_failed", workspaceId)
        val open = KarenCore.tasks(db, workspaceId, open = true).size
        val appr = ApprovalService.pendingCount(db, workspaceId)
        val ai = KarenAi.usageToday(db, workspaceId)
        return "$wsName — aaj: $done kaam pure, $failed fail, $open abhi khule, $appr approval pending, $ai AI calls. " +
            "Downloads, revenue aur traffic jaise business numbers abhi connected nahi hain (Phase 2 mein aayenge)."
    }

    fun handleVoice(ctx: Context, text: String): Boolean {
        val cmd = parse(text) ?: return false
        if (cmd is Cmd.Decide) return false   // v1.70: HandsFree's os_approvals takes it (policy Haan/Nahi + his-own-words check)
        RouteProbe.hit("tool", "karen_os")
        try {
            val db = KarenOs.db(ctx)
            val ws = WorkspaceService.current(ctx, db)
            when (cmd) {
                Cmd.Inbox -> { Assistant.say(ApprovalService.speak(ApprovalService.pending(db, ws.id))); Actions.launch(Intent(ctx, ApprovalInboxActivity::class.java)) }
                Cmd.Tasks -> { Assistant.say(KarenCore.speak(KarenCore.tasks(db, ws.id, open = true))); Actions.launch(Intent(ctx, OsHomeActivity::class.java)) }
                Cmd.Home -> { Assistant.say("Karen OS khol diya — ${ws.name} workspace."); Actions.launch(Intent(ctx, OsHomeActivity::class.java)) }
                Cmd.Audit -> { Assistant.say("Audit log khol diya. Har AI call, task aur approval yahan likha hai."); Actions.launch(Intent(ctx, AuditLogActivity::class.java)) }
                Cmd.Report -> Assistant.say(report(db, ws.id, ws.name))
                is Cmd.MemorySearch -> {
                    KarenOs.executor.execute {
                        val said = try { KarenOs.syncLongMemory(db); MemoryService.speak(cmd.query, MemoryService.search(db, ws.id, cmd.query, 3)) } catch (e: Throwable) { Err.log("KarenOsVoice", e); "Memory search nahi chal paayi: ${e.javaClass.simpleName}" }
                        Assistant.say(said)
                    }
                }
                is Cmd.SwitchWorkspace -> {
                    val w = WorkspaceService.match(db, cmd.name)
                    if (w == null) Assistant.say("\"${cmd.name}\" naam ka workspace nahi mila. Bolo: naya workspace banao ${cmd.name}.")
                    else { WorkspaceService.switchTo(ctx, db, w.id); Assistant.say("Ab ${w.name} workspace chal raha hai.") }
                }
                is Cmd.NewWorkspace -> try {
                    val w = WorkspaceService.create(db, cmd.name); WorkspaceService.switchTo(ctx, db, w.id)
                    Assistant.say("${w.name} workspace ban gaya aur wahi chalu hai.")
                } catch (e: WorkspaceService.Invalid) { Assistant.say(e.message ?: "Workspace nahi ban paaya.") }
                is Cmd.Decide -> {}
            }
        } catch (e: Throwable) {
            Err.log("KarenOsVoice", e)
            Assistant.say("Karen OS mein dikkat aayi: ${e.javaClass.simpleName}. Audit log mein dekh sakte ho.")
        }
        return true
    }

    val TIME: SimpleDateFormat get() = SimpleDateFormat("d MMM, h:mm a", Locale.ENGLISH)
    fun fmt(t: Long): String = TIME.format(Date(t))
}
