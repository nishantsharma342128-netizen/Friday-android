package com.nishant.jarvis

import android.content.Context
import android.view.View
import android.widget.LinearLayout

/** v1.14.1 Masti mode settings rows: one master switch + a toggle per persona (shared by Settings, Power Pack, Voices). */
object MastiUi {
    val FLAVOUR = mapOf(
        Persona.JARVIS to ("😎" to "Friday: swag + witty banter (Tony Stark style)"),
        Persona.FRIDAY to ("😏" to "Friday: thodi flirty + teasing"),
        Persona.EDITH to ("🤓" to "Friday: nerdy-flirty coder girl"))

    fun personaRow(ctx: Context, p: String): View {
        val (emoji, label) = FLAVOUR.getValue(p)
        return UiKit.toggleRow(ctx, emoji, "$label — Masti mode", "PG-13, kaam pehle, masti saath. Awaaz thodi warm (+5%).", Prefs.mastiFor(p)) { Prefs.setMastiFor(p, it) }
    }

    fun block(ctx: Context): View = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        val per = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; visibility = if (Prefs.mastiAll) View.VISIBLE else View.GONE }
        addView(UiKit.toggleRow(ctx, "😏", "Masti mode (teeno AI)", "Master switch. OFF = sab normal, serious mode.", Prefs.mastiAll) { Prefs.mastiAll = it; per.visibility = if (it) View.VISIBLE else View.GONE })
        for (p in listOf(Persona.JARVIS, Persona.FRIDAY, Persona.EDITH)) per.addView(personaRow(ctx, p))
        addView(per)
    }
}
