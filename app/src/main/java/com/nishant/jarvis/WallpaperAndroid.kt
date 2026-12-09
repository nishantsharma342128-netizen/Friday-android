package com.nishant.jarvis

import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** v1.31 wallpaper storage: history, live mode, low-power, Pollinations rate gap. */
object WallStore {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("jarvis_wall", Context.MODE_PRIVATE)
    fun dir(ctx: Context) = File(ctx.filesDir, "wallpapers").apply { mkdirs() }
    fun history(ctx: Context) = WallHistory.parse(sp(ctx).getString("history", null))
    fun saveHistory(ctx: Context, l: List<WallEntry>) { sp(ctx).edit().putString("history", WallHistory.dump(l)).apply(); try { HomeBus.changed() } catch (_: Throwable) {} }
    fun lastPollAt(ctx: Context) = sp(ctx).getLong("poll_at", 0L)
    fun setPollAt(ctx: Context, t: Long) { sp(ctx).edit().putLong("poll_at", t).apply() }
    fun liveMode(ctx: Context): String = sp(ctx).getString("live_mode", "hud") ?: "hud"
    fun lowPower(ctx: Context) = sp(ctx).getBoolean("low_power", true)
    fun setLowPower(ctx: Context, on: Boolean) { sp(ctx).edit().putBoolean("low_power", on).putInt("ver", version(ctx) + 1).apply() }
    fun version(ctx: Context) = sp(ctx).getInt("ver", 0)
    fun setLive(ctx: Context, mode: String) { sp(ctx).edit().putString("live_mode", mode).putInt("ver", version(ctx) + 1).apply() }
    fun videoFile(ctx: Context) = File(dir(ctx), "live_video.mp4")
    fun depthDir(ctx: Context) = File(dir(ctx), "depth").apply { mkdirs() }
    fun lastImage(ctx: Context): File? = history(ctx).lastOrNull { it.kind == "image" }?.let { File(it.path) }?.takeIf { it.isFile }
}

/** Generates 2–4 unique previews for a [WallSpec]: Pollinations flux (best, 1 per 45 s) + AI Horde (2 more in parallel), offline art when both fail. */
object WallGen {
    data class Preview(val id: String, val file: File, val source: String, val prompt: String)
    @Volatile var getBytes: (String, Int) -> Net.Bytes = { u, t -> Net.getBytes(u, t) }
    @Volatile var postHorde: (String, JSONObject) -> String = { u, b -> Net.postJson(u, b, mapOf("apikey" to WallSources.HORDE_ANON, "Client-Agent" to "jarvis-android:1.31:nishant"), 30_000) }
    @Volatile var getText: (String) -> String = { u -> Net.get(u) }
    @Volatile var sleep: (Long) -> Unit = { Thread.sleep(it) }

    fun size(ctx: Context): Pair<Int, Int> {
        val dm = ctx.resources.displayMetrics
        val w = dm.widthPixels.coerceIn(540, 1440); val h = dm.heightPixels.coerceIn(960, 3200)
        return if (h > w) w to h else 720 to 1600
    }

    /** Optional prompt polish with his own key (never required). */
    fun polish(spec: WallSpec): WallSpec {
        if (Prefs.apiKey.isBlank() || spec.surprise) return spec
        return try { WallPrompt.aiParse(com.nishant.jarvis.os.KarenAi.raw("wallpaperandroid", WallPrompt.aiSystem(), spec.source, listOf("gemini-flash-lite-latest") + Prefs.FALLBACK_MODELS, maxTokens = 300, temperature = 0.4, thinking = null), spec) } catch (_: Exception) { spec }
    }

