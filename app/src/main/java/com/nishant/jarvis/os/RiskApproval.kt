package com.nishant.jarvis.os

import com.nishant.jarvis.HfPolicy
import com.nishant.jarvis.HfTools
import com.nishant.jarvis.RiskPolicy

/**
 * v1.70 RiskPolicy → ApprovalService. The phone's own "kam poochho" policy ([RiskPolicy]) classifies an action; this maps that class to
 * the Karen OS approval category, for work that runs WITHOUT him at the screen (KarenCore tasks / workflows). In the foreground nothing
 * changes: HandsFree keeps its one Haan/Nahi.
 *
 *  publish        ← public post / upload / comment ([RiskPolicy.Act.POST_PUBLIC])
 *  deploy         ← website / app going live (site_publish, "deploy", "production", "go live", Netlify / GitHub Pages)
 *  destructive    ← delete / uninstall / "sab bhool jao"
 *  credentials    ← security settings, app-lock, PIN / password / OTP / keys
 *  client_data_share ← anything that sends data out (share / draft / Drive / message / location / contact) while the workspace is a
 *                   client's, or words that say client data is being shared
 *  other          ← anything else his policy would have asked about (no one is there to say Haan, so it waits in the Inbox)
 *
 * Money is NOT a category here (his rule, 2026-12-09: no payment features in Karen). Payment / UPI / password words keep HfPolicy's
 * outright REFUSE — they are never queued, never approved, never run.
 */
object RiskApproval {
    sealed class Decision {
        /** Safe: runs without asking. */
        object Run : Decision()
        /** Waits in the Approval Inbox for his explicit Approve / Reject / Modify. */
        data class NeedsApproval(val action: ApprovalService.Action, val act: RiskPolicy.Act) : Decision()
        /** Never done by Karen on her own (payments, passwords, never-auto tools). */
        data class Refuse(val why: String) : Decision()
    }

    private val DEPLOY_TOOLS = setOf("site_publish")
    private val DEPLOY_W = Regex("(?i)\\b(?:deploy|deployment|production|prod release|go live|live kar(?:o|do| do)?|netlify|github pages|vercel|hosting pe daal|server pe daal)\\b")
    private val CLIENT_W = Regex("(?i)\\bclient(?:'s| ka| ki| ke)? (?:data|file|files|report|details|list|contacts?|info)\\b")
    private val CREDS_W = Regex("(?i)\\b(?:api key|token|password|passwd|secret key|credentials?|login details)\\b")

    /** Actions that send something out of the phone / to another person. */
    val OUTBOUND: Set<RiskPolicy.Act> = setOf(RiskPolicy.Act.SHARE_SHEET, RiskPolicy.Act.DRAFT, RiskPolicy.Act.DRIVE_SAVE, RiskPolicy.Act.POST_QUEUE,
        RiskPolicy.Act.MSG_SAVED, RiskPolicy.Act.MSG_UNSAVED, RiskPolicy.Act.MSG_GROUP, RiskPolicy.Act.MSG_MANY, RiskPolicy.Act.MSG_SECRET,
        RiskPolicy.Act.SHARE_LOCATION, RiskPolicy.Act.SHARE_CONTACT, RiskPolicy.Act.POST_PUBLIC)

    /** The fixed category of an action class (null = not one of the brief's categories). */
    fun category(act: RiskPolicy.Act, toolId: String = "", words: String = ""): ApprovalService.Action? = when (act) {
        RiskPolicy.Act.POST_PUBLIC -> if (toolId in DEPLOY_TOOLS || DEPLOY_W.containsMatchIn(words)) ApprovalService.Action.DEPLOY else ApprovalService.Action.PUBLISH
        RiskPolicy.Act.DELETE, RiskPolicy.Act.UNINSTALL -> ApprovalService.Action.DESTRUCTIVE
        RiskPolicy.Act.SECURITY, RiskPolicy.Act.MSG_SECRET -> ApprovalService.Action.CREDENTIALS
        else -> null
    }

    /**
     * The decision for one registry tool call made by Karen on her own.
     * [clientWorkspace] = the task's workspace is a client's (Phase 10 widens this; today the flag comes from `workspace.kind`).
     */
    fun forTool(t: HfTools.T, args: Map<String, String>, words: String = "", clientWorkspace: Boolean = false): Decision {
        val text = (args.filterKeys { !it.startsWith("_") }.values + words).joinToString(" ")
        // 1) never: HfPolicy's refuse list (payments / passwords / OTP / switching security off) and NEVER_AUTO tools
        val v = try { HfPolicy.verdict(t, args, HfPolicy.Ctx(locked = false, source = "karen_os", lockScreenOn = false), words) } catch (_: Throwable) { HfPolicy.Verdict.REFUSE }
        if (v == HfPolicy.Verdict.REFUSE) return Decision.Refuse("Ye kaam (paisa / password / security) Karen khud kabhi nahi karti — apne haath se karo.")
        val act = RiskPolicy.forTool(t.id, t.risk, args, words)
        if (act == RiskPolicy.Act.PAYMENT) return Decision.Refuse("Paise wale kaam Karen nahi karti.")
        // 2) the brief's categories
        category(act, t.id, text)?.let { return Decision.NeedsApproval(it, act) }
        if (DEPLOY_W.containsMatchIn(text) && t.risk != HfTools.Risk.SAFE) return Decision.NeedsApproval(ApprovalService.Action.DEPLOY, act)
        if (act in OUTBOUND && (clientWorkspace || CLIENT_W.containsMatchIn(text))) return Decision.NeedsApproval(ApprovalService.Action.CLIENT_DATA_SHARE, act)
        if (CREDS_W.containsMatchIn(text) && (act in OUTBOUND || t.risk != HfTools.Risk.SAFE)) return Decision.NeedsApproval(ApprovalService.Action.CREDENTIALS, act)
        // 3) anything his policy would ask about (in any mode) or the tool itself marks CONFIRM: nobody is there to say Haan → Inbox
        if (t.risk != HfTools.Risk.SAFE || RiskPolicy.tier(act, RiskPolicy.Mode.KAM) == RiskPolicy.Tier.ASK) return Decision.NeedsApproval(ApprovalService.Action.OTHER, act)
        return Decision.Run
    }
}
