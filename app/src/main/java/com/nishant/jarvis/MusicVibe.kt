package com.nishant.jarvis

/**
 * v1.58 — his Nov 2 5:37 AM ask: "songs aise chalne chaiye ki jis type ka song chala hai usi type ke songs aage chalte rahe,
 * baar baar badlne ki jaroorat na pade". Endless same-vibe autoplay:
 *  - when ≤ [LOW] songs are left after the current one, JARVIS appends more of the same type by itself;
 *  - source 1: YouTube Music's own radio of the song playing now (= same vibe), source 2: the radio of the vibe's seed
 *    (the song he asked for), source 3: a search on the seed's singer / title ("<artist> songs");
 *  - nothing he played recently (history), nothing already in the queue, nothing he said "pasand nahi" to;
 *  - a new song / singer he asks for = a new queue = a new vibe ([MusicQueue.start] sets [MusicQueue.vibe]); a refill that
 *    was still running for the old vibe is thrown away ([Gate]).
 * Pure logic (unit-tested). Android glue: [MusicPlayer.maybeRefill].
 */
object MusicVibe {
    /** Extend when this many (or fewer) songs are left after the current one. */
    const val LOW = 2
    /** Songs appended per refill. */
    const val BATCH = 12

    /** Setting "Same type ke gaane chalte raho" (default ON). */
    fun enabled(): Boolean = try { Prefs.musicSameVibe } catch (_: Throwable) { true }

    /** Repeat ALL / ONE loops his own list; otherwise top up at ≤ [LOW] left. */
    fun needsMore(q: MusicQueue): Boolean = q.current != null && q.repeat == Repeat.OFF && q.remaining() <= LOW

    /** The song that set the vibe: the one he asked for (falls back to the first song). */
    fun seedOf(q: MusicQueue): Track? = q.items.firstOrNull { it.key == q.vibe } ?: q.items.firstOrNull()

    /** "Arijit Singh, Shreya Ghoshal" / "Arijit Singh & Pritam" → "Arijit Singh". */
    fun mainArtist(a: String): String = a.split(Regex("\\s*(?:,|&| and | x | feat\\.? | ft\\.? |\\|)\\s*", RegexOption.IGNORE_CASE)).map { it.trim() }
        .firstOrNull { it.isNotBlank() && !it.equals("Various Artists", true) && !Regex("(?i)^[\\d.]+[KMB]? (?:views|plays)$").matches(it) }.orEmpty()

    /** Search used when no radio is available (phone song, radio empty / offline radio). */
    fun fallbackQuery(seed: Track?): String? {
        if (seed == null) return null
        val a = mainArtist(seed.artist)
        if (a.isNotBlank()) return "$a songs"
        val t = seed.title.replace(Regex("\\(.*?\\)|\\[.*?]|(?i)official|video|lyrics?|audio|full song"), " ").replace(Regex("\\s+"), " ").trim()
        return if (t.isBlank()) null else "$t jaise gaane"
    }

    /** Candidates → what may join the queue: same-vibe songs he has not just heard, not already queued, not disliked. */
    fun pick(cands: List<Track>, st: MusicState, q: MusicQueue = st.queue, n: Int = BATCH): List<Track> {
        val queued = q.items.map { it.key }.toSet(); val bad = st.disliked.toSet(); val played = st.history.map { it.key }.toSet()
        val ok = cands.distinctBy { it.key }.filter { it.key !in queued && it.key !in bad && (it.durSec == 0 || it.durSec in 75..900) && it.title.isNotBlank() }
        val fresh = ok.filter { it.key !in played }
        // he has heard everything on offer → better an old favourite of the same vibe than silence
        return (fresh.ifEmpty { ok }).take(n)
    }

    /**
     * One refill, synchronously (called off the main thread): radio of the current song → radio of the seed → search.
     * [radio] / [search] are the network calls (fakes in tests).
     */
    fun extend(q: MusicQueue, st: MusicState, radio: (String) -> List<Track>, search: (String) -> List<Track>): List<Track> {
        val cur = q.current ?: return emptyList()
        val seed = seedOf(q)
        val tried = HashSet<String>()
        for (id in listOfNotNull(cur.takeIf { it.source == "yt" }?.id, seed?.takeIf { it.source == "yt" }?.id)) {
            if (!tried.add(id)) continue
            val p = pick(try { radio(id) } catch (_: Throwable) { emptyList() }, st, q)
            if (p.isNotEmpty()) return p
        }
        for (qs in listOfNotNull(fallbackQuery(seed), fallbackQuery(cur)).distinct()) {
            val p = pick(try { search(qs) } catch (_: Throwable) { emptyList() }, st, q)
            if (p.isNotEmpty()) return p
        }
        return emptyList()
    }

    /** A refill belongs to the vibe it started for; a new song / singer in between makes it stale. */
    class Gate {
        @Volatile var gen = 0; private set
        fun reset(): Int = ++gen
        fun current(g: Int, startedFor: String, q: MusicQueue): Boolean = g == gen && q.vibe == startedFor
    }
}
