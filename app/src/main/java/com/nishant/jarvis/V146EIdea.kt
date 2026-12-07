package com.nishant.jarvis

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

// =============================================================================== v1.46 EDITH Idea Lab (his ask, Oct 31 6:29 PM)
/**
 * "EDITH ko product strategist banao — code se pehle pura plan, phir waitlist page se idea test" (the way BolCut was planned for him).
 *  - idea_plan: research (DuckDuckGo instant answer + Wikipedia summary, free, no key) + his AI Brain → problem, users, 3–5 competitors and
 *    what they lack, USP, MVP vs later, free stack, money, risks, 7-day launch plan, 5 names + tagline, honest 0–10 score with why.
 *    Saved (filesDir/edith_ideas), shown on a card screen (IdeaPlanActivity), PDF (BuildSheet pages), short Hinglish summary spoken.
 *    No AI key → a structured template with the questions he must answer (said honestly, no fake score).
 *  - idea_best: 5 ranked ideas with one line why (AI; offline: a small curated bank).
 *  - idea_test_page: a waitlist landing page (hero, 3 benefits, email signup via Formsubmit — free, no key) saved as an EDITH web
 *    project, so the existing publish flow ("last site publish karo", CONFIRM) puts it live.
 *  - idea_validate: what to measure + a build / tweak / not-yet verdict from the numbers he speaks.
 *  - "ab isko banao" → app_build with the plan's MVP features.
 */
object IdeaLab {
    data class Comp(val name: String, val lacks: String)
    data class Plan(val id: String, val idea: String, val problem: String, val users: String, val competitors: List<Comp>, val usp: String,
                    val mvp: List<String>, val later: List<String>, val stack: List<String>, val money: List<String>, val risks: List<String>,
                    val week: List<String>, val names: List<String>, val tagline: String, val score: Int, val why: String,
                    val sources: List<String> = emptyList(), val ai: Boolean = true, val at: Long = 0L) {
        val title: String get() = names.firstOrNull()?.takeIf { it.isNotBlank() } ?: idea.take(30)
        fun toJson(): String = JSONObject().put("id", id).put("idea", idea).put("problem", problem).put("users", users)
            .put("competitors", JSONArray().apply { competitors.forEach { put(JSONObject().put("name", it.name).put("lacks", it.lacks)) } })
            .put("usp", usp).put("mvp", JSONArray(mvp)).put("later", JSONArray(later)).put("stack", JSONArray(stack)).put("money", JSONArray(money))
            .put("risks", JSONArray(risks)).put("week", JSONArray(week)).put("names", JSONArray(names)).put("tagline", tagline).put("score", score)
            .put("why", why).put("sources", JSONArray(sources)).put("ai", ai).put("at", at).toString()
    }
    data class Idea(val idea: String, val why: String, val score: Int)

    private fun strs(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.opt(it)?.let { v -> if (v is JSONObject) v.optString("name", v.toString()) else v.toString() } }.map { it.trim() }.filter { it.isNotBlank() }

    fun parse(text: String, idea: String, id: String, at: Long, sources: List<String> = emptyList()): Plan? {
        val j = JsonFix.obj(text) ?: return null
        val comps = j.optJSONArray("competitors")?.let { a -> (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { Comp(it.optString("name").trim(), it.optString("lacks").trim()) } ?: a.optString(i)?.let { Comp(it, "") } } }?.filter { it.name.isNotBlank() } ?: emptyList()
        val p = Plan(id, j.optString("idea").ifBlank { idea }, j.optString("problem"), j.optString("users"), comps.take(5), j.optString("usp"), strs(j.optJSONArray("mvp")), strs(j.optJSONArray("later")),
            strs(j.optJSONArray("stack")), strs(j.optJSONArray("money")), strs(j.optJSONArray("risks")), strs(j.optJSONArray("week")).take(7), strs(j.optJSONArray("names")).take(5),
            j.optString("tagline"), j.optInt("score", -1).coerceIn(-1, 10), j.optString("why"), (sources + strs(j.optJSONArray("sources"))).distinct(), true, at)
        return p.takeIf { it.problem.isNotBlank() && it.mvp.isNotEmpty() }
    }
    fun fromJson(s: String): Plan? = try { val j = JSONObject(s); parse(s, j.optString("idea"), j.optString("id"), j.optLong("at"))?.copy(ai = j.optBoolean("ai", true)) } catch (_: Exception) { null }

