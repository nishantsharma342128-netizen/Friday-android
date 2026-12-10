package com.nishant.jarvis

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.LinearLayout

/**
 * v1.53 (his 12:54 PM: "api key ka option jahan bhi hai use ai brain ke andar dal jahan par sari api keys ka option hai"):
 * EVERY key / token lives in 🧠 AI Brain. Other screens only show a "Key AI Brain mein hai →" link that opens it at the right box.
 * Keys stay password-masked and are never logged (only [mask]ed tails are shown).
 */
object KeyHome {
    /** The non-AI keys AI Brain now holds (id, emoji, title, help, where to get it). */
    data class Slot(val id: String, val emoji: String, val title: String, val help: String, val url: String)
    val SLOTS = listOf(
        Slot("pixabay", "🎞️", "Pixabay (stock clips)", "Viral Bright/Dark ke stock clips. pixabay.com/api/docs pe login → key copy → paste. Bina key: free Wikimedia clips.", "https://pixabay.com/api/docs/"),
        Slot("youtube", "▶️", "YouTube Data API key", "YouTube Automation ke liye. console.cloud.google.com → YouTube Data API v3 → Credentials → API key banao, yahan paste karo.", "https://console.cloud.google.com/apis/library/youtube.googleapis.com"),
        Slot("pexels", "🎞️", "Pexels (purani key)", "Sirf agar pehle se lagi hai — Pexels nayi key nahi deta.", "https://www.pexels.com/api/"),
        Slot("hf", "🧊", "Hugging Face token (HQ 3D)", "huggingface.co → Settings → Access Tokens → New (Read). Bina token ~1-2 HQ models/day.", "https://huggingface.co/settings/tokens"),
        Slot("telegram", "✈️", "Telegram bot token", "@BotFather → /newbot → jo token mile wo yahan. Save karte hi test hota hai.", "https://t.me/BotFather"),
        // v1.71 optional free-API keys (encrypted store, never in code). Bina key bhi movies (Wikipedia/TVmaze) aur cricket (Cricinfo RSS) chalte hain.
        Slot("tmdb", "🎬", "TMDB key (movies: rating, cast, OTT)", "themoviedb.org pe free account → Settings → API → API Key (v3) ya Read Access Token copy karke yahan paste karo. Isse rating, cast, trailer aur 'kis app pe hai' milta hai.", "https://www.themoviedb.org/settings/api"),
        Slot("omdb", "🎞️", "OMDb key (movies: IMDb rating)", "omdbapi.com/apikey.aspx pe FREE key lo (email pe aati hai, activate link dabao), phir yahan paste karo.", "https://www.omdbapi.com/apikey.aspx"),
        Slot("cricketdata", "🏏", "CricketData.org key (live score)", "cricketdata.org pe free sign up → dashboard se API key copy → yahan paste. Bina key: Cricinfo RSS se score.", "https://cricketdata.org/"),
    )
    /** Where each old screen's key box went (for the report / tests). */
    val MOVED = listOf("Gemini key: Saari settings → AI Brain (Gemini card)", "Pixabay + Pexels key: Saari settings → AI Brain", "HF token: Saari settings › Advanced → AI Brain",
        "Telegram bot token: Telegram screen → AI Brain", "Kaggle code: Saari settings › Advanced → AI Brain")

    fun get(ctx: Context, id: String): String = when (id) {
        "pixabay" -> Prefs.pixabayKey; "pexels" -> Prefs.pexelsKey; "hf" -> Prefs.hfToken; "youtube" -> Prefs.youtubeKey
        "telegram" -> if (TgVault.has(ctx)) "saved" else ""
        in com.nishant.jarvis.os.KarenApis.KEY_SLOTS -> com.nishant.jarvis.os.SecurityService.secret(ctx, com.nishant.jarvis.os.KarenApis.secretName(id))
        else -> ""
    }
    /** Saves one key; telegram goes through the bot vault (encrypted) and is then tested on the Telegram screen. */
    fun set(ctx: Context, id: String, v: String): Boolean = when (id) {
        "pixabay" -> { Prefs.pixabayKey = v.trim(); true }
        "pexels" -> { Prefs.pexelsKey = v.trim(); true }
        "youtube" -> { Prefs.youtubeKey = v.trim(); true }
        "hf" -> { Prefs.hfToken = v.trim(); true }
        "telegram" -> v.isNotBlank() && TgVault.looksLikeToken(v.trim()) && TgVault.save(ctx, v.trim())
        in com.nishant.jarvis.os.KarenApis.KEY_SLOTS -> v.trim().let { k -> if (k.length < 6 || k.length > 400 || k.any { it.isWhitespace() }) false
            else { com.nishant.jarvis.os.SecurityService.setSecret(ctx, com.nishant.jarvis.os.KarenApis.secretName(id), k); com.nishant.jarvis.os.KarenApis.clearCache(); true } }
        else -> false
    }
    fun mask(v: String) = if (v.isBlank()) "" else if (v == "saved") "🔒" else "••••" + v.takeLast(3)

