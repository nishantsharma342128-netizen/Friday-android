package com.nishant.jarvis

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/*
 * v1.8 FRIDAY smart cut planner (pure, unit-tested on Nishant's real audio).
 *
 * Why it exists: v1.7 turned his 64 s talking-head clip into an 8 s edit. Silence detection alone keeps 51 s of that
 * clip; the 8 s were exactly its first four speech spans, i.e. something truncated the timeline at ~12 s
 * (transcript-range clamp on short/odd Gemini timings, or a short audio decode). This planner never trusts one signal
 * to delete speech:
 *  - audio the phone could not decode is KEPT (unknown != silence);
 *  - transcript timings must agree with the audio before they may trim anything (else captions are re-spread
 *    over the detected speech and cutting uses audio only);
 *  - retakes are cut only when confident (>=4 matching content words, short gap, bounded length);
 *  - a safety floor: the edit never keeps < 60 % of detected speech unless the user chose "deep cut";
 *  - the user's own restore/remove choices (timeline) are applied last and always win.
 */

enum class CutKind(val label: String, val icon: String) {
    PAUSE("pause", "⏸"), RETAKE("retake", "🔁"), FILLER("umm", "💬"), HEAD("shuru: setup/khamoshi", "⏮"),
    TAIL("aakhri khamoshi", "⏭"), USER("tumne hataya", "✋"), TRIM("trim", "✂️"),
    /** v1.10: he looked away from the camera (no speech) */
    LOOKAWAY("camera se nazar hati", "👀"),
    /** v1.10: sound that is not his speech (tap, phone handling, rustle) */
    NOISE("setup / awaaz", "🔧")
}

/** One timeline piece over the source: kept or cut (with the reason). */
data class CutSeg(val s: Long, val e: Long, val keep: Boolean, val kind: CutKind?, val user: Boolean = false) { val len get() = e - s }

data class CutStats(
    val sourceMs: Long, val audioMs: Long, val speechMs: Long, val keptMs: Long,
    val pauses: Int, val pauseMs: Long, val retakes: Int, val retakeMs: Long, val fillers: Int, val fillerMs: Long,
    val userCuts: Int, val userRestores: Int,
    val words: Int, val wordsFrom: Long, val wordsTo: Long, val transcriptOk: Boolean, val transcriptWhy: String,
    val floorHit: Boolean, val audioPadded: Boolean,
    /** v1.10: joins in the edit (each gets an audio crossfade), audio-only retakes, look-away + setup/noise cuts, face samples */
    val joins: Int = 0, val audioRetakes: Int = 0, val lookAways: Int = 0, val noiseCuts: Int = 0, val faceSamples: Int = -1,
    val cutEngine: String = "v1.8",
    /** v1.11: how Gemini's word times were repaired ("rescaled x0.62 +0.3s fit 0.90" / "aligned (per sentence) fit 0.71"), raw range */
    val transcriptFix: String = "", val rawFrom: Long = 0, val rawTo: Long = 0,
    /** v1.51: abandoned / restarted sentences cut (counted inside [retakes]). */
    val abandoned: Int = 0,
) {
    /** "64s → 47s · 12 pauses · 2 retakes" */
    fun headline(): String {
        val parts = ArrayList<String>()
        parts.add("${sec(sourceMs)} → ${sec(keptMs)}")
        parts.add("$pauses pause${if (pauses == 1) "" else "s"} hataye")
        if (retakes > 0) parts.add("$retakes retake")
        if (lookAways > 0) parts.add("$lookAways nazar-hati")
        if (fillers > 0) parts.add("$fillers umm")
        if (userCuts + userRestores > 0) parts.add("aapke $userCuts cut / $userRestores wapas")
        return parts.joinToString(" · ")
    }

    /** One line for the copyable report. */
    fun reportLine(): String = "Plan: src ${sec1(sourceMs)} audio ${sec1(audioMs)}${if (audioPadded) "(tail kept)" else ""} speech ${sec1(speechMs)} -> kept ${sec1(keptMs)} " +
        "(${pct(keptMs, speechMs)}% of speech) | pauses $pauses/${sec1(pauseMs)} retakes $retakes/${sec1(retakeMs)} umm $fillers/${sec1(fillerMs)} user -$userCuts +$userRestores | " +
        "transcript ${if (words == 0) "none" else if (transcriptFix.isNotEmpty()) "${words}w ${sec1(rawFrom)}-${sec1(rawTo)} $transcriptFix -> ${sec1(wordsFrom)}-${sec1(wordsTo)} ${if (transcriptOk) "ok" else "IGNORED: $transcriptWhy"}" else "${words}w ${sec1(wordsFrom)}-${sec1(wordsTo)} ${if (transcriptOk) "ok" else "IGNORED: $transcriptWhy"}"}" +
        (if (floorHit) " | SAFETY FLOOR: aggressive cuts undone" else "") +
        " | cuts $cutEngine: joins $joins xfade ${AudioMaster.XFADE_MS}ms, retake(audio) $audioRetakes, adhoori line $abandoned, look-away $lookAways, setup/noise $noiseCuts, face ${if (faceSamples < 0) "off" else "${faceSamples} samples"}"

    companion object {
        fun sec(ms: Long) = "${ms / 1000}s"
        fun sec1(ms: Long) = "%.1fs".format(java.util.Locale.US, ms / 1000.0)
        fun pct(a: Long, b: Long) = if (b <= 0) 100 else (a * 100 / b).toInt()
    }
}