    /** Runs on a background thread. [onPreview] fires as each image lands; [onDone] once with everything + a Hinglish note. */
    fun previews(ctx: Context, spec0: WallSpec, want: Int = 3, onPreview: (Preview) -> Unit, onDone: (List<Preview>, String) -> Unit) {
        Thread({
            val spec = polish(spec0)
            val (w, h) = size(ctx)
            val out = java.util.Collections.synchronizedList(ArrayList<Preview>())
            val n = AtomicInteger(0)
            fun keep(b: Bitmap?, src: String) {
                if (b == null) return
                val f = File(WallStore.dir(ctx), "prev_${System.currentTimeMillis()}_${n.incrementAndGet()}.jpg")
                try { FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.JPEG, 92, it) } } catch (_: Exception) { return }
                val p = Preview(f.nameWithoutExtension, f, src, spec.prompt); out.add(p); onPreview(p)
            }
            val notes = java.util.Collections.synchronizedList(ArrayList<String>())
            val latch = CountDownLatch(2)
            Thread({ try { repeat(2) { i -> if (out.size >= want) return@repeat
                        val gap = WallSources.POLL_GAP_MS - (System.currentTimeMillis() - WallStore.lastPollAt(ctx))
                        if (gap > 0) { if (i == 0 && gap <= 20_000) sleep(gap) else if (i > 0 && gap <= WallSources.POLL_GAP_MS) sleep(gap) else return@repeat }
                        WallStore.setPollAt(ctx, System.currentTimeMillis())
                        val r = getBytes(WallSources.pollinations(spec.prompt, Random.nextInt(1, 999_999_999), w, h), 90_000)
                        if (r.code in 200..299 && r.type.startsWith("image")) keep(WallImg.finish(BitmapFactory.decodeByteArray(r.body, 0, r.body.size), w, h, cropMark = true), "Pollinations")
                        else if (WallSources.pollLimited(r.code, String(r.body))) notes.add("limit") else notes.add("poll ${r.code}")
                    } } catch (e: Exception) { notes.add("poll " + (e.message ?: "")) } finally { latch.countDown() } }, "wall-poll").start()
            Thread({ try {
                        val id = WallSources.hordeId(postHorde(WallSources.HORDE + "async", WallSources.hordeBody(spec.prompt, spec.negative, 2)))
                        if (id != null) {
                            val t0 = System.currentTimeMillis()
                            while (System.currentTimeMillis() - t0 < 100_000) {
                                sleep(4000)
                                val c = WallSources.hordeCheck(getText(WallSources.HORDE + "check/$id"))
                                if (c.faulted || !c.possible) break
                                if (c.done) { WallSources.hordeImages(getText(WallSources.HORDE + "status/$id")).forEach { u ->
                                    val r = getBytes(u, 60_000); if (r.code in 200..299) keep(WallImg.finish(BitmapFactory.decodeByteArray(r.body, 0, r.body.size), w, h, cropMark = false), "AI Horde") }; break }
                            }
                        }
                    } catch (e: Exception) { notes.add("horde " + (e.message ?: "")) } finally { latch.countDown() } }, "wall-horde").start()
            latch.await(150, TimeUnit.SECONDS)
            var note = "${out.size} naye unique wallpaper bane (tere words se, AI ne abhi banaye)."
            if (out.isEmpty()) {
                val art = OfflineArt.spec(spec, System.currentTimeMillis())
                keep(OfflinePainter.draw(art, w, h), "Offline art"); keep(OfflinePainter.draw(art.copy(seed = art.seed + 7, pattern = if (art.pattern == "gradient") "geometric" else "gradient"), w, h), "Offline art")
                note = "Internet/AI abhi nahi mila, isliye tere colours mein offline art banaya. Net aane pe dobara bolo."
            }
            onDone(out.toList(), note)
        }, "wallpaper-gen").start()
    }
}

object WallImg {
    /** Crop the Pollinations corner mark (bottom 5.5%), centre-crop to the screen ratio and scale to the screen. */
    fun finish(src: Bitmap?, w: Int, h: Int, cropMark: Boolean): Bitmap? {
        if (src == null) return null
        val sh = if (cropMark) (src.height * 0.945f).toInt() else src.height
        val want = w.toFloat() / h
        var cw = src.width; var ch = sh
        if (cw.toFloat() / ch > want) cw = (ch * want).toInt() else ch = (cw / want).toInt()
        val x = (src.width - cw) / 2; val y = ((sh - ch) / 2).coerceAtLeast(0)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(src, Rect(x, y, x + cw, y + ch), Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return out
    }
    fun load(f: File, maxW: Int = 1440): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(f.absolutePath, o)
        var s = 1; while (o.outWidth / (s * 2) >= maxW) s *= 2
        BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = s })
    } catch (_: Throwable) { null }
}