    const val SYSTEM = "You are Friday, a sharp product strategist for an Indian solo creator-developer (Android phone only, free tools, Hinglish). Be honest: say clearly when an idea is weak. Reply with JSON only."
    fun prompt(idea: String, research: String): String = """Idea from Nishant: "$idea"
Research notes (may be empty, from DuckDuckGo/Wikipedia):
$research

Make a startup plan BEFORE any code. JSON only, exactly these keys:
{"idea":"one line","problem":"the real pain, 1-2 lines","users":"who exactly, India first","competitors":[{"name":"real product","lacks":"what it misses"}],
"usp":"why his is different","mvp":["3-5 features for week 1"],"later":["after launch"],"stack":["free tools only"],"money":["how it earns"],
"risks":["top risks"],"week":["Day 1: ...","Day 2: ...","... Day 7: launch"],"names":["5 short brandable names"],"tagline":"6-8 words",
"score":0-10,"why":"honest reason for the score"}
3 to 5 real competitors. Hinglish (Roman) is fine for text."""

    fun bestPrompt(topic: String) = """Nishant (Indian YouTube/Instagram creator who builds Android apps on his phone with free tools) asks for app/product ideas${if (topic.isNotBlank()) " about: \"$topic\"" else ""}.
Give the 5 best ideas ranked best first. JSON only: {"ideas":[{"idea":"name: one line","why":"one honest line why it would or would not work","score":0-10}]}"""
    fun parseBest(text: String): List<Idea> {
        val a = JsonFix.obj(text)?.optJSONArray("ideas") ?: (JsonFix.parse(text) as? JSONArray) ?: return emptyList()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { Idea(it.optString("idea").trim(), it.optString("why").trim(), it.optInt("score", -1)) }.filter { it.idea.isNotBlank() }.take(5)
    }