data class CutPlan(val keep: List<Span>, val segs: List<CutSeg>, val stats: CutStats, val words: List<Word>) {
    /** Compact per-cut list for the report: "0.9-3.0 pause, 5.6-8.7 retake, …" (max [n]). */
    fun cutList(n: Int = 40): String {
        val cuts = segs.filter { !it.keep && it.len >= 80 }
        val sb = StringBuilder()
        for ((i, c) in cuts.withIndex()) {
            if (i >= n) { sb.append(" …+${cuts.size - n}"); break }
            if (i > 0) sb.append(", ")
            sb.append("%.1f-%.1f %s".format(java.util.Locale.US, c.s / 1000.0, c.e / 1000.0, c.kind?.label ?: "cut"))
        }
        return sb.toString()
    }
}

object SmartCut {
    const val FLOOR = 0.60f
    const val MAX_RETAKE_MS = 9_000L
    const val MAX_RETAKE_SHARE = 0.30f
    /** v1.51: abandoned sentences may take at most this share of the speech (on top of the retakes). */
    const val MAX_ABANDONED_SHARE = 0.15f
    const val MAX_FILLER_MS = 1_500L

    // ------------------------------------------------------------ span algebra
    fun union(a: List<Span>): List<Span> {
        val s = a.filter { it.e > it.s }.sortedBy { it.s }
        val out = ArrayList<Span>()
        for (x in s) { val l = out.lastOrNull(); if (l != null && x.s <= l.e) out[out.size - 1] = Span(l.s, max(l.e, x.e)) else out.add(x) }
        return out
    }
    fun total(a: List<Span>) = a.sumOf { it.len }
    fun subtract(keep: List<Span>, cuts: List<Span>, minLen: Long = 80): List<Span> = Retakes.subtract(keep, union(cuts)).filter { it.len >= minLen }
    fun overlap(a: Span, b: List<Span>): Long = b.sumOf { max(0L, min(a.e, it.e) - max(a.s, it.s)) }
    fun clip(a: List<Span>, lo: Long, hi: Long) = a.mapNotNull { val s = max(it.s, lo); val e = min(it.e, hi); if (e > s) Span(s, e) else null }

    /** Audio the decoder did not deliver (phone decoders sometimes stop early) is kept, never treated as silence. */
    fun withUndecodedTail(speech: List<Span>, audioMs: Long, sourceMs: Long): Pair<List<Span>, Boolean> {
        if (sourceMs <= 0 || audioMs >= sourceMs - 1200) return speech to false
        val from = max(0L, audioMs - 400)
        return union(clip(speech, 0, from) + Span(from, sourceMs)) to true
    }

