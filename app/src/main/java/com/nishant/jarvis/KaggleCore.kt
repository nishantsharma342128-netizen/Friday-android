package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject

/**
 * v1.48 ☁️ "Kaggle se edit" — PURE parts. His own free Kaggle T4 notebook (JARVIS_Kaggle_PhotoEdit.ipynb) runs FLUX.1 Kontext
 * behind a gradio share link and posts that link to ntfy.sh/<code> (JSON in the ntfy "message"). JARVIS reads the newest one,
 * checks it is live, and calls the same /gradio_api/call/infer API as the HF Space. Contract: files/v146_plan/V148_KAGGLE.md.
 */
data class KaggleLive(val url: String, val status: String, val ts: Long, val until: Long, val engine: String, val edits: Int, val idleStopMin: Int)

object KaggleCore {
    /** Baked into his notebook (cell ⚙️ SETTINGS, JARVIS_CODE) — same value here, so he never types it. */
    const val DEFAULT_CODE = "jvz2efuz77c7me"
    const val APP = "jarvis-kaggle-edit"
    const val STALE_S = 20 * 60L          // notebook heartbeats every 15 min
    const val NOTEBOOKS_URL = "https://www.kaggle.com/code"
    private val CODE_RX = Regex("^jv[a-z2-7]{12}$")

    fun valid(code: String?) = code != null && CODE_RX.matches(code)
    /** Accepts "jvabc…", " JVABC… ", "ntfy.sh/jvabc…", "https://ntfy.sh/jvabc…". */
    fun normalize(raw: String?): String? {
        val s = (raw ?: "").trim().lowercase().substringAfterLast('/').substringBefore('?').trim()
        return s.takeIf { valid(it) }
    }
    fun pollUrl(base: String, code: String) = "${base.trimEnd('/')}/$code/json?poll=1&since=12h"

    /** ntfy JSON lines → newest JARVIS message (any status), or null. Bad lines / other apps are skipped. */
    fun parseNtfy(text: String): KaggleLive? {
        var best: KaggleLive? = null
        for (line in text.lineSequence()) {
            val l = line.trim(); if (!l.startsWith("{")) continue
            val o = try { JSONObject(l) } catch (_: Exception) { continue }
            if (o.optString("event") != "message") continue
            val m = try { JSONObject(o.optString("message")) } catch (_: Exception) { continue }
            if (m.optString("app") != APP || m.optInt("v") != 1) continue
            val url = m.optString("url").trimEnd('/')
            if (!url.startsWith("https://") && !url.startsWith("http://127.0.0.1")) continue   // 127.0.0.1 = unit-test mock only
            val k = KaggleLive(url, m.optString("status"), m.optLong("ts"), m.optLong("until"), m.optString("engine"), m.optInt("edits"), m.optInt("idle_stop_min", 45))
            if (best == null || k.ts >= best.ts) best = k
        }
        return best
    }
    fun usable(k: KaggleLive?, nowS: Long): Boolean = k != null && k.status == "ready" && nowS - k.ts in -120..STALE_S && (k.until == 0L || nowS < k.until)

    fun host(u: String) = u.substringAfter("://").substringBefore('/').substringBefore('?').lowercase()
    /** File URL from the SSE; rebuilt on the base host if a relay put another host in it. */
    fun fixUrl(base: String, url: String?, path: String?): String? = when {
        url != null && url.startsWith("http") && host(url) == host(base) -> url
        path != null && path.isNotBlank() -> "${base.trimEnd('/')}/gradio_api/file=$path"
        else -> url
    }
    /** Same order as the HF Space /infer: (input_image, prompt, seed, randomize_seed, guidance_scale, steps). steps ≥ 24 = ~1 MP "Best", less = ~0.5 MP "Fast". */
    fun callBody(path: String, prompt: String, steps: Int = 28): JSONObject =
        JSONObject().put("data", JSONArray().put(GradioEditApi.file(path)).put(prompt).put(0).put(true).put(2.5).put(steps.coerceIn(4, 40)))