    /** No AI key: honest offline bank (no research, no fake numbers). */
    val BANK = listOf(
        Idea("BolCut: bolke video edit (auto cuts, captions, b-roll)", "Creators ka sabse bada dard editing time hai; CapCut bhari hai aur Hindi voice-command nahi samajhta.", 8),
        Idea("Caption + hashtag maker for Hindi reels", "Roz ka kaam, chhota scope, jaldi ban sakta hai; par free tools bahut hain, USP chahiye (Hinglish tone).", 6),
        Idea("Thumbnail A/B tester for small YouTubers", "Real problem; par YouTube ka apna test feature aa gaya hai, isliye sirf chhote channels ke liye.", 5),
        Idea("Local dukaan ka WhatsApp order catalogue app", "India mein lakhon dukaanein; par bechna (sales) mushkil, tech asaan.", 7),
        Idea("Exam revision flashcards from notes photo", "Students har saal; OCR + flashcards free mein ho jaata hai; competition Quizlet/Notion, par Hindi/Hinglish kam.", 7),
        Idea("Gym diary with voice logging (Hinglish)", "Voice se set/reps likhna asaan; par retention mushkil, log 2 hafte mein chhod dete hain.", 5),
        Idea("Paisa tracker from SMS (UPI) with Hinglish summary", "Sabko chahiye; par bank SMS read permission Play Store pe sensitive hai.", 6),
        Idea("Reel script generator from a YouTube link", "Creators ke liye fast; AI key ka kharcha aur copyright dhyan rakhna padega.", 6))
    fun offlineBest(topic: String): List<Idea> {
        val t = topic.lowercase(Locale.ROOT)
        val words = t.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 3 }
        return BANK.sortedByDescending { i -> words.count { i.idea.lowercase(Locale.ROOT).contains(it) || i.why.lowercase(Locale.ROOT).contains(it) } * 10 + i.score }.take(5)
    }

    fun offline(idea: String, id: String, at: Long): Plan = Plan(id, idea,
        "❓ Kis cheez ka dard hai? (khud likho: kaun, kab, kitna pareshan)", "❓ Kaun use karega? (umar, shehar, kaam)",
        listOf(Comp("❓ 3 milte-julte apps Play Store pe dhundo", "har ek mein kya kami hai likho")),
        "❓ Tumhara app alag kyun hai — ek line mein",
        listOf("Sirf 1 main kaam jo dard mitaye", "Simple login-free start", "Share button (log khud failayenge)"),
        listOf("Account + cloud sync", "Premium features"),
        listOf("Android: Friday App Builder (Kotlin/Java) + CodeAssist", "Website: Friday web + Netlify (free)", "Waitlist: Formsubmit (free)"),
        listOf("Free + ads", "Premium ₹49–99/maheena", "Creators ke liye one-time pack"),
        listOf("Koi use na kare (test pehle)", "Bade apps copy kar lein", "Free AI limits"),
        listOf("Day 1: 5 logon se baat, dard pakka karo", "Day 2: naam + waitlist page (\"idea test karo\")", "Day 3: 1 reel/teaser post", "Day 4: signups dekho, page sudhaaro",
            "Day 5: MVP ka 1 screen (\"ab isko banao\")", "Day 6: 5 logon ko test karwao", "Day 7: decide — build / badlo / chhodo"),
        listOf(idea.split(' ').firstOrNull()?.replaceFirstChar { it.uppercase() } ?: "MyApp"), "❓ 6-8 shabd ki tagline", -1,
        "AI key nahi hai, isliye research aur score nahi kiya — ye khali template hai. Settings → 🧠 AI Brain mein free key daalo to Friday pura plan banayega.", emptyList(), false, at)

    fun text(p: Plan): String = buildString {
        append("🧠 ${p.title}${if (p.tagline.isNotBlank() && !p.tagline.startsWith("❓")) " — ${p.tagline}" else ""}\n")
        if (p.score >= 0) append("⭐ Score: ${p.score}/10 — ${p.why}\n") else append("ℹ️ ${p.why}\n")
        append("\n😣 Problem: ${p.problem}\n👥 Kiske liye: ${p.users}\n")
        append("\n🏁 Competitors:\n"); p.competitors.forEach { append("• ${it.name}${if (it.lacks.isNotBlank()) " — kami: ${it.lacks}" else ""}\n") }
        append("\n💎 USP: ${p.usp}\n")
        append("\n🚀 MVP (pehle):\n"); p.mvp.forEach { append("• $it\n") }
        if (p.later.isNotEmpty()) { append("⏭️ Baad mein: ${p.later.joinToString(", ")}\n") }
        append("\n🧰 Free stack: ${p.stack.joinToString(" · ")}\n💰 Paise: ${p.money.joinToString(" · ")}\n⚠️ Risks: ${p.risks.joinToString(" · ")}\n")
        append("\n📅 1 hafte ka launch plan:\n"); p.week.forEach { append("• $it\n") }
        if (p.names.isNotEmpty()) append("\n🏷️ Naam: ${p.names.joinToString(", ")}\n")
        if (p.sources.isNotEmpty()) append("\n🔎 Research: ${p.sources.joinToString(", ")} + AI ki jaankari (live check nahi)\n")
        append("\nAage: \"idea test karo\" (waitlist page) · \"ab isko banao\" (app)")
    }
    fun spoken(p: Plan): String = if (p.score < 0) "AI key ke bina sirf template bana, score nahi diya. Screen pe sawal hain, unke jawab likho."
        else "${p.title}: score ${p.score} out of 10. ${p.why.split(Regex("(?<=[.!?])\\s")).first().take(140)} Pehle banana: ${p.mvp.take(3).joinToString(", ").take(140)}. Pura plan screen pe hai."

    fun buildRequest(p: Plan): String = "${p.title} app: ${p.idea.take(120)}. Pehle sirf ye MVP features: ${p.mvp.take(5).joinToString("; ")}"

    // ---------------------------------------------------------------- waitlist page
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    fun validEmail(e: String?) = e != null && Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$").matches(e.trim())
    fun landing(p: Plan, email: String): String {
        val benefits = (p.mvp.take(3) + listOf("Free mein shuru", "Hindi/Hinglish mein", "Phone pe hi")).take(3)
        val tag = p.tagline.takeIf { it.isNotBlank() && !it.startsWith("❓") } ?: p.idea.take(80)
        return """<!doctype html>
<html lang="hi"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>${esc(p.title)} — waitlist</title><meta name="description" content="${esc(tag)}">
<style>
*{box-sizing:border-box}body{margin:0;font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;background:#0b1020;color:#e8ecf8}
.hero{padding:56px 22px 36px;text-align:center;background:radial-gradient(circle at 30% 0,#3b2bd9 0,#0b1020 60%)}
h1{font-size:40px;margin:0 0 10px}.tag{font-size:19px;color:#b9c3e6;max-width:560px;margin:0 auto 26px}
form{display:flex;gap:8px;max-width:440px;margin:0 auto;flex-wrap:wrap;justify-content:center}
input[type=email]{flex:1;min-width:220px;padding:14px;border-radius:12px;border:1px solid #39436b;background:#141a33;color:#fff;font-size:16px}
button{padding:14px 20px;border:0;border-radius:12px;background:#7c5cff;color:#fff;font-weight:700;font-size:16px}
.b{display:grid;gap:14px;max-width:880px;margin:30px auto;padding:0 18px;grid-template-columns:repeat(auto-fit,minmax(220px,1fr))}
.c{background:#141a33;border:1px solid #262f55;border-radius:16px;padding:18px}.c b{display:block;font-size:17px;margin-bottom:6px}
.n{font-size:13px;color:#8d97bd;text-align:center;margin:10px}footer{text-align:center;color:#6c769c;font-size:13px;padding:24px}
</style></head><body>
<section class="hero"><h1>${esc(p.title)}</h1><p class="tag">${esc(tag)}</p>
<form action="https://formsubmit.co/${esc(email.trim())}" method="POST">
<input type="hidden" name="_subject" value="${esc(p.title)} waitlist signup"><input type="hidden" name="_template" value="table"><input type="text" name="_honey" style="display:none">
<input type="email" name="email" placeholder="Tumhara email" required><button type="submit">Waitlist join karo</button></form>
<p class="n">Launch pe sabse pehle tumhe batayenge. Spam nahi.</p></section>
<section class="b">${benefits.mapIndexed { i, s -> "<div class=\"c\"><b>${listOf("⚡", "🎯", "💸")[i]} ${esc(s.substringBefore(":").take(40))}</b>${esc(s.take(140))}</div>" }.joinToString("")}</section>
<footer>${esc(p.title)} · made with JARVIS (JARVIS)</footer>
</body></html>
"""
    }

    // ---------------------------------------------------------------- validate
    data class Numbers(val visitors: Int?, val signups: Int?, val views: Int?, val comments: Int?)
    private fun n(t: String, words: String): Int? = Regex("(\\d[\\d,]*(?:\\.\\d+)?)\\s*(k|hazaar|hazar|thousand)?\\s*(?:$words)\\b").find(t)?.let { m ->
        val v = m.groupValues[1].replace(",", "").toDouble(); (if (m.groupValues[2].isNotBlank()) v * 1000 else v).toInt() }
    fun numbers(text: String): Numbers { val t = text.lowercase(Locale.ROOT)
        return Numbers(n(t, "visitors?|visits?|log aaye|log aye|page views?|clicks?"), n(t, "sign ?ups?|signup|emails?|log jude|waitlist"), n(t, "views?|reach|log ne dekha"), n(t, "comments?|comment")) }
    enum class Verdict { BUILD, TWEAK, NOT_YET, UNKNOWN }
    fun verdict(x: Numbers): Pair<Verdict, String> {
        val s = x.signups ?: return Verdict.UNKNOWN to "Signups ka number bolo (jaise \"40 signups, 300 visitors\")."
        val base = x.visitors ?: x.views
        val conv = if (base != null && base > 0) s.toDouble() / base else null
        val pct = conv?.let { String.format(Locale.ENGLISH, "%.1f%%", it * 100) }
        return when {
            s >= 100 || (conv != null && conv >= 0.10 && s >= 30) -> Verdict.BUILD to "✅ Banao! $s signups${pct?.let { " ($it conversion)" } ?: ""} — log sach mein chahte hain. MVP shuru karo: \"ab isko banao\"."
            s >= 30 || (conv != null && conv >= 0.04) -> Verdict.TWEAK to "🟡 Thoda badlo, phir test: $s signups${pct?.let { " ($it)" } ?: ""}. Headline/USP badlo, 1 aur reel dalo, 1 hafte baad dobara naapo."
            else -> Verdict.NOT_YET to "🔴 Abhi mat banao: sirf $s signups${pct?.let { " ($it)" } ?: ""}. Dard ya log galat ho sakte hain — 5 logon se baat karo, idea badlo ya doosra idea try karo."
        }
    }
    const val CHECKLIST = "🧪 Idea test checklist (7 din):\n1. Waitlist signups — target 100\n2. Page visitors → signup % (10%+ = acha, 4% se kam = kamzor)\n3. 1 teaser reel: views + kitne log \"link do / kab aayega\" bolte hain\n4. Comments mein \"chahiye\" wale kitne\n5. 5 logon se poocho: kya ₹49 denge?\nNumbers aaye to bolo: \"idea result: 300 visitors, 40 signups, 12 comments\" — main bataungi banana hai ya nahi."
}

