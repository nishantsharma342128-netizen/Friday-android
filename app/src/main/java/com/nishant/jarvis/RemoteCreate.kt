package com.nishant.jarvis

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Build
import android.provider.MediaStore
import java.io.File
import java.util.Locale
import kotlin.random.Random

object RemotePersona {
    data class Routed(val persona: String?, val words: String)
    fun route(input: String): Routed {
        val m = Regex("(?is)^\\s*(FRIDAY|ISHA|" + IshaAlias.OLD_TAG + "|JARVIS)[,:]?\\s+(.+?)\\s*$").matchEntire(input.take(1200))
        return if (m != null) Routed(m.groupValues[1].lowercase(Locale.ROOT).let { if (it == "isha") Persona.EDITH else it }, m.groupValues[2]) else Routed(null, input.trim())
    }
    fun assistantReply(text: String) = listOf("🤖 Friday:", "🧡 Friday:", "💜 Friday:", "💜 " + IshaAlias.OLD_TAG + ":").any { text.trimStart().startsWith(it) }
    fun prefix(p: String) = when (p) { Persona.FRIDAY -> "🧡 FRIDAY: "; Persona.EDITH -> "💜 Friday: "; else -> "🤖 Friday: " }
}

/** A creation is never treated as a device command. Pure, conservative Hinglish classifier. */
object CreateIntent {
    enum class Kind { IMAGE, TEXT, SCENE, NONE }
    data class Intent(val kind: Kind, val prompt: String)
    fun classify(input: String): Intent {
        val s = input.trim().lowercase(Locale.ROOT)
        if (s.length < 4 || s.length > 900) return Intent(Kind.NONE, input)
        val create = Regex("(?i)\\b(?:bana|banao|banaao|banade|bana do|banado|create|generate|design|likh|likho|write|draft|draw|compose)\\b").containsMatchIn(s)
        if (!create) return Intent(Kind.NONE, input)
        val kind = when {
            Regex("(?i)\\b(?:script|caption|hook|code|python|java|kotlin|javascript|poem|kahani|story|text|lyrics|title|email|bio)\\b").containsMatchIn(s) -> Kind.TEXT
            Regex("(?i)\\b(?:3d|three d|3-d|reel|video|animation|animated)\\b").containsMatchIn(s) -> Kind.SCENE
            Regex("(?i)\\b(?:logo|thumbnail|image|photo|picture|poster|tasveer|art|drawing)\\b").containsMatchIn(s) -> Kind.IMAGE
            else -> Kind.NONE
        }
        return Intent(kind, input.trim())
    }
    /** Preserve words and URL/code fragments when possible; never send more than three at a time. */
    fun chunks(text: String, max: Int = 680): List<String> {
        val out = mutableListOf<String>(); var rest = text.trim()
        while (rest.isNotEmpty()) {
            if (rest.length <= max) { out.add(rest); break }
            val boundary = (max - 1 downTo max / 2).firstOrNull { i -> rest[i] == '\n' || rest[i] == ' ' }?.plus(1) ?: max
            out.add(rest.take(boundary)); rest = rest.drop(boundary)
        }
        return out
    }
}

