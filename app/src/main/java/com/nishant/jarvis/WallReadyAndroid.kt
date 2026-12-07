package com.nishant.jarvis

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.LruCache
import android.widget.ImageView
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.Executors

/** v1.35 READY gallery: prefs (favourites, auto-change, recent), network with a small disk cache, apply / download / auto-change job. */
object ReadyStore {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("jarvis_ready", Context.MODE_PRIVATE)
    fun favs(ctx: Context) = ReadyItem.listFrom(sp(ctx).getString("favs", null))
    fun saveFavs(ctx: Context, l: List<ReadyItem>) { sp(ctx).edit().putString("favs", ReadyItem.listTo(l)).apply() }
    fun toggleFav(ctx: Context, it: ReadyItem): Boolean {
        val l = ReadyFavs.toggle(favs(ctx), it); saveFavs(ctx, l)
        val on = ReadyFavs.has(l, it.id)
        if (on) Thread { try { favFile(ctx, it).let { f -> if (!f.isFile) ReadyApply.fetchFull(ctx, it)?.copyTo(f, true) } } catch (_: Throwable) {} }.start()
        else try { favFile(ctx, it).delete() } catch (_: Throwable) {}
        return on
    }
    fun favDir(ctx: Context) = File(ctx.filesDir, "ready_favs").apply { mkdirs() }
    fun favFile(ctx: Context, it: ReadyItem) = File(favDir(ctx), ReadyApply.safe(it.id) + ".jpg")
    fun favsAllLocal(ctx: Context) = favs(ctx).let { l -> l.isNotEmpty() && l.all { it.isAsset || favFile(ctx, it).isFile } }
    fun auto(ctx: Context) = ReadyAuto.Settings.parse(sp(ctx).getString("auto", null))
    fun saveAuto(ctx: Context, s: ReadyAuto.Settings) { sp(ctx).edit().putString("auto", s.toJson()).apply() }
    fun recent(ctx: Context): List<String> = (sp(ctx).getString("recent", "") ?: "").split(',').filter { it.isNotBlank() }
    fun pushRecent(ctx: Context, id: String) { sp(ctx).edit().putString("recent", ReadyAuto.pushRecent(recent(ctx), id).joinToString(",")).apply() }
    fun lastCat(ctx: Context) = sp(ctx).getString("cat", ReadyCats.TRENDING) ?: ReadyCats.TRENDING
    fun setLastCat(ctx: Context, c: String) { sp(ctx).edit().putString("cat", c).apply() }
    fun lastRun(ctx: Context) = sp(ctx).getString("last_run", "") ?: ""
    fun setLastRun(ctx: Context, s: String) { sp(ctx).edit().putString("last_run", s).apply() }
}

object ReadyNet {
    const val UA = "Friday-Android/1.35 (com.nishant.jarvis; personal wallpaper app)"
    @Volatile var getText: (String) -> String = { u -> Net.getUa(u, UA) }
    @Volatile var getBytes: (String, Int) -> Net.Bytes = { u, t -> Net.getBytes(u, t) }
    /** Page JSON is cached 6 h, so reopening the screen is instant and a page seen once still shows offline. */
    const val PAGE_TTL_MS = 6 * 3_600_000L
    fun md5(s: String): String = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    fun cached(ctx: Context, url: String, allowStale: Boolean = false): String? {
        val f = File(File(ctx.cacheDir, "ready_pages").apply { mkdirs() }, md5(url) + ".json")
        return if (f.isFile && (allowStale || System.currentTimeMillis() - f.lastModified() < PAGE_TTL_MS)) try { f.readText() } catch (_: Exception) { null } else null
    }
    fun text(ctx: Context, url: String, useCache: Boolean = true): String {
        if (useCache) cached(ctx, url)?.let { return it }
        return try {
            val t = getText(url)
            try { File(File(ctx.cacheDir, "ready_pages").apply { mkdirs() }, md5(url) + ".json").writeText(t) } catch (_: Exception) {}
            t
        } catch (e: Exception) { cached(ctx, url, allowStale = true) ?: throw e }
    }
}

