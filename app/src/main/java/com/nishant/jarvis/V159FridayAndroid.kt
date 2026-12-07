package com.nishant.jarvis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.io.File

/** v1.59 FRIDAY trend radar — free keyless sources, 3 h cache (prefs), honest notes when a source is down. Blocking: worker thread. */
object TrendNet {
    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("friday_v159", Context.MODE_PRIVATE)
    private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"
    data class Out(val items: List<TrendRadar.Item>, val notes: List<String>, val cached: Boolean)

    fun cached(ctx: Context): List<TrendRadar.Item> = TrendRadar.decode(sp(ctx).getString("radar", null)).second

    fun items(ctx: Context, force: Boolean = false): Out {
        val now = System.currentTimeMillis()
        val (at, old) = TrendRadar.decode(sp(ctx).getString("radar", null))
        if (!force && TrendRadar.fresh(at, now) && old.isNotEmpty()) return Out(old, emptyList(), true)
        val notes = ArrayList<String>()
        fun get(name: String, url: String): String? = try { Net.getUa(url, UA) } catch (_: Throwable) { notes.add("$name nahi mila"); null }
        val gh = get("GitHub", TrendRadar.GITHUB_URL)?.let { TrendRadar.github(it) } ?: emptyList()
        val hn = get("Hacker News", TrendRadar.HN_URL)?.let { TrendRadar.hn(it) } ?: emptyList()
        val dv = get("dev.to", TrendRadar.DEVTO_URL)?.let { TrendRadar.devto(it) } ?: emptyList()
        val rd = TrendRadar.REDDIT_URLS.flatMap { u -> try { TrendRadar.reddit(Net.getUa(u, "android:com.nishant.jarvis:1.59")) } catch (_: Throwable) { emptyList() } }
        val news = try { TrendRadar.fromNews(StudioNet.signals(false).news) } catch (_: Throwable) { emptyList() }
        val merged = TrendRadar.merge(listOf(gh, hn, dv, rd, news), 8)
        if (merged.isEmpty()) return Out(old, notes + "net nahi mila — purani list", true)
        sp(ctx).edit().putString("radar", TrendRadar.encode(merged, now)).apply()
        return Out(merged, notes, false)
    }
}

/** v1.59 FRIDAY idea engine: 5 reel ideas a day (hook + angle). One AI call through the AI Brain when a key is set, else local. */
object ReelIdeaNet {
    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("friday_v159", Context.MODE_PRIVATE)
    private const val SYS = "You are Friday, a careful Instagram/YouTube content strategist. Reply with JSON only. Never invent analytics."
    fun today(ctx: Context, force: Boolean = false): List<ReelIdeas.ReelIdea> {
        val day = System.currentTimeMillis() / 86_400_000L
        if (!force && sp(ctx).getLong("ideas_day", -1) == day) decode(sp(ctx).getString("ideas", null)).takeIf { it.size >= 5 }?.let { return it }
        StudioStore.init(ctx)
        val sig = try { StudioNet.signals(force) } catch (_: Throwable) { null }
        val uploads = sig?.uploads ?: emptyList()
        val trends = try { TrendNet.items(ctx).items } catch (_: Throwable) { emptyList() }
        val local = ReelIdeas.local(uploads, trends, StudioStore.calendar.map { it.topic }, day.toInt())
        val niche = try { StudioChannels.byId(StudioStore.channels, StudioChannels.INSTA).niche } catch (_: Throwable) { "coding on phone" }
        val ai = if (try { ForgeEngine.hasKey() } catch (_: Throwable) { false }) try {
            ReelIdeas.parseAi(AiBrainRuntime.call(ctx, FreeAi.Role.CHAT, SYS, ReelIdeas.aiPrompt(uploads, trends, niche), 1500, { ReelIdeas.parseAi(it).size >= 3 }).text)
        } catch (_: Throwable) { emptyList() } else emptyList()
        val out = ReelIdeas.merge(ai, local)
        sp(ctx).edit().putLong("ideas_day", day).putString("ideas", encode(out)).apply()
        return out
    }
    private fun encode(l: List<ReelIdeas.ReelIdea>) = org.json.JSONArray().apply { l.forEach { put(org.json.JSONObject().put("h", it.hook).put("a", it.angle).put("t", it.topic).put("b", it.basedOn)) } }.toString()
    private fun decode(s: String?): List<ReelIdeas.ReelIdea> = try { val a = org.json.JSONArray(s ?: "[]")
        (0 until a.length()).map { a.getJSONObject(it) }.map { ReelIdeas.ReelIdea(it.optString("h"), it.optString("a"), it.optString("t"), it.optString("b")) } } catch (_: Exception) { emptyList() }
}