    fun summary(ctx: Context): String {
        val n = (if (Prefs.apiKey.isNotBlank()) 1 else 0) + FreeAi.ALL.count { it.id != "gemini" && try { AiKeys.has(ctx, it.id) } catch (_: Throwable) { false } } +
            SLOTS.count { get(ctx, it.id).isNotBlank() }
        return if (Prefs.apiKey.isBlank()) "Gemini key nahi lagi · $n keys" else "$n keys lagi hui ✓"
    }

    fun open(a: Activity, focus: String? = null) {
        try { a.startActivity(Intent(a, AiBrainActivity::class.java).apply { if (focus != null) putExtra("focus", focus) }) } catch (_: Throwable) {}
    }

    /** "🔑 Key AI Brain mein hai →" link for screens that need a key. */
    fun link(a: Activity, focus: String, label: String): View = UiKit.ghost(a, "🔑 $label → AI Brain") { open(a, focus) }.apply { contentDescription = "key link $focus" }

    /** The AI Brain box with every non-AI key (password fields, Save per key, Kaggle code). */
    fun box(a: Activity, focus: String?, onSaved: () -> Unit): LinearLayout {
        val box = UiKit.box(a)
        box.tag = "other_keys_box"
        box.addView(UiKit.text(a, "🔑 Baaki keys (video, 3D, Telegram, movies, cricket)", 16f, bold = true))
        box.addView(UiKit.text(a, "Sab keys sirf yahin. Phone pe hi rehti hain, kisi ko mat bhejna.", 13f, UiKit.DIM))
        for (s in SLOTS) {
            if (s.id == "pexels" && Prefs.pexelsKey.isBlank()) continue
            val cur = get(a, s.id)
            box.addView(UiKit.text(a, "${s.emoji} ${s.title}" + if (cur.isNotBlank()) "  ✓ ${mask(cur)}" else "", 15f, if (cur.isNotBlank()) UiKit.OK else UiKit.TEXT, bold = true).apply { tag = "key_title_${s.id}" })
            if (focus == s.id || cur.isBlank()) box.addView(UiKit.text(a, s.help, 13f, UiKit.DIM))
            val f = UiKit.field(a, if (cur.isNotBlank()) "Saved — nayi paste karo to badlegi" else "Key yahan paste karo", "", password = true).apply { tag = "key_field_${s.id}" }
            box.addView(f, UiKit.lp(a, 4))
            val row = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(UiKit.secondary(a, "💾 Save") {
                val v = f.text.toString()
                if (v.isBlank()) return@secondary
                if (!set(a, s.id, v)) { android.widget.Toast.makeText(a, "Ye key sahi nahi lag rahi", android.widget.Toast.LENGTH_SHORT).show(); return@secondary }
                if (s.id == "telegram") try { a.startActivity(Intent(a, TelegramActivity::class.java).putExtra("testToken", true)) } catch (_: Throwable) {}
                onSaved()
            }, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(UiKit.ghost(a, "Key lo ↗") { try { a.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(s.url))) } catch (_: Throwable) {} }, LinearLayout.LayoutParams(0, -2, 1f))
            box.addView(row)
        }
        // Kaggle notebook code (AI Photo Edit) — moved here from Advanced settings
        try { KaggleUi.settings(a, box) } catch (_: Throwable) {}
        return box
    }
}