/** Saved plans: filesDir/edith_ideas/<id>.json, last id in prefs. */
object IdeaStore {
    private fun dir(ctx: Context) = File(ctx.filesDir, "edith_ideas").apply { mkdirs() }
    private fun sp(ctx: Context) = ctx.getSharedPreferences("edith_ideas", Context.MODE_PRIVATE)
    fun save(ctx: Context, p: IdeaLab.Plan) { File(dir(ctx), p.id + ".json").writeText(p.toJson()); sp(ctx).edit().putString("last", p.id).putLong("at", System.currentTimeMillis()).apply() }
    fun get(ctx: Context, id: String?): IdeaLab.Plan? = id?.let { try { IdeaLab.fromJson(File(dir(ctx), it.replace(Regex("[^A-Za-z0-9_-]"), "") + ".json").readText()) } catch (_: Exception) { null } }
    fun last(ctx: Context): IdeaLab.Plan? = get(ctx, sp(ctx).getString("last", null))
    /** "ab isko banao" means the plan only if it was the last EDITH thing (3 h). */
    fun recent(ctx: Context): IdeaLab.Plan? = if (System.currentTimeMillis() - sp(ctx).getLong("at", 0L) < 3 * 3600_000L) last(ctx) else null
    fun all(ctx: Context): List<IdeaLab.Plan> = (dir(ctx).listFiles() ?: emptyArray()).mapNotNull { try { IdeaLab.fromJson(it.readText()) } catch (_: Exception) { null } }.sortedByDescending { it.at }
}

