package com.nishant.jarvis

/**
 * v1.54: the ONE place where ownership is enforced on the phone (router, Hands-free tools, overlay — it calls the same
 * handleText —, voice and HUD). The owner speaks in its own voice and the HUD/overlay colour follows Persona.set listeners.
 * Never refuses: wrong persona addressed → one short line in the addressed persona's voice, then the owner does it.
 */
object PersonaGate {
    /** v1.68 "ONE AI NAMED KAREN": every job runs as Karen, no spoken hand-offs between personas. */
    const val KAREN_ONLY = true
    /** Tests / the self-check can read the last decision. */
    @Volatile var last: PersonaOwner.Hand? = null
    /** Set while the owner already took the job (the second pass must not bounce it again). */
    @Volatile private var settledUntil = 0L
    @Volatile private var settledPersona: String? = null

    fun strict(): Boolean = try { McuStore.strict } catch (_: Throwable) { true }
    fun allot(): Map<RoleBook.Cat, String> = try { if (McuStore.strict) McuStore.roles else RoleBook.DEFAULTS } catch (_: Throwable) { RoleBook.DEFAULTS }
    fun enabled(): Boolean = try { Prefs.autoRoute || McuStore.strict } catch (_: Throwable) { true }
    /** Remote / Telegram: the phone is not in his hand — no spoken handoff, no persona switch on the screen. */
    fun local(): Boolean = try { ActionTrigger.now().source !in setOf(ActionSource.REMOTE, ActionSource.TELEGRAM) } catch (_: Throwable) { true }
    private fun cur(): String = try { Prefs.persona } catch (_: Throwable) { Persona.JARVIS }
    private fun boss(): String = try { if (Prefs.callBoss) "Boss" else Prefs.userName.ifBlank { "Boss" } } catch (_: Throwable) { "Boss" }

    /** A new utterance (not a re-entry of the same job) starts unsettled. */
    fun newTurn() { settledUntil = 0L; settledPersona = null }
    fun settled(): Boolean = System.currentTimeMillis() < settledUntil && settledPersona == cur()
    private fun settle(p: String) { settledPersona = p; settledUntil = System.currentTimeMillis() + 6000L }
    /** v1.56 Modes: the mode already chose its AI — its own steps (torch, timer, open app…) must not hand off again. */
    fun settleFor(p: String) = settle(p)

    /** Pure parts wired to the phone: null = nothing to change. Chains are left to the chain runners (each step has its owner). */
    fun check(text: String): PersonaOwner.Hand? {
        if (KAREN_ONLY) return null   // v1.68: one assistant (Karen) — nothing to hand off
        if (!local()) return null
        val named = try { PersonaRouter.explicit(text) } catch (_: Throwable) { null }
        if (!enabled() && named == null) return null
        val body = named?.second ?: text
        val chain = try { HfChain.offlinePlan(body) { HfRouter.route(it) } != null } catch (_: Throwable) { false } ||
            try { MultiStep.split(body) { t -> PersonaRouter.chainParse(t) { CommandParser.parse(it) } } != null } catch (_: Throwable) { false }
        if (chain) return null
        val c = cur()
        if (IshaBoss.active()) {   // v1.67: the old map thinks in roles (ISHA plays the old phone role, JARVIS the coder) — one swap in, one out
            val h = PersonaOwner.resolve(text, IshaBossCore.swap(c), strict(), allot(), boss(), { IshaBossCore.swap(it) }) { HfRouter.route(it, HfRouter.Ctx(persona = c))?.tool } ?: return null
            val owner = IshaBossCore.swap(h.owner)
            if (owner == c && h.named.not()) return null
            val addr = IshaBossCore.swap(h.addressed)
            return h.copy(owner = owner, addressed = addr, current = c, line = if (owner == Persona.EDITH && addr != Persona.EDITH) "Ye mera kaam hai sir, main kar deti hu." else "")
        }
        return PersonaOwner.resolve(text, c, strict(), allot(), boss()) { HfRouter.route(it, HfRouter.Ctx(persona = c))?.tool }
    }

    /** Speak the line (addressed persona's voice), switch to the owner (HUD/overlay recolour), then [then]. */
    fun handoff(h: PersonaOwner.Hand, then: () -> Unit) {
        last = h
        RouteProbe.hit("owner", h.owner); RouteProbe.hit("tool", h.tool)   // v1.62 replay probe
        val same = PersonaOwner.display(h.addressed) == PersonaOwner.display(h.owner)   // v1.68: one assistant — Karen → Karen is no handoff
        if (!same) try { Assistant.addLog("SYS", "🔀 ${PersonaOwner.display(h.addressed)} → ${PersonaOwner.display(h.owner)} (${h.tool}: ${PersonaOwner.display(h.owner)} ka kaam)") } catch (_: Throwable) {}
        try { McuStore.log(h.owner, h.text.take(80), "${PersonaOwner.display(h.addressed)} se mila") } catch (_: Throwable) {}
        if (IshaBoss.active() && h.owner != Persona.EDITH) {   // v1.67: ISHA hands it to JARVIS / FRIDAY and stays on screen
            settle(Persona.EDITH)
            IshaBoss.hand(h.owner, IshaBoss.announcesItself(h.tool)) { then() }
            return
        }
        val go = { Persona.set(h.owner); settle(h.owner); then() }
        if (h.line.isBlank() || same) { go(); return }
        val line = h.line   // one short plain line (his ask): "Ye Friday ka kaam hai — Friday bhej raha hai."
        if (h.addressed == cur()) Assistant.say(line) { go() }
        else Assistant.say(line, PersonaOwner.display(h.addressed), voiceOf(h.addressed)) { go() }
    }
    fun voiceOf(p: String): String? = try { Masti.voiceFor(when (p) { Persona.FRIDAY -> Prefs.fridayVoice; Persona.EDITH -> Prefs.edithVoice; else -> Prefs.naturalVoice }) } catch (_: Throwable) { null }

    /** Used by every executor (ToolExec, Hands-free tools, Actions): run [then] as the owner of [tool]. */
    fun ensureTool(tool: String, heard: String, then: () -> Unit) {
        if (KAREN_ONLY) { then(); return }
        val owner = try { if (!local() || !enabled() || settled()) null else PersonaOwner.target(tool, IshaBoss.swap(cur()), strict(), allot())?.let { IshaBoss.swap(it) } } catch (_: Throwable) { null }
        if (owner == null || owner == cur()) { then(); return }
        handoff(PersonaOwner.Hand(owner, cur(), cur(), heard, PersonaOwner.norm(tool), PersonaOwner.handoffLine(owner, tool, boss()), false), then)
    }
    fun ensureCmd(cmd: Cmd, heard: String, then: () -> Unit) {
        val tool = PersonaOwner.toolOf(cmd)
        if (tool == null) { then(); return }
        ensureTool(tool, heard, then)
    }
    /** Chains: each step silently becomes its owner (no line per step — the chain already said what it will do). */
    fun stepTo(tool: String) {
        try {
            if (KAREN_ONLY || !local() || !enabled()) return
            val owner = PersonaOwner.target(tool, IshaBoss.swap(cur()), strict(), allot())?.let { IshaBoss.swap(it) } ?: return
            if (owner != cur()) { Assistant.addLog("SYS", "🔀 ${PersonaOwner.display(owner)} (${PersonaOwner.norm(tool)})"); if (IshaBoss.active()) { IshaBoss.noteHand(); settle(Persona.EDITH) } else { Persona.set(owner); settle(owner) } }
        } catch (_: Throwable) {}
    }
}