    // ------------------------------------------------------------ transcript sanity
    /** null when the transcript timings agree with the detected speech; else the reason they are not trusted. */
    fun transcriptProblem(words: List<Word>, speech: List<Span>, sourceMs: Long): String? {
        if (words.isEmpty()) return "empty"
        if (speech.isEmpty()) return null
        val sp0 = speech.first().s; val sp1 = speech.last().e
        val spDur = max(1L, sp1 - sp0)
        val w0 = words.first().s; val w1 = words.maxOf { it.e }
        val slack = max(3_000L, spDur / 6)
        if (w1 > sourceMs + 1500) return "times past clip end"
        if (w1 < sp1 - slack) return "ends at ${CutStats.sec1(w1)} but speech runs to ${CutStats.sec1(sp1)}"
        if (w0 > sp0 + slack) return "starts at ${CutStats.sec1(w0)} but speech starts ${CutStats.sec1(sp0)}"
        // most words should sit on detected speech (+-400 ms)
        val padded = speech.map { Span(it.s - 400, it.e + 400) }
        val onSpeech = words.count { w -> val m = (w.s + w.e) / 2; padded.any { m >= it.s && m <= it.e } }
        if (onSpeech < words.size * 0.6f) return "only $onSpeech/${words.size} words on speech"
        return null
    }

    /**
     * Words whose times cannot be trusted are re-spread over the detected speech in order (keeps captions in sync
     * with the voice instead of drifting/compressed). Phrase boundaries are preserved.
     */
    fun respread(words: List<Word>, speech: List<Span>): List<Word> {
        if (words.isEmpty() || speech.isEmpty()) return words
        val spTotal = total(speech).toDouble()
        val weights = words.map { (it.text.length + 2).toDouble() }
        val wTotal = weights.sum()
        fun at(frac: Double): Long {
            var left = frac * spTotal
            for (sp in speech) { if (left <= sp.len) return sp.s + left.toLong(); left -= sp.len }
            return speech.last().e
        }
        var acc = 0.0
        return words.mapIndexed { i, w ->
            val s = at(acc / wTotal); acc += weights[i]; val e = at(acc / wTotal)
            w.copy(s = s, e = max(e, s + 60))
        }
    }

    // ------------------------------------------------------------ retakes (confident only)
    private val STOP = setOf("hai", "hain", "ki", "ka", "ke", "ko", "se", "me", "mein", "to", "toh", "na", "ne", "ek", "aur", "the", "a", "is", "of", "and",
        "है", "हैं", "की", "का", "के", "को", "से", "में", "तो", "ना", "ने", "एक", "और")

    fun confidentRetakes(words: List<Word>, minRun: Int = 4): List<Span> {
        val n = words.map { Transcript.norm(it.text) }
        val cuts = ArrayList<Span>()
        var i = 0
        while (i < n.size) {
            var found = -1
            for (len in minOf(8, n.size - i) downTo minRun) {
                val seq = n.subList(i, i + len)
                if (seq.any { it.isEmpty() }) continue
                if (seq.count { it !in STOP && it.length >= 2 } < 3) continue        // need >= 3 content words
                for (j in (i + len)..minOf(n.size - len, i + len + 18)) { if (n.subList(j, j + len) == seq) { found = j; break } }
                if (found >= 0) break
            }
            if (found >= 0) {
                // a retake restarts the sentence: cut from the first take's phrase start to the second take's phrase start
                fun phraseStart(k: Int, floor: Int): Int { var p = k; while (p > floor && k - p < 4 && !words[p - 1].phraseEnd) p--; return if (p == 0 || words[p - 1].phraseEnd) p else k }
                val a = phraseStart(i, 0)
                val b = phraseStart(found, i + 1).let { if (words[it].s - words[a].s > MAX_RETAKE_MS) found else it }
                val s = max(0L, words[a].s - 150); val e = words[b].s - 60
                if (e > s && e - s <= MAX_RETAKE_MS) { cuts.add(Span(s, e)); i = found; continue }
            }
            i++
        }
        return cuts
    }

    fun fillers(words: List<Word>, ai: List<Span>): List<Span> =
        Fillers.find(words, ai.filter { it.len in 1..MAX_FILLER_MS }).filter { it.len in 1..MAX_FILLER_MS }