object EdithIdeas {
    /** Tests: AI answer for (system, user). */
    @Volatile var aiOverride: ((String, String) -> String)? = null
    @Volatile var fetch: LiveInfo.Fetch = LiveInfo.Fetch { Net.get(it) }

    private fun ai(ctx: Context, system: String, user: String, accept: (String) -> Boolean): String? {
        aiOverride?.let { return it(system, user) }
        if (!ForgeEngine.hasKey()) return null
        return AiBrainRuntime.call(ctx, FreeAi.Role.PLAN, system, user, 3500, accept).text
    }
    fun research(idea: String): Pair<String, List<String>> {
        val notes = ArrayList<String>(); val src = ArrayList<String>()
        for (q in listOf(idea, "$idea app")) try { LiveInfo.ddg(q, fetch)?.let { notes += "${it.source}: ${it.text.take(400)}"; src += it.source } } catch (_: Throwable) {}
        try { LiveInfo.wiki(idea, fetch)?.let { notes += "Wikipedia: ${it.text.take(500)}"; src += "Wikipedia" } } catch (_: Throwable) {}
        return notes.distinct().joinToString("\n") to src.distinct()
    }
    fun cleanIdea(heard: String): String = heard.replace(Regex("(?i)^(?:edith|jarvis)[ ,]+"), "").replace(Regex("(?i)\\b(?:mera|mere paas|ek)?\\s*(?:app ka |startup ka |business ka )?idea (?:hai|he|ye hai)\\s*(?:ki|ke)?\\s*"), "")
        .replace(Regex("(?i)\\b(?:is idea pe|iska|is pe)?\\s*(?:pura )?plan (?:bana|banao|bana do|do)\\b"), "").replace(Regex("\\s+"), " ").trim(' ', ',', '.', ':').ifBlank { heard }