/**
 * v1.59 topic → faceless video, as an EXTENSION of the v1.32 Cartoon Short: research (Wikipedia, keyless) → script (AI Brain,
 * else an honest template) → voice (the existing EdgeTts engine) → a voice-only source video (SceneEncoder + SceneMusic, the
 * v1.15 reel encoder) → stock clips (v1.52 StockNet: his Pixabay key → Wikimedia) → the SAME headless EditRunner Cartoon Short
 * job (captions, presenter, icons, music, export, notification). No second pipeline.
 */
object FacelessVideo {
    private val main = Handler(Looper.getMainLooper())
    @Volatile var running = false; private set
    private const val UA = "Mozilla/5.0 (Linux; Android 14) Friday/1.59"

    fun start(ctx: Context, topic: String, status: (String) -> Unit, edit: (File, List<String>, String) -> Unit, fail: (String) -> Unit) {
        val app = ctx.applicationContext
        if (running) { fail("ek faceless video pehle se ban rahi hai"); return }
        running = true
        Thread {
            try {
                status("research")
                val research = try {
                    val title = FacelessPlan.wikiTitle(Net.getUa(FacelessPlan.wikiSearchUrl(topic), UA)) ?: topic
                    FacelessPlan.wikiExtract(Net.getUa(FacelessPlan.wikiSummaryUrl(title), UA))
                } catch (_: Throwable) { "" }
                status("script")
                val script = (if (try { ForgeEngine.hasKey() } catch (_: Throwable) { false }) try {
                    FacelessPlan.parse(AiBrainRuntime.call(app, FreeAi.Role.CHAT, "You are Friday, a faceless-reel scriptwriter. Reply with JSON only.", FacelessPlan.prompt(topic, research), 1500, { FacelessPlan.parse(it) != null }).text)
                } catch (_: Throwable) { null } else null) ?: FacelessPlan.offline(topic, research)
                status("voice")
                val dir = File(app.filesDir, "autoedit").apply { mkdirs() }
                val mp3 = File(dir, "v159_voice.mp3")
                val tts = EdgeTts.synth(script.text, EdgeTts.DEFAULT_VOICE, "+8%", "+0Hz", 8000, 30000)
                mp3.writeBytes(tts.mp3)
                val durMs = try { MediaMetadataRetriever().run { setDataSource(mp3.absolutePath); val d = extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull(); release(); d } } catch (_: Throwable) { null }
                    ?: tts.words.lastOrNull()?.let { it.offsetMs + it.durMs + 600L } ?: (script.seconds * 1000L)
                status("clips")
                val clips = ArrayList<String>()
                val key = try { Prefs.pixabayKey } catch (_: Throwable) { "" }
                val budget = longArrayOf(30L shl 20); val used = HashSet<String>()
                for (kw in script.keywords.take(3)) try {
                    val f = StockNet.find(kw, key, V152Stock.Http(), used)
                    f.clip?.let { c -> used.add(c.url); clips.add(V152Stock.download(app, c, budget).absolutePath) }
                } catch (_: Throwable) {}
                status("source")
                val silent = File(dir, "v159_frames.mp4"); val src = File(dir, "v159_src.mp4")
                val prm = SceneCamera.Params(720, 1280, 10, durMs / 1000.0 + 0.5, 2_000_000)
                val frame = presenterFrame(app, prm.width, prm.height)
                val enc = SceneEncoder(prm, silent)
                try { repeat(prm.frames) { enc.addFrame(frame) }; enc.finish() } catch (e: Throwable) { enc.cancel(); throw e }
                SceneMusic.mux(app, silent, Uri.fromFile(mp3), durMs, src) { out, err ->
                    running = false
                    if (out == null) fail("awaaz video mein nahi judi (${err ?: "export"})") else edit(out, clips, script.title)
                }
            } catch (e: Throwable) {
                running = false
                main.post { fail(when (e) { is EdgeTts.TtsError -> "awaaz nahi bani (net check karo)"; else -> (e.message ?: e.javaClass.simpleName).take(80) }) }
            }
        }.start()
    }

    /** The source picture is replaced by the Cartoon Short editor every frame; a plain teal frame with the presenter keeps decoders happy. */
    private fun presenterFrame(ctx: Context, w: Int, h: Int): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b); c.drawColor(Color.rgb(0x0A, 0x34, 0x3F))
        try { ctx.assets.open(CartoonShort.ASSET).use { BitmapFactory.decodeStream(it) }?.let { p -> val s = w * 0.9f / p.width; val pw = p.width * s; val ph = p.height * s
            c.drawBitmap(p, null, android.graphics.RectF((w - pw) / 2, (h - ph) / 2, (w + pw) / 2, (h + ph) / 2), null) } } catch (_: Throwable) {}
        return b
    }
}