/** All entry points call this only after RemoteSession.active and PIN/trusted-number checks. */
object RemoteCreation {
    private fun p(c: Context) = c.getSharedPreferences("remote_create_v118", Context.MODE_PRIVATE)
    fun persona(c: Context, sender: String): String = p(c).getString("persona:$sender", Persona.JARVIS) ?: Persona.JARVIS
    fun setPersona(c: Context, sender: String, who: String) { p(c).edit().putString("persona:$sender", who).apply() }
    fun pendingScene(c: Context) = p(c).getString("queued_scene", "") ?: ""
    fun clear(c: Context, sender: String) { p(c).edit().remove("persona:$sender").remove("remainder:$sender").apply() }
    fun continued(c: Context, src: RemoteEngine.Source): Boolean {
        val id = "${src.channel}:${src.sender}"
        if (!RemoteSession.active(c, id)) return false
        val remaining = p(c).getString("remainder:$id", "") ?: ""
        if (remaining.isBlank()) { RemoteEngine.send(c, src, RemotePersona.prefix(persona(c, id)) + "Aur kuch nahi bacha."); return true }
        sendChunks(c, src, persona(c, id), remaining); return true
    }
    private fun sendChunks(c: Context, src: RemoteEngine.Source, who: String, text: String) {
        val id = "${src.channel}:${src.sender}"
        val segments = CreateIntent.chunks(text)
        val first = segments.take(3); val rest = segments.drop(3).joinToString("")
        p(c).edit().putString("remainder:$id", rest).apply()
        first.forEachIndexed { i, segment ->
            if (!RemoteSession.active(c, id)) return
            RemoteEngine.send(c, src, RemotePersona.prefix(who) + segment + if (i == first.lastIndex && rest.isNotEmpty()) "\n(aur likho, aage ${if (who == Persona.JARVIS) "bhejunga" else "bhejungi"})" else "")
        }
    }
    fun create(c: Context, src: RemoteEngine.Source, who: String, intent: CreateIntent.Intent) {
        val id = "${src.channel}:${src.sender}"
        if (!RemoteSession.active(c, id) || !RemoteState.on(c)) return
        p(c).edit().remove("remainder:$id").apply()
        when (intent.kind) {
            CreateIntent.Kind.IMAGE -> {
                val url = ImageGen.pollinationsUrl(intent.prompt, Random.nextInt(1, 999_999))
                try {
                    val r = Net.getBytes(url, 90_000)
                    val image = r.code in 200..299 && r.type.startsWith("image/") && r.body.size in 5001..12_000_000 && BitmapFactory.decodeByteArray(r.body, 0, r.body.size) != null
                    if (!image) { RemoteEngine.send(c, src, RemotePersona.prefix(who) + "Image server ne image nahi di; abhi link nahi bhejungi. Thodi der baad try karo."); return }
                    val png = r.body.size > 8 && r.body.take(8) == listOf(137,80,78,71,13,10,26,10).map { it.toByte() }
                    val f = File(c.cacheDir, "remote_img_${System.currentTimeMillis()}.${if (png) "png" else "jpg"}")
                    f.writeBytes(r.body)
                    val saved = PublicFiles.saveImage(c, f, "JARVIS_remote_${System.currentTimeMillis()}.${if (png) "png" else "jpg"}", if (png) "image/png" else "image/jpeg")
                    f.delete()
                    if (!RemoteSession.active(c, id)) return
                    RemoteEngine.send(c, src, RemotePersona.prefix(who) + "Image bani${if (saved) ", Pictures/JARVIS mein save" else ", phone par save nahi hui"}: $url")
                } catch (_: Exception) { RemoteEngine.send(c, src, RemotePersona.prefix(who) + "Image server abhi nahi chal raha; baad mein try karo.") }
            }
            CreateIntent.Kind.TEXT -> {
                if (Prefs.apiKey.isBlank()) { RemoteEngine.send(c, src, RemotePersona.prefix(who) + "Text/code banane ke liye app Settings mein Gemini key daalo."); return }
                val hist = RemoteSession.history(c, "$id:$who")
                val prompt = "Remote creation via WhatsApp/SMS. You are ${who.uppercase(Locale.ROOT)}. ${Persona.promptLineFor(who, Masti.enabled(who))} Return useful finished text/code, never say you attached files. Hinglish unless user asks otherwise."
                val answer = try { Gemini.chat(intent.prompt, prompt, hist, false, BrainEngine.meter).text.trim() }
                    catch (e: NetError) { if (e.code == 429) "Gemini quota khatam hai; baad mein try karo." else "AI jawab nahi mila; net check karo." }
                    catch (_: Exception) { "AI jawab nahi mila; net check karo." }
                if (!RemoteSession.active(c, id)) return
                RemoteSession.append(c, "$id:$who", intent.prompt, answer)
                sendChunks(c, src, who, if (answer.length > 40_000) answer.take(39_950) + "\n[Output truncated at 40k chars]" else answer)
            }
            CreateIntent.Kind.SCENE -> queueScene(c, src, who, intent.prompt)
            else -> Unit
        }
    }
    private fun queueScene(c: Context, src: RemoteEngine.Source, who: String, prompt: String) {
        // Scene export samples WebGL frames from an Activity/WebView; Android cannot render that in a reliable locked-phone background service.
        val channel = "remote_creations"
        val mgr = c.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) mgr.createNotificationChannel(NotificationChannel(channel, "Friday creations", NotificationManager.IMPORTANCE_DEFAULT))
        val video = Regex("(?i)\\b(?:reel|video|animation)\\b").containsMatchIn(prompt)
        val launch = Intent(c, SceneActivity::class.java).putExtra(SceneActivity.EXTRA_PROMPT, prompt).putExtra(SceneActivity.EXTRA_VIDEO, video).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pending = PendingIntent.getActivity(c, 118, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        p(c).edit().putString("queued_scene", prompt.take(900)).apply()
        try { mgr.notify(118, Notification.Builder(c, channel).setSmallIcon(android.R.drawable.ic_menu_slideshow).setContentTitle("Friday scene ready to make")
            .setContentText("Unlock karke tap karo; 3D Studio mein export karna hoga").setContentIntent(pending).setAutoCancel(true).build()) } catch (_: Exception) {}
        RemoteEngine.send(c, src, RemotePersona.prefix(who) + "3D/reel abhi background mein export nahi ho sakti (WebGL ko unlocked screen chahiye). Request queue ki hai; phone unlock karke notification tap karo, Studio mein export karke Movies/Friday mein save karo. Abhi video bani nahi hai.")
    }
}
