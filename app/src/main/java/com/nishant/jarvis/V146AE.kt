package com.nishant.jarvis

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * v1.46 "AE" — FRIDAY auto edit integration fixes (his Oct 31 test: cuts OK, ZERO overlays, 480p, white cards).
 *  1. [ladder]: auto edit exports 1080x1920 by default; 720x1280 only after the 1080 stages really failed; never 480.
 *     Every fallback keeps stickers / zoom / overlays; a captions-only stage runs only when a richer stage failed
 *     for an overlay / frame-processing reason ([skip]).
 *  2. [noWhiteCards]: the full-screen white keyword / paper / screen cards are removed; each becomes a punch-in on his face.
 *  3. [applyV2]: V146FEdit.plan (Auto Edit v2) runs on the transcript words and its events become real ProEdl events
 *     the phone's ProPainter / AudioBed already draw and mix: sticker+logo → Sticker, code + cta → TextLayer,
 *     zoom → punches, sfx → SfxCue. The old edit is kept untouched if v2 throws.
 *  4. Layout rule: nothing above 15 % of the height, nothing on his face (v2 boxes + a padded face check here).
 */
object V146AE {
    const val TOP_MIN = 0.15f
    @Volatile var lastNote: String = ""

    // ------------------------------------------------------------------ 1. export ladder
    fun ladder(native: Int, want: Int = 0): List<ExportStage> {
        val top = if (want == 720) 720 else 1080           // Studio setting 720 is respected; auto (0) / 1080 = 1080
        val s = ArrayList<ExportStage>()
        s.add(ExportStage("S1-pro$top", top, OverlayLevel.FULL, grade = true, zoom = true, speed = true, audio = AudioRoute.TRACK))
        s.add(ExportStage("S2-nograde$top", top, OverlayLevel.FULL, grade = false, zoom = true, speed = true, audio = AudioRoute.REMUX))
        if (top > 720) {
            s.add(ExportStage("S3-pro720", 720, OverlayLevel.FULL, grade = true, zoom = true, speed = true, audio = AudioRoute.TRACK))
            s.add(ExportStage("S4-nograde720", 720, OverlayLevel.FULL, grade = false, zoom = true, speed = true, audio = AudioRoute.REMUX))
        }
        s.add(ExportStage("S5-nozoom720", 720, OverlayLevel.FULL, grade = false, zoom = false, speed = false, audio = AudioRoute.REMUX))
        s.add(ExportStage("S6-graphics720", 720, OverlayLevel.LIGHT, grade = false, zoom = true, speed = false, audio = AudioRoute.REMUX))
        s.add(ExportStage("S7-captions720", 720, OverlayLevel.CAPTIONS, grade = false, zoom = true, speed = false, audio = AudioRoute.REMUX))
        s.add(ExportStage("S8-cutonly720", 720, OverlayLevel.NONE, grade = false, zoom = false, speed = false, audio = AudioRoute.SOURCE))
        return s
    }

    private val OVERLAY_WHY = Regex("(?i)overlay|bitmap|texture|opengl|\\begl|glutil|gl ?error|glexception|shader|canvas|painter|outofmemory|\\boom\\b|frameprocess|timed? ?out|timeout|stuck")
    fun overlayReason(detail: String) = OVERLAY_WHY.containsMatchIn(detail)

    /** A stage that drops stickers/graphics runs only when an earlier attempt failed for an overlay reason. */
    fun skip(st: ExportStage, log: ExportLog): Boolean =
        (st.overlay == OverlayLevel.LIGHT || st.overlay == OverlayLevel.CAPTIONS) && !st.legacy &&
            log.attempts.none { !it.ok && it.stage != "audio" && overlayReason(it.detail) }

    /** "1080p, overlays: 6, zooms: 8, captions: 23" — what the winning stage actually carried. */
    fun resultLine(st: ExportStage, e: ProEdl): String {
        val ov = when (st.overlay) {
            OverlayLevel.FULL -> e.stickers.size + e.cards.size + e.layers.size + e.broll.size
            OverlayLevel.LIGHT -> e.stickers.size + e.cards.size + e.layers.size
            OverlayLevel.CAPTIONS, OverlayLevel.NONE -> 0
        }
        val z = if (st.zoom) e.punches.size else 0
        val caps = if (st.overlay == OverlayLevel.NONE) 0 else e.pages.size
        return "${st.width}p, overlays: $ov, zooms: $z, captions: $caps"
    }

    // ------------------------------------------------------------------ 2. no white filler cards
    val WHITE_KINDS = setOf("keyword", "paper", "screen")
    fun isWhite(c: Card) = c.kind in WHITE_KINDS

    fun noWhiteCards(e: ProEdl): ProEdl {
        val white = e.cards.filter(::isWhite)
        if (white.isEmpty()) return e
        val punches = e.punches.toMutableList()
        for (c in white) if (punches.none { abs(it - c.t) < 900 } && c.t < e.mainMs - 500) punches.add(c.t)
        val edges = white.flatMap { listOf(it.t, it.t + it.dur) }.toSet()
        val tr = e.transitions.filterNot { it.t in edges && e.broll.none { b -> b.t == it.t || b.t + b.dur == it.t } }
        return e.copy(cards = e.cards.filterNot(::isWhite), punches = punches.sorted(), transitions = tr)
    }