/** Builds one page of the grid for a chip (network on the caller's background thread). */
object ReadyRepo {
    data class Result(val items: List<ReadyItem>, val note: String, val more: Boolean)
    fun page(ctx: Context, cat: String, page: Int, query: String = ""): Result {
        if (cat == ReadyCats.FAV) return Result(if (page == 1) ReadyStore.favs(ctx) else emptyList(), if (ReadyStore.favs(ctx).isEmpty()) "Abhi koi favourite nahi. Kisi wallpaper pe ❤️ dabao." else "❤️ Tere favourites", false)
        if (cat == ReadyCats.OFFLINE) return Result(if (page == 1) ReadyBundle.items(ReadyCats.OFFLINE) else emptyList(), "📦 App ke andar wale ${ReadyBundle.ALL.size} wallpaper (bina internet)", false)
        if (cat == ReadyCats.TODAY) return try {
            if (page > 2) Result(emptyList(), "", false)
            else { val l = ReadySources.parseBing(ReadyNet.text(ctx, ReadySources.BING + ((page - 1) * 8))); Result(l, "📅 Roz ki ek nayi photo (Bing), phone ke size mein", page < 2 && l.isNotEmpty()) }
        } catch (e: Exception) { fallback(ctx, cat, page, e) }
        if (cat == ReadyCats.SEARCH) {
            val q = ReadySfw.clean(query) ?: return Result(emptyList(), "🚫 Ye search allowed nahi. Sirf safe (SFW) wallpapers milte hain.", false)
            return try {
                val p = ReadySources.parseWallhaven(ReadyNet.text(ctx, ReadySources.search(q, page)), ReadyCats.SEARCH)
                Result(p.items, if (p.items.isEmpty() && page == 1) "\"$q\" ka koi wallpaper nahi mila. Dusra shabd try karo (English mein: \"tiger\", \"neon city\")." else "🔍 \"$q\"", page < p.lastPage)
            } catch (e: Exception) { fallback(ctx, cat, page, e) }
        }
        val c = ReadyCats.of(cat) ?: ReadyCats.of(ReadyCats.TRENDING)!!
        return try {
            val p = ReadySources.parseWallhaven(ReadyNet.text(ctx, ReadySources.forCategory(c, page)), c.id)
            val more = c.queries.size > 1 || page < p.lastPage
            if (p.items.isEmpty() && page == 1) fallback(ctx, cat, page, null) else Result(p.items, "${c.chip} · Wallhaven (sirf SFW)" + (if (Ready3D.is3d(c.id)) " · " + (if (c.atleast == Ready3D.MIN_4K) "sirf 4K" else "HD se upar") else ""), more && p.items.isNotEmpty())
        } catch (e: Exception) { fallback(ctx, cat, page, e) }
    }
    /** Wallhaven/Bing down or rate-limited (HTTP 429) → Picsum photos for photo-friendly chips + the bundled ones. */
    private fun fallback(ctx: Context, cat: String, page: Int, e: Exception?): Result {
        val why = when { e is NetError && e.code == 429 -> "Wallhaven ne thoda rukne bola (limit)"; e != null -> "Internet/source abhi nahi mila"; else -> "Is category mein abhi kuch nahi mila" }
        val photos = if (cat in setOf("nature", "minimal", ReadyCats.TRENDING, ReadyCats.TODAY, "dark", ReadyCats.SEARCH)) try { ReadySources.parsePicsum(ReadyNet.text(ctx, ReadySources.PICSUM + page), cat = cat) } catch (_: Exception) { emptyList() } else emptyList()
        val bundled = if (page == 1) ReadyBundle.items(if (cat == ReadyCats.SEARCH || cat == ReadyCats.TODAY || Ready3D.is3d(cat)) null else cat) else emptyList()
        return Result(bundled + photos, "$why, isliye " + (if (photos.isNotEmpty()) "Picsum (Unsplash) + " else "") + "offline wallpaper dikha raha hoon.", photos.isNotEmpty())
    }
}

/** Thumbnails: memory LRU + disk cache, 4 threads, the ImageView's tag guards against recycled cells. */
object ReadyThumbs {
    private val mem = object : LruCache<String, Bitmap>(((Runtime.getRuntime().maxMemory() / 1024) / 10).toInt().coerceIn(4 * 1024, 48 * 1024)) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }
    private val pool = Executors.newFixedThreadPool(4)
    private val main = Handler(Looper.getMainLooper())
    fun get(url: String): Bitmap? = mem.get(url)
    fun put(url: String, b: Bitmap) { mem.put(url, b) }
    fun load(ctx: Context, url: String, iv: ImageView, onDone: ((Bitmap?) -> Unit)? = null) {
        iv.tag = url
        mem.get(url)?.let { iv.setImageBitmap(it); onDone?.invoke(it); return }
        val app = ctx.applicationContext
        pool.execute {
            val b = try { decode(app, url) } catch (_: Throwable) { null }
            if (b != null) mem.put(url, b)
            main.post { if (iv.tag == url) { if (b != null) iv.setImageBitmap(b); onDone?.invoke(b) } }
        }
    }
    fun decode(ctx: Context, url: String, maxW: Int = 240): Bitmap? {
        if (url.startsWith(ReadyBundle.SCHEME)) return ctx.assets.open(ReadyBundle.assetPath(url)).use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 3 }) }
        val f = File(File(ctx.cacheDir, "ready_thumbs").apply { mkdirs() }, ReadyNet.md5(url) + ".jpg")
        if (!f.isFile || f.length() == 0L) {
            val r = ReadyNet.getBytes(url, 30_000)
            if (r.code !in 200..299 || r.body.isEmpty()) return null
            f.writeBytes(r.body); trim(f.parentFile!!)
        }
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(f.absolutePath, o)
        var s = 1; while (o.outWidth / (s * 2) >= maxW) s *= 2
        return BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = s })
    }
    /** Disk cache ≤ 40 MB (oldest out first). */
    private fun trim(dir: File) { try { val fs = dir.listFiles().orEmpty().sortedBy { it.lastModified() }; var total = fs.sumOf { it.length() }; for (f in fs) { if (total < 40L * 1024 * 1024) break; total -= f.length(); f.delete() } } catch (_: Exception) {} }
}