    // ------------------------------------------------------------ the plan
    fun plan(speech0: List<Span>, sourceMs: Long, audioMs: Long, words0: List<Word>, aiFillers: List<Span>, o: ProOptions,
             audio: CutAudio? = null, facing: FacingTrack? = null, fit: TranscriptFit.Result? = null): CutPlan {
        val total = max(sourceMs, 1L)
        val (speech, padded) = withUndecodedTail(speech0, audioMs, total)
        val speechMs = total(speech)
        val problem = transcriptProblem(words0, speech, total)?.let { p -> fit?.takeIf { it.mode == TranscriptFit.Mode.IGNORED }?.reason ?: p }
        val trusted = problem == null
        val words = if (trusted || words0.isEmpty()) words0 else respread(words0, speech)

        // v1.10: speech = voiced phrases (not every noise above the floor), starting on his first real on-camera phrase
        val ph = if (audio != null && o.cutPauses) audio.phrases else emptyList()
        val usePh = ph.size >= 1 && audio != null
        var phUsed = ph
        var headCut = emptyList<Span>()
        val base: List<Span> = if (usePh) {
            val i0 = CutPolish.firstRealPhrase(ph, facing)
            val i1 = max(i0, CutPolish.lastRealPhrase(ph, facing))
            val allCore = ph.sumOf { it.coreMs }
            val dropped = ph.take(i0).sumOf { it.coreMs } + ph.drop(i1 + 1).sumOf { it.coreMs }
            if (dropped <= allCore * 0.25f) phUsed = ph.subList(i0, i1 + 1)
            val pieces = withUndecodedTail(CutPolish.speechPieces(audio!!, total, o.padMs, o.minSilenceMs, phUsed), audioMs, total).first
            if (pieces.isNotEmpty() && phUsed !== ph && i0 > 0) headCut = listOf(Span(0, pieces.first().s))
            pieces.ifEmpty { if (o.cutPauses && speech.isNotEmpty()) speech else listOf(Span(0, total)) }
        } else if (o.cutPauses && speech.isNotEmpty()) speech else listOf(Span(0, total))
        var keep = base
        var retakeCuts = emptyList<Span>(); var fillerCuts = emptyList<Span>(); var headTail = emptyList<Span>()
        var lookCuts = emptyList<Span>()
        var audioRetakes = 0
        var abandoned = 0
        if (o.cutPauses && o.removeRetakes) {
            val rc = ArrayList<Span>()
            if (trusted && words.isNotEmpty()) rc.addAll(confidentRetakes(words))
            // v1.10: retakes from the audio alone (no transcript needed): cut take 1 from its head pad to take 2's head pad
            if (usePh) {
                fun headOf(core: Span): Long {
                    val p = phUsed.firstOrNull { it.core == core } ?: ph.first { it.core == core }
                    return CutPolish.quietest(audio!!.pcm, p.ext.s - 120, p.ext.s - CutPolish.HEAD_PAD_MIN)
                }
                for (h in AudioRetakes.find(audio!!)) {
                    val c = Span(max(0L, headOf(h.first)), headOf(h.second))
                    if (c.len <= 0 || c.len > MAX_RETAKE_MS) continue
                    if (rc.any { overlap(it, listOf(c)) * 2 >= min(it.len, c.len) }) continue
                    rc.add(c); audioRetakes++
                }
            }
            retakeCuts = union(rc)
            if (total(retakeCuts) > speechMs * MAX_RETAKE_SHARE) { retakeCuts = emptyList(); audioRetakes = 0 }
            // v1.51: abandoned / restarted sentences ("…website ka backend banane ke liye … website ka use" → the clean
            // "us website ka backend aapko hi banana padega"): their own bucket + cap, so they never void the retake cuts
            if (words.isNotEmpty() && (trusted || fit?.mode == TranscriptFit.Mode.RESCALED || fit?.mode == TranscriptFit.Mode.ALIGNED)) {
                val ab = Abandoned.find(words).filter { c -> o.forceKeep.none { it.s < c.e && c.s < it.e } }
                val fresh = union(ab).filter { c -> overlap(c, retakeCuts) * 2 < c.len }
                if (fresh.isNotEmpty() && total(fresh) <= speechMs * MAX_ABANDONED_SHARE) { abandoned = fresh.size; retakeCuts = union(retakeCuts + fresh) }
            }
            keep = subtract(keep, retakeCuts)
        }
        if (o.cutPauses && usePh) {
            lookCuts = CutPolish.lookAwayCuts(facing, phUsed)
            if (total(lookCuts) > speechMs * 0.15f) lookCuts = emptyList()
            keep = subtract(keep, lookCuts)
        }
        if (o.cutPauses && trusted && words.isNotEmpty()) {
            if (o.removeFillers) {
                val f1 = fillers(words, aiFillers)
                fillerCuts = union(f1 + V148Cuts.safe(words))                       // v1.48: Auto Edit v2 ums / stutters / restarts, word-safe
                if (total(fillerCuts) > speechMs * 0.10f) fillerCuts = f1
                if (total(fillerCuts) > speechMs * 0.10f) fillerCuts = emptyList()
                keep = subtract(keep, fillerCuts)
            }
            // head / tail noise outside the spoken words (only if it removes little speech)
            val a = words.first().s - 250; val b = words.maxOf { it.e } + 350
            val clipped = clip(keep, a, b)
            if (total(keep) - total(clipped) <= speechMs * 0.12f) { headTail = listOf(Span(0, max(0, a)), Span(b, total)); keep = clipped.filter { it.len >= 80 } }
        }
        keep = EdlBuilder.trimOut(keep, o.trimStartMs, o.trimEndMs)
        var noiseDrops = emptyList<Span>()
        if (usePh) {
            // v1.10: every join in a valley with word-safe pads; no micro-stutter fragments
            keep = CutPolish.bridgeSmallGaps(CutPolish.snapBoundaries(keep, audio!!, total))
            val (k2, dr) = CutPolish.mergeFragments(keep, phUsed)
            keep = k2; noiseDrops = dr
        } else keep = keep.filter { it.len >= 250 }      // no 100 ms slivers between two cuts (they read as a flash)

        // safety floor: never lose more than 40 % of detected speech without the user's say-so
        var floorHit = false
        if (o.cutPauses && !o.deepCut && speechMs > 0 && total(keep) < speechMs * FLOOR) {
            floorHit = true
            retakeCuts = emptyList(); fillerCuts = emptyList(); headTail = emptyList(); lookCuts = emptyList(); audioRetakes = 0
            keep = EdlBuilder.trimOut(base, o.trimStartMs, o.trimEndMs)
            if (total(keep) < speechMs * FLOOR) keep = if (o.cutPauses && speech.isNotEmpty()) speech else listOf(Span(0, total))
            if (total(keep) < speechMs * FLOOR) keep = listOf(Span(0, total))
        }
        // v1.27 real jump cuts: voiced-speech VAD; every pause longer than the strength's max gap goes, lead/tail non-speech goes
        if (o.cutPauses && audio != null && audio.pcm.isNotEmpty()) {
            val jp = JumpCut.fromPcm(audio.pcm, audio.rate, total, CutStrength.of(o.cutStrength), if (trusted) words0 else emptyList())
            val planned = keep
            keep = JumpCut.settle(JumpCut.tighten(planned, jp), planned, audio.db20, CutPolish.wordThreshold(audio.db20))
        }
        // v1.53: FRIDAY's own reel cuts (repeats / stutters / weak lead) — before his timeline choices, which still win
        if (o.autoCut.isNotEmpty()) keep = subtract(keep, o.autoCut)
        // the user's timeline choices win
        val autoKeep = keep
        if (o.forceKeep.isNotEmpty()) keep = union(keep + clip(o.forceKeep, 0, total))
        if (o.forceCut.isNotEmpty()) keep = subtract(keep, o.forceCut)
        if (keep.isEmpty()) keep = listOf(Span(0, min(total, 1000)))

        // timeline segments + reasons
        val cores = ph.map { it.core }
        val segs = ArrayList<CutSeg>()
        var cur = 0L
        fun reason(c: Span): CutKind = when {
            o.forceCut.any { overlap(c, listOf(it)) * 2 >= c.len } -> CutKind.USER
            overlap(c, retakeCuts) * 2 >= c.len -> CutKind.RETAKE
            overlap(c, o.autoCut) * 2 >= c.len -> CutKind.RETAKE      // v1.53: was mislabelled "tumne hataya"
            overlap(c, lookCuts) * 2 >= c.len -> CutKind.LOOKAWAY
            overlap(c, fillerCuts) * 2 >= c.len -> CutKind.FILLER
            (o.trimStartMs > 0 && c.s == 0L) || (o.trimEndMs > 0 && c.e >= total) -> CutKind.TRIM
            c.s == 0L && (overlap(c, speech) == 0L || headCut.isNotEmpty() || usePh) -> CutKind.HEAD
            c.e >= total && (overlap(c, speech) == 0L || usePh) -> CutKind.TAIL
            overlap(c, headTail) * 2 >= c.len && overlap(c, speech) > 0 -> if (c.s < total / 2) CutKind.HEAD else CutKind.TAIL
            usePh && overlap(c, noiseDrops) * 2 >= c.len -> CutKind.NOISE
            usePh && overlap(c, speech) * 3 >= c.len && overlap(c, cores) == 0L && c.len >= 400 -> CutKind.NOISE
            else -> CutKind.PAUSE
        }
        // a cut gap can hold several reasons (head silence + a retake): split it at the retake/filler/user edges
        fun addCut(g: Span) {
            val edges = sortedSetOf(g.s, g.e)
            for (c in retakeCuts + fillerCuts + lookCuts + o.forceCut + o.autoCut) for (x in listOf(c.s, c.e)) if (x > g.s && x < g.e) edges.add(x)
            val pts = edges.toList()
            for (i in 0 until pts.size - 1) {
                val sp = Span(pts[i], pts[i + 1]); val kind = reason(sp)
                val last = segs.lastOrNull()
                if (last != null && !last.keep && last.kind == kind && last.e == sp.s) segs[segs.size - 1] = last.copy(e = sp.e) else segs.add(CutSeg(sp.s, sp.e, false, kind))
            }
        }
        for (k in keep) {
            if (k.s > cur) addCut(Span(cur, k.s))
            segs.add(CutSeg(k.s, k.e, true, null, user = overlap(k, autoKeep) * 2 < k.len))
            cur = k.e
        }
        if (cur < total) addCut(Span(cur, total))
        val cutSegs = segs.filter { !it.keep }
        fun cnt(k: CutKind) = cutSegs.count { it.kind == k }
        fun ms(k: CutKind) = cutSegs.filter { it.kind == k }.sumOf { it.len }
        val stats = CutStats(total, audioMs, speechMs, total(keep),
            cnt(CutKind.PAUSE), ms(CutKind.PAUSE), cnt(CutKind.RETAKE), ms(CutKind.RETAKE), cnt(CutKind.FILLER), ms(CutKind.FILLER),
            o.forceCut.size, o.forceKeep.size,
            words0.size, words0.firstOrNull()?.s ?: 0, words0.maxOfOrNull { it.e } ?: 0, trusted, problem ?: "", floorHit, padded,
            joins = max(0, keep.size - 1), audioRetakes = audioRetakes, lookAways = cnt(CutKind.LOOKAWAY),
            noiseCuts = cnt(CutKind.NOISE) + cnt(CutKind.HEAD), faceSamples = facing?.samples?.size ?: -1,
            cutEngine = if (usePh) "v1.10" else "v1.8",
            transcriptFix = fit?.takeIf { it.mode == TranscriptFit.Mode.RESCALED || it.mode == TranscriptFit.Mode.ALIGNED }?.note() ?: "",
            rawFrom = fit?.rawFrom ?: 0, rawTo = fit?.rawTo ?: 0, abandoned = abandoned)
        return CutPlan(keep, segs, stats, words)
    }