    // ------------------------------------------------------------------ 3. Auto Edit v2 → real render events
    private val ICON = mapOf("python" to "python", "java" to "code", "kotlin" to "app", "js" to "web", "cpp" to "code", "html" to "web",
        "youtube" to "youtube", "instagram" to "phone", "brain" to "brain", "ai" to "ai", "app" to "app", "job" to "money", "money" to "money",
        "ok" to "check", "up" to "chart", "go" to "rocket", "time" to "time", "x" to "cross", "secret" to "lock", "laptop" to "laptop",
        "phone" to "phone", "game" to "star", "web" to "web", "year" to "calendar", "code" to "code", "error" to "bug")
    private val SFX = mapOf("whoosh1" to "whoosh", "whoosh2" to "swoosh", "pop" to "pop", "ding" to "ding")
    const val STICKER = 0.15f
    const val LAYER_ID0 = 46_000

    fun box(n: NBox) = V146FEdit.Box(n.l, n.t, n.r, n.b)
    /** His face as drawn, with room for the 1.15x punch-ins and hair / chin. */
    fun safeFace(f: V146FEdit.Box) = V146FEdit.Box(f.l - 0.05f, f.t - 0.04f, f.r + 0.05f, f.b + 0.04f)
    fun stickerBox(s: Sticker): V146FEdit.Box { val hw = s.size / 2; val hh = hw * ProPainter.W / ProPainter.H; return V146FEdit.Box(s.x - hw, s.y - hh, s.x + hw, s.y + hh) }
    /** Text layer box (Anton is ~0.56 em per char on average; a little more is assumed). */
    fun layerBox(l: TextLayer): V146FEdit.Box {
        if (V148CodeCard.isCode(l)) return V148CodeCard.box(l)                        // v1.48: real code window
        val w = min(0.92f, l.text.length * l.size * 0.6f) / 2; val h = l.size * ProPainter.W / ProPainter.H * 0.75f
        return V146FEdit.Box(l.x - w, l.y - h, l.x + w, l.y + h)
    }

    fun upgrade(e0: ProEdl): ProEdl {
        val e1 = try { noWhiteCards(e0) } catch (_: Throwable) { e0 }
        return try { applyV2(e1) } catch (t: Throwable) { lastNote = "v2 skipped: ${t.javaClass.simpleName}"; e1 }
    }