/** Applies a still wallpaper + keeps history. */
object WallApply {
    fun flags(target: Int) = when (target) { WallTarget.HOME -> WallpaperManager.FLAG_SYSTEM; WallTarget.LOCK -> WallpaperManager.FLAG_LOCK; else -> WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK }
    /** Background thread. Returns a Hinglish result line. */
    fun apply(ctx: Context, file: File, target: Int, prompt: String, kind: String = "image"): Pair<Boolean, String> = try {
        val keep = File(WallStore.dir(ctx), "wall_${System.currentTimeMillis()}.jpg")
        if (file.absolutePath != keep.absolutePath) file.copyTo(keep, overwrite = true)
        val b = WallImg.load(keep) ?: throw IllegalStateException("image")
        WallpaperManager.getInstance(ctx).setBitmap(b, null, true, flags(target))
        WallStore.saveHistory(ctx, WallHistory.add(WallStore.history(ctx), WallEntry(keep.absolutePath, prompt, target, kind, System.currentTimeMillis())))
        prune(ctx)
        true to "✅ Wallpaper laga diya (${WallTarget.label(target)}). Pasand na aaye to bolo \"pichla wallpaper wapas\"."
    } catch (e: Exception) { false to "Wallpaper set nahi ho paya: ${e.message?.take(60) ?: "error"}" }

    fun previous(ctx: Context): Pair<Boolean, String> {
        val h = WallStore.history(ctx)
        val prev = WallHistory.previous(h) ?: return false to "Pichla wallpaper history mein nahi hai (Karen se laga hua sirf ek hi hai)."
        val f = File(prev.path); if (!f.isFile) return false to "Pichli file mil nahi rahi."
        return try {
            val b = WallImg.load(f) ?: throw IllegalStateException("image")
            WallpaperManager.getInstance(ctx).setBitmap(b, null, true, flags(prev.target))
            WallStore.saveHistory(ctx, WallHistory.dropLast(h))
            true to "↩️ Pichla wallpaper wapas laga diya (${WallTarget.label(prev.target)})."
        } catch (e: Exception) { false to "Wapas nahi laga: ${e.message?.take(60)}" }
    }
    /** Keep the folder small: history files + the newest previews only. */
    fun prune(ctx: Context) {
        val keep = WallStore.history(ctx).map { it.path }.toSet()
        val prevs = WallStore.dir(ctx).listFiles { f -> f.name.startsWith("prev_") }.orEmpty().sortedByDescending { it.lastModified() }
        prevs.drop(12).forEach { it.delete() }
        WallStore.dir(ctx).listFiles { f -> f.name.startsWith("wall_") && f.absolutePath !in keep }.orEmpty().forEach { it.delete() }
    }
}