    fun open(ctx: Context, p: IdeaLab.Plan) { try { ctx.startActivity(Intent(ctx, IdeaPlanActivity::class.java).putExtra(IdeaPlanActivity.EXTRA_ID, p.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Throwable) {} }

    fun plan(ctx: Context, idea0: String, openScreen: Boolean = true): HfResults.R {
        val idea = cleanIdea(idea0)
        val id = ForgeStore.newId(); val now = System.currentTimeMillis()
        val (notes, src) = if (aiOverride != null || ForgeEngine.hasKey()) research(idea) else "" to emptyList()
        val reply = try { ai(ctx, IdeaLab.SYSTEM, IdeaLab.prompt(idea, notes)) { IdeaLab.parse(it, idea, id, now) != null } } catch (_: Throwable) { null }
        val p = reply?.let { IdeaLab.parse(it, idea, id, now, src) } ?: IdeaLab.offline(idea, id, now)
        IdeaStore.save(ctx, p)
        val pdf = try { BuildSheet.writeBlocks(ctx, IdeaPdf.blocks(p), p.title, Forge.folderName(p.title) + "_idea_plan.pdf").first } catch (_: Throwable) { null }
        if (openScreen) open(ctx, p)
        return HandsFree.show("idea_plan", IdeaLab.text(p) + (pdf?.let { "\n📄 PDF: ${it.name} (\"plan ki PDF share karo\" se bhejo)" } ?: ""), IdeaLab.spoken(p),
            mapOf("title" to p.title, "score" to p.score.toString(), "id" to p.id, "text" to IdeaLab.text(p), "file" to (pdf?.absolutePath ?: "")))
    }

    fun best(ctx: Context, topic: String): HfResults.R {
        val t = topic.replace(Regex("(?i)\\b(?:edith|jarvis|best|top|5|paanch|kuch|app|apps|ideas?|do|de|dena|batao|chahiye|mujhe|koi|accha|acha|achha)\\b"), " ").replace(Regex("\\s+"), " ").trim()
        val list = try { ai(ctx, IdeaLab.SYSTEM, IdeaLab.bestPrompt(t)) { IdeaLab.parseBest(it).size >= 3 }?.let { IdeaLab.parseBest(it) } } catch (_: Throwable) { null }
        val ideas = list?.takeIf { it.size >= 3 } ?: IdeaLab.offlineBest(t)
        val txt = "💡 ${if (list != null) "5 best ideas" else "5 ideas (offline list — AI key se research wale aayenge)"}${if (t.isNotBlank()) " ($t)" else ""}:\n" +
            ideas.mapIndexed { i, x -> "${i + 1}. ${x.idea}${if (x.score >= 0) " — ${x.score}/10" else ""}\n   ${x.why}" }.joinToString("\n") + "\n\nKisi pe pura plan: \"${ideas.first().idea.substringBefore(":").take(30)} idea pe plan banao\""
        return HandsFree.show("idea_best", txt, "Sabse accha: ${ideas.first().idea.substringBefore(":").take(60)}. ${ideas.first().why.take(120)} Baaki chaar screen pe hain.",
            mapOf("text" to txt, "title" to ideas.first().idea))
    }

    fun testPage(ctx: Context, email0: String?): HfResults.R {
        val p = IdeaStore.last(ctx) ?: return HandsFree.show("idea_test_page", "🧪 Pehle idea ka plan banao: \"app ka idea hai … is pe plan banao\". Phir \"idea test karo\".", "Pehle idea ka plan banao.")
        val email = email0?.trim()?.takeIf { IdeaLab.validEmail(it) } ?: Prefs.myEmail.takeIf { IdeaLab.validEmail(it) }
            ?: return HandsFree.show("idea_test_page", "📧 Signups kis email pe aayein? Bolo: \"waitlist page bana, email tumhara@gmail.com\" (Formsubmit, free, koi key nahi — pehle signup pe wo ek confirm mail bhejta hai, use ek baar haan kar dena).", "Signups kis email pe aayein? Email bolo.")
        val html = IdeaLab.landing(p, email)
        val proj = EdithStore.create(ctx, p.title + " Waitlist", "web")
        EdithStore.save(ctx, proj.copy(files = mapOf("index.html" to html), updated = System.currentTimeMillis()))
        return HandsFree.show("idea_test_page", "🧪 \"${p.title}\" ka waitlist page ready (Friday web projects mein): hero + 3 fayde + email signup → $email.\n🚀 Live karne ke liye bolo \"last site publish karo\" (pehle poochungi). Phir 7 din numbers naapo — \"idea validate\" bolo checklist ke liye.",
            "Waitlist page ban gaya. Live karna ho to bolo, last site publish karo.", mapOf("title" to p.title, "project" to proj.id, "email" to email))
    }

    fun validate(ctx: Context, heard: String): HfResults.R {
        val x = IdeaLab.numbers(heard)
        if (x.signups == null) return HandsFree.show("idea_validate", IdeaLab.CHECKLIST, "Saat din mein ye naapo: signups, visitors, reel ke comments. Numbers bolo to verdict dungi.")
        val (v, line) = IdeaLab.verdict(x)
        val name = IdeaStore.last(ctx)?.title ?: "Idea"
        return HandsFree.show("idea_validate", "📊 $name: $line", line.replace(Regex("[✅🟡🔴]"), "").take(200), mapOf("verdict" to v.name, "title" to name))
    }

    fun buildIt(ctx: Context): HfResults.R {
        val p = IdeaStore.last(ctx) ?: return HandsFree.show("app_build", "Pehle idea ka plan banao, phir \"ab isko banao\".", "Pehle idea ka plan banao.")
        return EdithVoice.build(ctx, IdeaLab.buildRequest(p), null, null, null)
    }
}

object IdeaPdf {
    fun blocks(p: IdeaLab.Plan): List<BuildSheet.Block> {
        val b = ArrayList<BuildSheet.Block>()
        b += BuildSheet.Block("h1", p.title + if (p.tagline.isNotBlank() && !p.tagline.startsWith("❓")) " — ${p.tagline}" else "")
        b += BuildSheet.Block("p", if (p.score >= 0) "Friday Idea Lab · Score ${p.score}/10 — ${p.why}" else "Friday Idea Lab · ${p.why}")
        fun sec(h: String, items: List<String>) { if (items.isNotEmpty()) { b += BuildSheet.Block("h2", h); items.forEach { b += BuildSheet.Block("p", "• $it") } } }
        sec("Problem", listOf(p.problem)); sec("Kiske liye", listOf(p.users))
        sec("Competitors", p.competitors.map { it.name + if (it.lacks.isNotBlank()) " — kami: ${it.lacks}" else "" })
        sec("USP", listOf(p.usp)); sec("MVP (pehle)", p.mvp); sec("Baad mein", p.later); sec("Free stack", p.stack); sec("Paise", p.money)
        sec("Risks", p.risks); sec("7 din ka launch plan", p.week); sec("Naam", p.names); sec("Research", p.sources)
        return b
    }
}

/** The plan as a card screen (tiny orb rule untouched: this is a normal app screen he opens from the result). */
class IdeaPlanActivity : Activity() {
    companion object { const val EXTRA_ID = "idea_id" }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val p = IdeaStore.get(this, intent.getStringExtra(EXTRA_ID)) ?: IdeaStore.last(this)
        setContentView(ScrollView(this).apply { setBackgroundColor(Color.rgb(11, 16, 32)); addView(if (p == null) TextView(this@IdeaPlanActivity).apply { text = "Koi plan nahi"; setTextColor(Color.WHITE) } else IdeaCard.view(this@IdeaPlanActivity, p) { act -> action(p, act) }) })
    }
    private fun action(p: IdeaLab.Plan, act: String) {
        when (act) {
            "pdf" -> try { val f = BuildSheet.writeBlocks(this, IdeaPdf.blocks(p), p.title, Forge.folderName(p.title) + "_idea_plan.pdf").first; PowerPack.shareFile(this, f) } catch (_: Throwable) {}
            "test" -> Thread { EdithIdeas.testPage(applicationContext, null) }.start()
            "build" -> Thread { EdithIdeas.buildIt(applicationContext) }.start()
        }
    }
}

object IdeaCard {
    fun view(ctx: Context, p: IdeaLab.Plan, onAction: (String) -> Unit): View {
        fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()
        fun tv(s: CharSequence, sp: Float, color: Int, bold: Boolean = false) = TextView(ctx).apply { text = s; textSize = sp; setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD; setLineSpacing(0f, 1.15f) }
        fun box(bg: Int, r: Int = 18) = GradientDrawable().apply { setColor(bg); cornerRadius = dp(r).toFloat() }
        val root = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(18), dp(16), dp(24)) }
        val head = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.rgb(59, 43, 217), Color.rgb(20, 26, 51))).apply { cornerRadius = dp(22).toFloat() }; setPadding(dp(18), dp(18), dp(18), dp(18)) }
        head.addView(tv("🧠 Friday Idea Lab", 12f, Color.rgb(185, 195, 230), true))
        head.addView(tv(p.title, 26f, Color.WHITE, true))
        if (p.tagline.isNotBlank() && !p.tagline.startsWith("❓")) head.addView(tv(p.tagline, 15f, Color.rgb(220, 226, 250)))
        val score = if (p.score >= 0) "${p.score}/10" else "—"
        head.addView(LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(12), 0, 0)
            addView(tv(score, 30f, if (p.score >= 7) Color.rgb(61, 220, 151) else if (p.score >= 4) Color.rgb(255, 214, 10) else Color.rgb(255, 107, 107), true).apply { setPadding(0, 0, dp(12), 0) })
            addView(tv(p.why.take(180), 13f, Color.rgb(220, 226, 250)), LinearLayout.LayoutParams(0, -2, 1f)) })
        root.addView(head)
        fun section(emoji: String, title: String, lines: List<String>) {
            if (lines.isEmpty()) return
            val c = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; background = box(Color.rgb(20, 26, 51)); setPadding(dp(14), dp(12), dp(14), dp(12)) }
            c.addView(tv("$emoji $title", 14.5f, Color.rgb(140, 160, 255), true))
            lines.forEach { c.addView(tv("• $it", 13.5f, Color.rgb(232, 236, 248)).apply { setPadding(0, dp(3), 0, 0) }) }
            root.addView(c, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        }
        section("😣", "Problem", listOf(p.problem)); section("👥", "Kiske liye", listOf(p.users))
        section("🏁", "Competitors", p.competitors.map { "${it.name}${if (it.lacks.isNotBlank()) " — kami: ${it.lacks}" else ""}" })
        section("💎", "USP", listOf(p.usp)); section("🚀", "MVP (pehle)", p.mvp); section("💰", "Paise", p.money); section("⚠️", "Risks", p.risks)
        section("📅", "7 din ka plan", p.week); section("🏷️", "Naam", listOf(p.names.joinToString(", ")))
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(14), 0, 0) }
        for ((label, act) in listOf("📄 PDF" to "pdf", "🧪 Test page" to "test", "📱 Ab banao" to "build")) row.addView(tv(label, 14f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER; background = box(if (act == "build") Color.rgb(124, 92, 255) else Color.rgb(38, 47, 85), 22); setPadding(dp(8), dp(12), dp(8), dp(12)); setOnClickListener { onAction(act) } },
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
        root.addView(row)
        return root
    }
}
