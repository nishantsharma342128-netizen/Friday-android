package com.nishant.jarvis

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

// =============================================================================== v1.46 EDITH: "last site publish karo"
/**
 * The newest EDITH website (EDITH web coder or a Code Studio HTML/React project — the same pick ToolExec.publish makes) goes through the
 * EXISTING v1.30 publish flow (SitePublish.start → JARVIS Browser drops the ZIP on Netlify Drop, no key). Publishing is public → CONFIRM
 * (Haan/Nahi) in the registry. Netlify Drop is a web page, so the browser screen does open for the upload (honest; Android can't upload in
 * the background without an API key we don't embed). JARVIS then watches the publish record: the moment the URL exists it is copied,
 * spoken ("bolcut dot netlify dot app") and posted as a notification that opens the live site. Already live + unchanged → just the URL.
 */
object SitePick {
    data class Site(val name: String, val files: Map<String, String>, val ref: String, val updated: Long)
    data class Pub(val ref: String, val name: String, val url: String, val at: Long, val anon: Boolean)
    fun newest(cands: List<Site?>): Site? = cands.filterNotNull().filter { it.files.isNotEmpty() }.maxByOrNull { it.updated }
    fun records(json: String?): List<Pub> = try { val a = JSONArray(json ?: "[]"); (0 until a.length()).map { a.getJSONObject(it) }.map { Pub(it.optString("ref"), it.optString("name"), it.optString("url"), it.optLong("at"), it.optBoolean("anon")) } } catch (_: Exception) { emptyList() }
    /** The live URL for this site if it was published after its last change (nothing to re-upload). */
    fun liveFor(site: Site, recs: List<Pub>): Pub? = recs.filter { it.ref == site.ref && it.url.startsWith("http") }.maxByOrNull { it.at }?.takeIf { it.at >= site.updated }
    /** First record for [ref] newer than [since] (the one this publish produced). */
    fun newSince(ref: String, since: Long, recs: List<Pub>): Pub? = recs.filter { it.ref == ref && it.at >= since && it.url.startsWith("http") }.maxByOrNull { it.at }
    /** "https://bolcut-7.netlify.app/" → "bolcut-7 dot netlify dot app" (TTS reads it right). */
    fun spokenUrl(url: String): String = url.substringAfter("://").trimEnd('/').replace(".", " dot ").replace("/", " slash ")
}

object EdithPublish {
    @Volatile var watchMs = 4 * 60_000L
    @Volatile var pollMs = 2_000L
    /** Tests: don't open the browser. */
    @Volatile var startOverride: ((Context, SitePick.Site) -> Unit)? = null

    fun lastSite(ctx: Context): SitePick.Site? {
        val code = try { CodeStore.last(ctx)?.takeIf { it.lang.run == CodeLang.Run.WEB } } catch (_: Throwable) { null }
        val edith = try { EdithStore.all(ctx).firstOrNull { it.files.isNotEmpty() } } catch (_: Throwable) { null }
        return SitePick.newest(listOf(code?.let { SitePick.Site(it.name, it.files, "code:" + it.id, it.updated) }, edith?.let { SitePick.Site(it.name, it.files, "edith:" + it.id, it.updated) }))
    }
    fun records(ctx: Context) = SitePick.records(ctx.getSharedPreferences("jarvis_v130", 0).getString("published", "[]"))

    private fun copy(ctx: Context, s: String) = try { android.os.Handler(android.os.Looper.getMainLooper()).post { try { (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Friday site", s)) } catch (_: Throwable) {} } } catch (_: Throwable) {}

    private fun notif(ctx: Context, p: SitePick.Pub) {
        try {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(EdithVoice.CH, "Friday app builder", NotificationManager.IMPORTANCE_LOW))
            val open = PendingIntent.getActivity(ctx, 4611, Intent(Intent.ACTION_VIEW, Uri.parse(p.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            nm.notify(4610, Notification.Builder(ctx, EdithVoice.CH).setSmallIcon(R.drawable.ic_stat_jarvis).setContentTitle("🚀 ${p.name} live hai").setContentText(p.url + " (link copy ho gaya)")
                .setContentIntent(open).setAutoCancel(true).build())
        } catch (_: Throwable) {}
    }

    fun live(ctx: Context, p: SitePick.Pub, fresh: Boolean): HfResults.R {
        copy(ctx, p.url); notif(ctx, p)
        val anon = if (p.anon) "\n⚠️ Netlify pe login nahi tha — aisi link ~1 ghante baad hat sakti hai. Browser mein Netlify pe free login karke \"claim\" karo to hamesha rahegi." else ""
        return HandsFree.show("site_publish", "🚀 \"${p.name}\" ${if (fresh) "publish ho gayi" else "pehle se live hai (koi badlav nahi)"}: ${p.url}\n📋 Link copy ho gaya — kahin bhi paste karo.$anon",
            "${p.name} live hai: ${SitePick.spokenUrl(p.url)}. Link copy kar diya.", mapOf("url" to p.url, "title" to p.name, "text" to p.url))
    }

    fun publishLast(ctx: Context): HfResults.R {
        val site = lastSite(ctx) ?: return HandsFree.show("site_publish", "🚀 Abhi koi website project nahi hai. Pehle bolo \"Friday ek portfolio website banao\", phir \"last site publish karo\".", "Pehle koi website banwao.")
        SitePick.liveFor(site, records(ctx))?.let { return live(ctx, it, fresh = false) }
        SitePublish.canPublish(site.files)?.let { return HandsFree.show("site_publish", "🚀 \"${site.name}\": $it", it) }
        val since = System.currentTimeMillis()
        val start = startOverride
        try { if (start != null) start(ctx, site) else SitePublish.start(ctx, site.name, site.files, site.ref) } catch (e: Throwable) {
            return HandsFree.show("site_publish", "❌ Publish shuru nahi hua: ${e.message?.take(80)}")
        }
        watch(ctx.applicationContext ?: ctx, site, since)
        return HandsFree.show("site_publish", "🚀 \"${site.name}\" publish kar rahi hoon — Friday Browser mein Netlify Drop khula hai, ZIP main khud daal rahi hoon. Link milte hi bolungi aur copy kar dungi.",
            "${site.name} publish kar rahi hoon. Link aate hi bataungi.", mapOf("title" to site.name, "status" to "started"))
    }

    /** Polls the publish record (written by the browser when Netlify answers) — no screen of ours needed for this part. */
    fun watch(ctx: Context, site: SitePick.Site, since: Long) {
        Thread {
            val end = System.currentTimeMillis() + watchMs
            while (System.currentTimeMillis() < end) {
                SitePick.newSince(site.ref, since, records(ctx))?.let { live(ctx, it, fresh = true); return@Thread }
                try { Thread.sleep(pollMs) } catch (_: InterruptedException) { return@Thread }
            }
            HandsFree.show("site_publish", "⏳ \"${site.name}\" ka link 4 minute mein nahi aaya. Friday Browser mein dekho (Netlify page) — publish wahin chal raha hai. Link aaye to \"last site publish karo\" dobara bolo, main copy kar dungi.",
                "Link abhi nahi aaya, browser mein dekh lo.")
        }.apply { isDaemon = true }.start()
    }
}
