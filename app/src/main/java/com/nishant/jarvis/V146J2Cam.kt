package com.nishant.jarvis

import android.content.Context

/** v1.46 J2: the camera screen's vision seam (CameraVision.gemini) through the router. Gemini key → the old PowerPack walk first (unchanged); then Groq / OpenRouter. */
object V146J2Cam {
    private fun app(ctx: Context? = null): Context? = ctx ?: AppCtx.get() ?: try { Assistant.app } catch (_: Throwable) { null }
    private fun gem(): Boolean = try { Prefs.apiKey.isNotBlank() } catch (_: Throwable) { false }
    fun hasKey(ctx: Context?): Boolean = gem() || J2Vision.hasKey(app(ctx))
    fun ask(prompt: String, jpg: ByteArray): String {
        var first: NetError? = null
        if (gem()) { try { return PowerPack.vision(prompt, jpg, CameraPrompt.SYSTEM, 700) } catch (e: NetError) { first = e } }
        val ctx = app()
        val others = J2Vision.keys(ctx).filter { it.prov != "gemini" }
        if (others.isEmpty()) throw first ?: NetError(401, "no vision key")
        var last = J2Vision.Fail(0, "failed")
        for (k in others) try { return J2Vision.ask(ctx, prompt, jpg, CameraPrompt.SYSTEM, 700, only = k.prov).text } catch (e: J2Vision.Fail) { last = e }
        throw first ?: NetError(last.code, last.message ?: "vision")
    }
}