/** On-device art (offline fallback) — gradients / waves / space / geometric / HUD / matrix in his colours. */
object OfflinePainter {
    fun draw(s: OfflineArtSpec, w: Int, h: Int): Bitmap {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b); val r = java.util.Random(s.seed)
        val c1 = s.colors.first(); val c2 = s.colors.getOrElse(1) { shade(c1, 0.25f) }
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, w * 0.3f, h.toFloat(), intArrayOf(shade(c2, 0.35f), Color.rgb(4, 6, 14), shade(c1, 0.3f)), null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p); p.shader = null
        when (s.pattern) {
            "space" -> { repeat(420) { p.color = Color.argb(80 + r.nextInt(175), 255, 255, 255); c.drawCircle(r.nextFloat() * w, r.nextFloat() * h, r.nextFloat() * 2.2f + 0.4f, p) }
                val px = w * (0.3f + r.nextFloat() * 0.4f); val py = h * (0.35f + r.nextFloat() * 0.25f); val pr = w * (0.22f + r.nextFloat() * 0.12f)
                p.shader = RadialGradient(px - pr * 0.4f, py - pr * 0.4f, pr * 1.6f, intArrayOf(c1, shade(c1, 0.25f), Color.BLACK), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP); c.drawCircle(px, py, pr, p); p.shader = null
                p.style = Paint.Style.STROKE; p.strokeWidth = w * 0.012f; p.color = Color.argb(150, Color.red(c2), Color.green(c2), Color.blue(c2)); c.drawOval(RectF(px - pr * 1.8f, py - pr * 0.35f, px + pr * 1.8f, py + pr * 0.35f), p); p.style = Paint.Style.FILL
                p.shader = RadialGradient(w * 0.85f, h * 0.15f, w * 0.06f, intArrayOf(Color.WHITE, Color.TRANSPARENT), null, Shader.TileMode.CLAMP); c.drawCircle(w * 0.85f, h * 0.15f, w * 0.06f, p); p.shader = null }
            "waves" -> for (k in 0 until 9) { val path = Path(); val y0 = h * (0.35f + k * 0.075f); path.moveTo(0f, h.toFloat()); path.lineTo(0f, y0)
                var x = 0f; val amp = h * 0.02f * (1 + r.nextFloat()); val ph = r.nextFloat() * 6f
                while (x <= w) { path.lineTo(x, y0 + sin(x / w * 6.28f * 1.5f + ph) * amp); x += 8f }
                path.lineTo(w.toFloat(), h.toFloat()); path.close(); p.color = mix(c1, c2, k / 8f, 60 + k * 18); c.drawPath(path, p) }
            "geometric" -> repeat(28) { val path = Path(); val x = r.nextFloat() * w; val y = r.nextFloat() * h; val s2 = w * (0.08f + r.nextFloat() * 0.25f)
                path.moveTo(x, y - s2); path.lineTo(x + s2 * 0.87f, y + s2 * 0.5f); path.lineTo(x - s2 * 0.87f, y + s2 * 0.5f); path.close()
                p.color = mix(c1, c2, r.nextFloat(), 40 + r.nextInt(90)); c.drawPath(path, p) }
            "matrix" -> { p.textSize = w / 30f; p.typeface = android.graphics.Typeface.MONOSPACE; val cols = 30
                for (i in 0 until cols) { val len = 8 + r.nextInt(30); val y0 = r.nextInt(h)
                    for (j in 0 until len) { p.color = mix(c1, Color.WHITE, if (j == len - 1) 0.7f else 0f, (255 * (j + 1f) / len).toInt()); c.drawText(((0x30A0 + r.nextInt(96)).toChar()).toString(), i * w / cols.toFloat(), (y0 + j * p.textSize) % h, p) } } }
            "hud" -> { val cx = w / 2f; val cy = h * 0.45f; p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
                for (k in 0 until 9) { val rr = w * (0.08f + k * 0.055f); p.strokeWidth = w * (0.003f + r.nextFloat() * 0.008f); p.color = mix(c1, Color.WHITE, 0.1f, 70 + r.nextInt(150))
                    val st = r.nextFloat() * 360f; c.drawArc(cx - rr, cy - rr, cx + rr, cy + rr, st, 50f + r.nextFloat() * 230f, false, p) }
                p.style = Paint.Style.FILL; p.shader = RadialGradient(cx, cy, w * 0.12f, intArrayOf(Color.WHITE, c1, Color.TRANSPARENT), floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP); c.drawCircle(cx, cy, w * 0.12f, p); p.shader = null }
            else -> { p.shader = RadialGradient(w * 0.3f, h * 0.3f, w * 1.1f, intArrayOf(Color.argb(200, Color.red(c1), Color.green(c1), Color.blue(c1)), Color.TRANSPARENT), null, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
                p.shader = RadialGradient(w * 0.8f, h * 0.8f, w * 0.9f, intArrayOf(Color.argb(200, Color.red(c2), Color.green(c2), Color.blue(c2)), Color.TRANSPARENT), null, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p); p.shader = null
                val path = Path(); path.moveTo(0f, h * 0.78f); path.lineTo(w * 0.35f, h * 0.6f); path.lineTo(w * 0.6f, h * 0.72f); path.lineTo(w * 0.85f, h * 0.58f); path.lineTo(w.toFloat(), h * 0.66f); path.lineTo(w.toFloat(), h.toFloat()); path.lineTo(0f, h.toFloat()); path.close()
                p.color = Color.argb(200, 6, 8, 16); c.drawPath(path, p) }
        }
        return b
    }
    fun shade(c: Int, f: Float) = Color.rgb((Color.red(c) * f).toInt(), (Color.green(c) * f).toInt(), (Color.blue(c) * f).toInt())
    fun mix(a: Int, b: Int, t: Float, alpha: Int) = Color.argb(alpha.coerceIn(0, 255), (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(), (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(), (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt())
}

/** Splits an image into 3 depth layers (blurred far background, soft mid, cut-out subject) for the 3D parallax wallpaper. */
object DepthLayers {
    data class Result(val bg: File, val mid: File, val fg: File, val coverage: Float)
    fun make(ctx: Context, src: File): Result? {
        val full = WallImg.load(src) ?: return null
        val sw = 180; val shh = (full.height * sw / full.width.toFloat()).toInt().coerceAtLeast(1)
        val small = Bitmap.createScaledBitmap(full, sw, shh, true)
        val px = IntArray(sw * shh); small.getPixels(px, 0, sw, 0, 0, sw, shh)
        val m = DepthMask.compute(px, sw, shh)
        val maskSmall = Bitmap.createBitmap(sw, shh, Bitmap.Config.ARGB_8888)
        maskSmall.setPixels(IntArray(m.size) { (((m[it] * 255).toInt().coerceIn(0, 255)) shl 24) or 0xFFFFFF }, 0, sw, 0, 0, sw, shh)
        val mask = Bitmap.createScaledBitmap(maskSmall, full.width, full.height, true)
        val fg = Bitmap.createBitmap(full.width, full.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(fg); c.drawBitmap(mask, 0f, 0f, null)
        c.drawBitmap(full, 0f, 0f, Paint().apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_IN) })
        val blur = Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(full, full.width / 16, full.height / 16, true), full.width, full.height, true)
        val mid = Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(full, full.width / 3, full.height / 3, true), full.width, full.height, true)
        val d = WallStore.depthDir(ctx)
        val fbg = File(d, "bg.jpg"); val fmid = File(d, "mid.jpg"); val ffg = File(d, "fg.png")
        FileOutputStream(fbg).use { blur.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        FileOutputStream(fmid).use { mid.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        FileOutputStream(ffg).use { fg.compress(Bitmap.CompressFormat.PNG, 100, it) }
        File(d, "src.txt").writeText(src.absolutePath)
        return Result(fbg, fmid, ffg, DepthMask.coverage(m))
    }
}

/** Live / 3D wallpaper switching (Android only lets the person confirm a live wallpaper on its own preview screen — one tap "Set"). */
object LiveWall {
    fun component(ctx: Context, mode: String) = ComponentName(ctx, when (WallLive.family(mode)) { "video" -> JarvisVideoWallpaper::class.java; "gl" -> Jarvis3DWallpaper::class.java; else -> JarvisLiveWallpaper::class.java })
    fun isActive(ctx: Context): Boolean = try { WallpaperManager.getInstance(ctx).wallpaperInfo?.packageName == ctx.packageName } catch (_: Throwable) { false }
    /** JARVIS's live wallpaper of the same renderer family is already the phone's wallpaper (then a mode change is instant). */
    fun isActive(ctx: Context, mode: String): Boolean = try { WallpaperManager.getInstance(ctx).wallpaperInfo?.component == component(ctx, mode) } catch (_: Throwable) { false }
    /** Returns a Hinglish line. Opens the system preview when that live wallpaper isn't set yet. */
    fun set(ctx: Context, mode: String): String {
        WallStore.setLive(ctx, mode)
        if (isActive(ctx, mode)) return "✅ ${WallLive.label(mode)} live wallpaper chalu kar diya."
        return try {
            ctx.startActivity(Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component(ctx, mode)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "${WallLive.label(mode)} ka preview khul gaya — neeche \"Set wallpaper\" dabao (Android ek baar khud poochta hai)."
        } catch (_: Exception) {
            try { ctx.startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); "Live wallpaper list khuli — \"Karen Live\" chuno." } catch (_: Exception) { "Is phone pe live wallpaper screen nahi khuli." }
        }
    }
    fun useVideo(ctx: Context, src: File): String { src.copyTo(WallStore.videoFile(ctx), overwrite = true); return set(ctx, "video") }
    fun fridayVideo(ctx: Context): File? = try { VideoProjects.list(ctx).sortedByDescending { it.time }.firstNotNullOfOrNull { it.privateFile?.takeIf { f -> f.isFile } } } catch (_: Throwable) { null }
    /** 3D parallax from an image (makes the depth layers first). Background thread. */
    fun parallax(ctx: Context, src: File): String {
        val r = DepthLayers.make(ctx, src) ?: return "3D depth nahi ban paya (image khul nahi rahi)."
        return set(ctx, "parallax") + if (r.coverage < 0.04f || r.coverage > 0.8f) " (Is photo mein subject alag nahi hua, depth halki rahegi.)" else ""
    }
}

/** Runs wallpaper commands from chat / voice (the tool layer). Telegram uses [WallGen] directly. */
object WallExec {
    fun run(ctx: Context, cmd: WallCmd.Cmd, say: (String) -> Unit) {
        when (cmd) {
            is WallCmd.Cmd.Generate -> { open(ctx, Intent(ctx, WallpaperActivity::class.java).putExtra(WallpaperActivity.EXTRA_PROMPT, cmd.spec.source).putExtra(WallpaperActivity.EXTRA_TARGET, cmd.spec.target ?: 0))
                say(if (cmd.spec.surprise) "Naya unique wallpaper bana raha hoon. 2-3 option aayenge, jo pasand ho chuno." else "\"${cmd.spec.subject.take(50)}\" wallpaper bana raha hoon, 2-3 option aayenge, chuno.") }
            is WallCmd.Cmd.Offline -> { open(ctx, Intent(ctx, WallpaperActivity::class.java).putExtra(WallpaperActivity.EXTRA_PROMPT, cmd.spec.source).putExtra(WallpaperActivity.EXTRA_OFFLINE, true)); say("Bina internet wala art bana raha hoon.") }
            is WallCmd.Cmd.Previous -> Thread { val r = WallApply.previous(ctx); Assistant.post { say(r.second) } }.start()
            is WallCmd.Cmd.Live -> when (cmd.style) {
                "" -> { open(ctx, Intent(ctx, WallpaperActivity::class.java).putExtra(WallpaperActivity.EXTRA_SECTION, "live")); say("Ready live wallpapers: nebula, aurora, baarish, galaxy, neon grid aur video wale. Tap karke dekho, phir lagao.") }
                "video" -> { open(ctx, Intent(ctx, WallpaperActivity::class.java).putExtra(WallpaperActivity.EXTRA_SECTION, "live").putExtra(WallpaperActivity.EXTRA_PICK_VIDEO, true)); say("Video chuno, wahi loop mein chalegi, bina awaaz.") }
                "friday" -> { val f = LiveWall.fridayVideo(ctx); if (f == null) say("Karen ki koi edit ki hui video nahi mili. Pehle ek video edit karwao.") else Thread { val r = LiveWall.useVideo(ctx, f); Assistant.post { say(r) } }.start() }
                else -> say(LiveWall.set(ctx, cmd.style))
            }
            is WallCmd.Cmd.ThreeD -> when {
                cmd.style == "ready" -> { open(ctx, Intent(ctx, WallpaperActivity::class.java).putExtra(WallpaperActivity.EXTRA_SECTION, "3d")); say("Ye rahe ready 3D wallpapers, 4K wale bhi. Jo pasand ho tap karo.") }
                cmd.style == "reactor" || cmd.style == "planet" -> say(LiveWall.set(ctx, cmd.style))
                cmd.spec != null -> { open(ctx, Intent(ctx, WallpaperActivity::class.java).putExtra(WallpaperActivity.EXTRA_PROMPT, cmd.spec.source).putExtra(WallpaperActivity.EXTRA_3D, true)); say("Pehle image banata hoon, phir usko 3D depth wallpaper banaunga. Option chuno.") }
                else -> { val last = WallStore.lastImage(ctx)
                    if (last != null) Thread { val r = LiveWall.parallax(ctx, last); Assistant.post { say("Tera abhi wala wallpaper 3D bana diya. $r") } }.start()
                    else { open(ctx, Intent(ctx, WallpaperActivity::class.java).putExtra(WallpaperActivity.EXTRA_SECTION, "3d")); say("3D wallpaper: arc reactor, planet, ya kisi photo ka depth wala. Chuno.") } }
            }
            is WallCmd.Cmd.Open -> { open(ctx, Intent(ctx, WallpaperActivity::class.java)); say("Wallpaper screen khol raha hoon: Ready gallery (Anime, Cars, Nature, Space, Dark…), AI, 3D aur Live. Ya bolo \"anime wallpaper laga do\".") }
            is WallCmd.Cmd.Ready -> { say(ReadyApply.startLine(cmd.category)); Thread { val r = ReadyApply.applyNow(ctx, cmd.category, cmd.target); Assistant.post { say(r.second) } }.start() }
        }
    }
    private fun open(ctx: Context, i: Intent) { try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) } catch (_: Exception) {} }
}