    class Done(val url: String?, val path: String?, val error: String?)
    fun parseDone(sse: String): Done {
        var ev: String? = null
        for (raw in sse.lines()) {
            val line = raw.trim()
            if (line.startsWith("event:")) ev = line.substringAfter("event:").trim()
            else if (line.startsWith("data:")) {
                val d = line.substringAfter("data:").trim()
                if (ev == "complete") return try {
                    val first = JSONArray(d).get(0)
                    val o = first as? JSONObject ?: (first as? JSONArray)?.optJSONObject(0)
                    if (o == null) Done(null, null, "no file") else Done(o.optString("url").takeIf { it.isNotBlank() }, o.optString("path").takeIf { it.isNotBlank() }, null)
                } catch (_: Exception) { Done(null, null, "bad reply") }
                if (ev == "error") return Done(null, null, if (d == "null" || d.isBlank()) "notebook error" else try { JSONObject(d).optString("error", d) } catch (_: Exception) { d }.take(200))
            }
        }
        return Done(null, null, "no result")
    }
    fun parseStatus(sse: String): JSONObject? {
        var ev: String? = null
        for (raw in sse.lines()) {
            val line = raw.trim()
            if (line.startsWith("event:")) ev = line.substringAfter("event:").trim()
            else if (line.startsWith("data:") && ev == "complete") return try { JSONArray(line.substringAfter("data:").trim()).optJSONObject(0) } catch (_: Exception) { null }
        }
        return null
    }

    /** Provider order: Kaggle first when he has a code and is online; asked-for Kaggle keeps HF as the safety net. */
    fun plan(base: List<AiProv>, online: Boolean, hasCode: Boolean, forced: AiProv?): List<AiProv> = when {
        !online -> base
        forced == AiProv.KAGGLE -> if (hasCode) listOf(AiProv.KAGGLE, AiProv.HF, AiProv.OFFLINE) else listOf(AiProv.HF, AiProv.OFFLINE)
        forced != null -> base
        hasCode -> listOf(AiProv.KAGGLE) + base.filter { it != AiProv.KAGGLE }
        else -> base
    }
    fun forced(p: String?): AiProv? = when (p?.trim()?.lowercase()) {
        "kaggle", "kagel", "kaagle" -> AiProv.KAGGLE; "hf", "huggingface", "hugging face" -> AiProv.HF; "gemini" -> AiProv.GEMINI; "offline" -> AiProv.OFFLINE; else -> null
    }

    fun minsLeft(k: KaggleLive, nowS: Long) = if (k.until > 0) ((k.until - nowS) / 60).coerceAtLeast(0) else -1
}

object KaggleSay {
    const val CHECKING = "☁️ Kaggle GPU: check…"
    const val LIVE = "☁️ Kaggle GPU: live ✅"
    const val OFF = "☁️ Kaggle GPU: off"
    const val NO_CODE = "☁️ Kaggle GPU: code nahi"
    const val HOW = "Kaggle pe apna 'Friday Kaggle PhotoEdit' notebook kholo → Save Version → 'Save & Run All' (ya Run All). ~10 min mein Friday khud link pakad lega."
    const val OFF_FORCED = "☁️ Kaggle notebook abhi band hai, isliye free HF se kiya. " + HOW
    const val FAILED = "☁️ Kaggle se edit nahi hua"
    fun live(k: KaggleLive, nowS: Long): String {
        val m = KaggleCore.minsLeft(k, nowS)
        return "☁️ Kaggle GPU chalu hai ✅ (${k.engine.ifBlank { "FLUX Kontext" }}, ${k.edits} edits" + (if (m >= 0) ", max ${m / 60}h ${m % 60}m aur" else "") + "). ${k.idleStopMin} min koi edit nahi to khud band. Bolo: \"kaggle se photo shocked kar\"."
    }
    fun off(k: KaggleLive?) = "☁️ Kaggle notebook band hai" + (if (k?.status == "stopped") " (khud band hua, GPU ghante bache)" else "") + ". " + HOW
    fun done(ms: Long) = "Kaggle GPU, ${ms / 1000}s"
}