object ReadyApply {
    fun safe(id: String) = id.replace(Regex("[^A-Za-z0-9_\\-]"), "_").take(60)
    /** Full image on disk (cache), or null. Assets are copied out. */
    fun fetchFull(ctx: Context, it: ReadyItem): File? {
        ReadyStore.favFile(ctx, it).takeIf { f -> f.isFile && f.length() > 0 }?.let { f -> return f }
        val f = File(File(ctx.cacheDir, "ready_full").apply { mkdirs() }, safe(it.id) + ".jpg")
        if (f.isFile && f.length() > 0) return f
        if (it.isAsset) { ctx.assets.open(ReadyBundle.assetPath(it.full)).use { s -> FileOutputStream(f).use { o -> s.copyTo(o) } }; return f }
        val r = ReadyNet.getBytes(it.full, 90_000)
        if (r.code !in 200..299 || r.body.size < 1000) return null
        f.writeBytes(r.body)
        try { val fs = f.parentFile!!.listFiles().orEmpty().sortedByDescending { x -> x.lastModified() }; fs.drop(15).forEach { x -> x.delete() } } catch (_: Exception) {}
        return f
    }
    /** Centre-crop (+ his drag offset) to the screen ratio, scaled to the screen; saved into the wallpaper folder. */
    fun cropToFile(ctx: Context, src: File, offX: Float, offY: Float): File? {
        val (w, h) = WallGen.size(ctx)
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(src.absolutePath, o)
        if (o.outWidth <= 0) return null
        var s = 1; while (o.outWidth / (s * 2) >= w && o.outHeight / (s * 2) >= h) s *= 2
        val b = BitmapFactory.decodeFile(src.absolutePath, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
        val r = ReadyCrop.rect(b.width, b.height, w, h, offX, offY)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(b, Rect(r.left, r.top, r.right, r.bottom), Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        val f = File(WallStore.dir(ctx), "ready_${System.currentTimeMillis()}.jpg")
        FileOutputStream(f).use { out.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        return f
    }
    /** Background thread. */
    fun apply(ctx: Context, it: ReadyItem, target: Int, offX: Float = 0f, offY: Float = 0f): Pair<Boolean, String> {
        val full = try { fetchFull(ctx, it) } catch (_: Exception) { null } ?: return false to "Wallpaper download nahi hua (internet?). Dobara try karo."
        val f = cropToFile(ctx, full, offX, offY) ?: return false to "Image khul nahi rahi, dusra try karo."
        val r = WallApply.apply(ctx, f, target, "Ready: " + it.credit.take(80), "ready")
        try { f.delete() } catch (_: Exception) {}
        if (r.first) ReadyStore.pushRecent(ctx, it.id)
        return r
    }
    fun startLine(cat: String) = when (cat) {
        ReadyCats.FAV -> "Favourite wallpaper laga raha hoon…"
        ReadyCats.TRENDING -> "Ek mast ready wallpaper laga raha hoon…"
        else -> "${ReadyCats.of(cat)?.label ?: cat} wallpaper dhoondh ke laga raha hoon…"
    }
    /** Voice / Telegram / auto-change: pick one from the category (random page, no repeats) and apply. Returns (ok, line, applied file preview). */
    fun applyNow(ctx: Context, cat: String, target0: Int?): Triple<Boolean, String, File?> {
        val target = target0 ?: WallTarget.HOME
        val recent = ReadyStore.recent(ctx)
        val pool: List<ReadyItem> = when (cat) {
            ReadyCats.FAV -> ReadyStore.favs(ctx).ifEmpty { return Triple(false, "Abhi koi favourite wallpaper nahi hai. Wallpaper → Ready mein kisi pe ❤️ dabao, phir bolo \"favourite wallpaper laga\".", null) }
            ReadyCats.OFFLINE -> ReadyBundle.items(ReadyCats.OFFLINE)
            ReadyCats.TODAY -> try { ReadySources.parseBing(ReadyNet.text(ctx, ReadySources.BING + 0)).take(1) } catch (_: Exception) { emptyList() }
            else -> try {
                val c = ReadyCats.of(cat) ?: ReadyCats.of(ReadyCats.TRENDING)!!
                val page = if (c.queries.size > 1) kotlin.random.Random.nextInt(1, c.queries.size + 1) else 1
                ReadySources.parseWallhaven(ReadyNet.text(ctx, ReadySources.forCategory(c, page, random = true, seed = System.currentTimeMillis().toString(36).takeLast(6)), useCache = false), c.id).items
            } catch (_: Exception) { emptyList() }
        }.ifEmpty { ReadyBundle.items(cat) }
        val tries = pool.filter { it.id !in recent }.shuffled().ifEmpty { pool.shuffled() }.take(3)
        for (it in tries) {
            val r = apply(ctx, it, target)
            if (r.first) {
                val label = ReadyCats.of(cat)?.let { c -> "${c.emoji} ${c.label}" } ?: "Ready"
                val last = WallStore.history(ctx).lastOrNull()?.path?.let { p -> File(p) }
                return Triple(true, "✅ $label wallpaper laga diya (${WallTarget.label(target)}). Source: ${it.source}. Pasand nahi aaya? Bolo \"wallpaper badlo\" ya \"pichla wallpaper wapas\".", last)
            }
        }
        return Triple(false, "Abhi wallpaper nahi laga paya (internet ya source). Wallpaper screen → Ready → 📦 Offline se laga sakte ho.", null)
    }
}

/** "Download" → Pictures/JARVIS (MediaStore on Android 10+, the public folder on 8–9). */
object ReadyDownload {
    fun save(ctx: Context, src: File, name: String): String = try {
        val n = "JARVIS_" + ReadyApply.safe(name) + ".jpg"
        if (Build.VERSION.SDK_INT >= 29) {
            val cv = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, n); put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg"); put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Friday") }
            val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: throw IllegalStateException("MediaStore")
            ctx.contentResolver.openOutputStream(uri)?.use { o -> src.inputStream().use { it.copyTo(o) } }
        } else {
            @Suppress("DEPRECATION") val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Friday").apply { mkdirs() }
            src.copyTo(File(dir, n), true)
        }
        "⬇️ Gallery mein save: Pictures/Friday/$n"
    } catch (e: Exception) { "Save nahi hua: ${e.message?.take(60) ?: "error"}" }
}