    /** Toggle one timeline piece: a kept piece becomes a user cut, a cut piece is restored. */
    fun toggle(o: ProOptions, seg: CutSeg): ProOptions {
        val sp = Span(seg.s, seg.e)
        return if (seg.keep) {
            o.copy(forceKeep = o.forceKeep.filter { overlap(it, listOf(sp)) == 0L }, forceCut = union(o.forceCut + sp))
        } else {
            o.copy(forceCut = o.forceCut.filter { overlap(it, listOf(sp)) == 0L }, forceKeep = union(o.forceKeep + sp))
        }
    }
}

/**
 * v1.8 B-roll without a Gemini plan: keyword slots from the transcript (Hinglish/Hindi tech words -> simple English
 * stock queries). Returns source-time slots; ProBuilder maps them to the edit and spaces them.
 */
object BrollKeywords {
    private val MAP: List<Pair<Regex, String>> = listOf(
        "python|पाइथन" to "python code screen",
        "\\bai\\b|artificial|एआई|\\bml\\b|machine" to "artificial intelligence robot",
        "app|ऐप|android|एंड्रॉयड" to "mobile app development",
        "web|website|वेबसाइट|html|javascript" to "web developer laptop",
        "coding|code|कोड|कोडिंग|programming|programmer|developer" to "programmer coding laptop",
        "job|जॉब|naukri|नौकरी|salary|सैलरी|placement" to "job interview office",
        "college|कॉलेज|b\\.?tech|बीटेक|engineering|student|स्टूडेंट" to "college students campus",
        "saal|साल|year|time|टाइम|waqt|वक्त" to "hourglass time",
        "skill|स्किल|learn|सीख" to "learning study desk",
        "focus|फोकस|goal|target" to "focus target goal",
        "project|प्रोजेक्ट|build|बनाने" to "team project laptop",
        "technology|टेक्नोलॉजी|tech" to "technology circuit",
        "money|paisa|पैसा|पैसे|earn" to "money cash counting",
        "growth|ग्रोथ|success|सक्सेस" to "business growth chart",
        "galti|गलती|mistake|barbaad|बर्बाद" to "stressed student",
        "subscribe|सब्सक्राइब|channel|चैनल" to "subscribe button phone",
    ).map { Regex(it.first, RegexOption.IGNORE_CASE) to it.second }