    fun applyV2(e: ProEdl, faceDefault: V146FEdit.Box = V146FEdit.Box(0.28f, 0.16f, 0.72f, 0.50f)): ProEdl {
        if (CartoonShort.isOn(e.opt)) { lastNote = "v2 off (cartoon)"; return e }
        val ws = e.pages.flatMap { it.words }.sortedBy { it.s }.map { V146FEdit.W(it.text, it.s / 1000.0, it.e / 1000.0) }
        if (ws.size < 4) { lastNote = "v2 off (no transcript words)"; return e }
        val face = e.face?.let(::box) ?: faceDefault
        val bad = safeFace(face)
        val tl = V146FEdit.plan(ws, face)
        // v2 may move the hook line to the front; its events are mapped back to where that word really is in this edit
        fun back(t: Double): Long? {
            val sg = tl.segs.firstOrNull { t >= it.ts - 1e-6 && t < it.ts + it.len + 1e-6 } ?: return null
            return ((sg.a + (t - sg.ts)) * 1000).roundToLong()
        }
        val hookEnd = e.hook?.e ?: 0L
        val lastOk = e.mainMs - 800
        val stickers = e.stickers.toMutableList(); val layers = e.layers.toMutableList()
        val punches = e.punches.toMutableList(); val sfx = e.sfx.toMutableList()
        var nSt = 0; var nLay = 0; var nZ = 0; var nSfx = 0
        fun free(t: Long, d: Long) = e.cards.none { t < it.t + it.dur && it.t < t + d } && e.broll.none { it.mode != "pip" && t < it.t + it.dur && it.t < t + d }
        fun clear(b: V146FEdit.Box) = !b.hits(bad) && b.t >= TOP_MIN && b.b <= 0.97f && b.l >= 0f && b.r <= 1f &&
            !(b.t < V146FEdit.CAP_Y + 0.05f && b.b > V146FEdit.CAP_Y - 0.06f)             // never on the caption band
        for (ev in tl.events) {
            val t = back(ev.t) ?: continue
            val d = (ev.d * 1000).roundToLong()
            when (ev.type) {
                "sticker", "logo" -> {
                    if (t < hookEnd || t > lastOk || !free(t, d) || stickers.any { abs(it.t - t) < 1500 }) continue
                    val bx = ev.box ?: continue
                    val icon = ICON[ev.key] ?: Icons.forWord(ev.key) ?: "star"
                    var s = Sticker(t, d, icon, bx.cx, bx.cy, STICKER)
                    if (!clear(stickerBox(s))) {
                        val alt = place(face, bx.cx > face.cx, STICKER) ?: continue
                        s = s.copy(x = alt.first, y = alt.second)
                        if (!clear(stickerBox(s))) continue
                    }
                    stickers.add(s); nSt++
                }
                "code" -> {
                    // v1.48: a real dark code window (V148CodeCard) beside / below his face, never on it, never on the captions
                    if (t < hookEnd || t > lastOk || !free(t, d) || layers.any { abs(it.t - t) < 1500 }) continue
                    val bx = ev.box ?: continue
                    val l0 = V148CodeCard.layer(nLay, V148CodeCard.snippet(ev.key, ev.text), t, d, bx.cx, bx.cy)
                    val cb = V148CodeCard.box(l0)
                    val spots = listOf(bx.cx to bx.cy) + V148Layout.slots(e, face, cb.r - cb.l, cb.b - cb.t, bx.cx > face.cx)
                    val l = spots.map { (x, y) -> l0.copy(x = x, y = y) }.firstOrNull { clear(layerBox(it)) } ?: continue
                    layers.add(l); nLay++
                }
                "cta" -> {
                    if (e.endCard != null) continue
                    val txt0 = ev.text.replace(Regex("[^\\p{L}\\p{N} ,.!?'-]"), "").trim().uppercase(Locale.ROOT)
                    // v1.53 (his v1.52 export: "FOLLOW KARO, AUR AISE TIPS AAYENGE" was a tiny line at the bottom): only the first clause,
                    // at least caption size (≥ 0.085 W), above the Shorts/Reels buttons
                    val txt = txt0.split(',', '.', '!', '?').map { it.trim() }.firstOrNull { it.isNotEmpty() }?.take(16) ?: txt0.take(16)
                    val tt = min(t, e.mainMs - 400).coerceAtLeast(0)
                    val size = CtaSize.of(txt)
                    val l = TextLayer(LAYER_ID0 + 500, txt, tt, min(d, e.mainMs - tt).coerceAtLeast(600), 0.5f, 0.80f, size, V146FEdit.ORANGE, t = tt)
                    if (clear(layerBox(l))) { layers.add(l); nLay++ }
                }
                "zoom" -> if (e.opt.zoom > 0f && t >= hookEnd && t < e.mainMs - 500 && punches.none { abs(it - t) < 900 }) { punches.add(t); nZ++ }
                "sfx" -> SFX[ev.sfx]?.let { n -> if (e.opt.sfx && t < e.outMs && sfx.none { abs(it.t - t) < 250 }) { sfx.add(SfxCue(max(0L, t - 60), n, -17f)); nSfx++ } }
            }
            if (ev.sfx.isNotEmpty() && ev.type in setOf("sticker", "logo", "code", "cta")) SFX[ev.sfx]?.let { n ->
                if (e.opt.sfx && t < e.outMs && sfx.none { abs(it.t - t) < 250 }) { sfx.add(SfxCue(t, n, -16f)); nSfx++ } }
        }
        // his rule for every sticker in the edit (old planner's too): never on the face, never in the top 15 %
        val okSt = stickers.filter { val b = stickerBox(it); b.t >= TOP_MIN && !b.hits(face) }
        lastNote = "v2: +$nSt stickers, +$nLay cards, +$nZ zooms, +$nSfx sfx" + if (okSt.size < stickers.size) ", ${stickers.size - okSt.size} moved off" else ""
        // hook + captions sit under his chin (the drawn hook is centred on hookY, HOOK_H tall)
        val lay0 = e.layout
        val cap = max(lay0.capY, min(0.84f, face.b + 0.015f + ProLayout.CAP_H / 2))
        val hk = max(lay0.hookY, min(0.84f, face.b + 0.01f + ProLayout.HOOK_H / 2))
        val e2 = e.copy(layout = lay0.copy(capY = cap, hookY = hk), stickers = okSt.sortedBy { it.t }, layers = layers, punches = punches.sorted(), sfx = sfx.sortedBy { it.t })
        // v1.48: one layout pass — no two overlays (captions, stickers, code card, CTA, logos) overlap at the same time, none on his face
        return try { V148Layout.resolve(e2, face).also { lastNote += ", " + V148Layout.lastNote } } catch (_: Throwable) { e2 }
    }

    /** Beside the shoulders, then below the caption band (84–90 %). */
    fun place(face: V146FEdit.Box, right: Boolean, size: Float): Pair<Float, Float>? {
        val hw = size / 2; val hh = hw * ProPainter.W / ProPainter.H
        val bad = safeFace(face)
        val xs = listOf(if (right) 0.97f - hw else 0.03f + hw, if (right) 0.03f + hw else 0.97f - hw)
        val ys = listOf(max(TOP_MIN + hh, face.cy), max(TOP_MIN + hh, face.b), 0.87f)
        for (y in ys) for (x in xs) {
            val b = V146FEdit.Box(x - hw, y - hh, x + hw, y + hh)
            if (!b.hits(bad) && b.t >= TOP_MIN && !(b.t < V146FEdit.CAP_Y + 0.05f && b.b > V146FEdit.CAP_Y - 0.06f) && b.b <= 0.97f) return x to y
        }
        return null
    }
}