/** Auto-change: one periodic JobScheduler job (Android's own scheduler — the same one WorkManager uses underneath, no extra library). */
object ReadyAutoJob {
    const val JOB_ID = 13535
    fun schedule(ctx: Context, s: ReadyAuto.Settings = ReadyStore.auto(ctx)): Boolean {
        val js = ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return false
        js.cancel(JOB_ID)
        if (!s.on) return false
        val spec = ReadyAuto.jobSpec(s, ReadyStore.favsAllLocal(ctx))
        val b = JobInfo.Builder(JOB_ID, ComponentName(ctx, ReadyAutoService::class.java))
            .setPeriodic(spec.periodMs, spec.flexMs)
            .setRequiredNetworkType(when (spec.network) { "none" -> JobInfo.NETWORK_TYPE_NONE; "unmetered" -> JobInfo.NETWORK_TYPE_UNMETERED; else -> JobInfo.NETWORK_TYPE_ANY })
            .setRequiresBatteryNotLow(spec.batteryNotLow)
            .setPersisted(spec.persisted)
        return try { js.schedule(b.build()) == JobScheduler.RESULT_SUCCESS } catch (_: Exception) { false }
    }
    fun pending(ctx: Context): JobInfo? = try { (ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler).getPendingJob(JOB_ID) } catch (_: Throwable) { null }
    /** The job's work (also "Abhi badlo" in settings). */
    fun runOnce(ctx: Context): String {
        val s = ReadyStore.auto(ctx)
        val r = ReadyApply.applyNow(ctx, s.source, s.target)
        val line = java.text.SimpleDateFormat("d MMM, h:mm a", java.util.Locale.US).format(java.util.Date()) + " · " + (if (r.first) "badla" else "nahi badla")
        ReadyStore.setLastRun(ctx, line)
        return r.second
    }
}

class ReadyAutoService : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread { try { if (ReadyStore.auto(this).on) ReadyAutoJob.runOnce(this) } catch (_: Throwable) {} finally { jobFinished(params, false) } }.start()
        return true
    }
    override fun onStopJob(params: JobParameters) = true
}