    fun queryFor(word: String): String? = MAP.firstOrNull { it.first.containsMatchIn(word) }?.second

    /** Up to [max] (source ms, query) slots, >= [gapMs] apart, never in the first 3 s, distinct queries. */
    fun slots(words: List<Word>, max: Int = 3, gapMs: Long = 7000, durMs: Long = 2000): List<AiBroll> {
        // specific tech words first (MAP order = priority), then spaced out in time
        val cands = words.filter { it.s >= 3000 }.mapNotNull { w -> val i = MAP.indexOfFirst { it.first.containsMatchIn(w.text) }; if (i < 0) null else Triple(i, w.s, MAP[i].second) }
        val out = ArrayList<AiBroll>()
        val used = HashSet<String>()
        for ((_, t, q) in cands.sortedWith(compareBy({ it.first }, { it.second }))) {
            if (out.size >= max) break
            if (q in used || out.any { abs(it.tMs - t) < gapMs }) continue
            used.add(q); out.add(AiBroll(t, durMs, q))
        }
        return out.sortedBy { it.tMs }
    }
}

/** Downmix + box-filter resample to 16 kHz mono (pure; used by the decode retry path). */
object Pcm16 {
    fun toMono16k(inter: ShortArray, rate: Int, ch: Int): ShortArray {
        val c = max(1, ch)
        val frames = inter.size / c
        if (frames == 0 || rate <= 0) return ShortArray(0)
        val outN = (frames.toLong() * 16000 / rate).toInt()
        val out = ShortArray(outN)
        val step = rate / 16000.0
        for (k in 0 until outN) {
            val a = (k * step).toInt(); val b = min(frames, max(a + 1, ((k + 1) * step).toInt()))
            var acc = 0L
            for (f in a until b) { var m = 0; for (j in 0 until c) m += inter[f * c + j]; acc += m / c }
            out[k] = (acc / (b - a)).toInt().coerceIn(-32768, 32767).toShort()
        }
        return out
    }
}
