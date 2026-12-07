package com.nishant.jarvis

import android.content.Context
import com.nishant.jarvis.V146T.C
import com.nishant.jarvis.V146T.F
import com.nishant.jarvis.V146T.H
import com.nishant.jarvis.V146T.J
import com.nishant.jarvis.V146T.O
import com.nishant.jarvis.V146T.S
import com.nishant.jarvis.V146T.b
import com.nishant.jarvis.V146T.e
import com.nishant.jarvis.V146T.i
import com.nishant.jarvis.V146T.k
import com.nishant.jarvis.V146T.r
import com.nishant.jarvis.V146T.s

/** v1.46 slice: FRIDAY + browser/PDF/links. Pure logic in V146FCore.kt, Android side in V146FAndroid.kt. */
object V146F : V146.Slice {
    private fun url(n: String, d: String, req: Boolean = false) = HfTools.P(n, "url", d, req)

    override val TOOLS: List<HfTools.T> = listOf(
        HfTools.T("friday_today_reel", F, "🎬 Aaj ki videos se reel", "Gallery's videos from today (or yesterday) → one reel, edited in the background (best scenes, music, captions); notification when ready, tap opens the video.",
            listOf(e("day", "which day", "aaj", "kal"), i("count", "max clips (2-10)")), S, H, false, "n:friday_today_reel",
            k("aaj ki videos se reel", "gallery se reel", "aaj ki video", "today reel", "kal ki videos"), k("gallery ki aaj ki videos se reel bana", "aaj ki saari videos jod ke reel banao")),
        HfTools.T("friday_creator_reel", F, "🎬 Creator Reel / Cartoon Short", "Edit his newest recording as a Creator Reel (face, hook, captions) or a faceless Cartoon Short, in the background, with the topic as the hook; notification when ready.",
            listOf(s("topic", "topic / hook text"), e("style", "look", "creator", "cartoon")), S, H, false, "n:friday_creator_reel",
            k("creator reel", "cartoon short", "faceless reel", "cartoon reel"), k("cricket pe creator reel bana", "ai tools topic pe cartoon short banao")),
        HfTools.T("friday_plan_reminders", F, "📅 Posting plan reminders", "A 7-day posting plan for a topic put into day-wise reminders at a time.",
            listOf(s("topic", "niche/topic"), s("time", "daily time like 6 baje"), i("days", "how many days")), S, H, false, "n:friday_plan_reminders",
            k("posting plan reminder", "content plan reminder", "roz post yaad", "posting reminder"), k("tech pe posting plan ke reminders laga do", "is hafte ka content plan reminders mein daal 7 baje")),
        HfTools.T("shop_compare", J, "🛒 Price compare", "Live prices for a product across Amazon, Flipkart, Croma (fashion: Myntra, Meesho) — cheapest first, spoken.",
            listOf(s("query", "product", true), s("sites", "sites, comma separated")), S, H, false, "n:shop_compare",
            k("price compare", "kahan sasta", "sabse sasta kahan", "sab site pe price", "compare karo"), k("redmi note 13 ka price sab site pe compare karo", "boat airdopes sabse sasta kahan hai"), listOf("title", "price", "url")),
        HfTools.T("price_watch", J, "📉 Price-drop watch", "Watch a product's price (checked every ~3 hours for 30 days); notification + voice when it goes below his target.",
            listOf(s("query", "product"), i("target", "price in rupees", true)), S, H, false, "n:price_watch",
            k("price kam ho to batana", "price drop", "price alert", "sasta ho to batana", "price watch"), k("is phone ka price 15000 se kam ho to batana", "redmi note 13 ka price 14000 se neeche aaye to alert karna")),
        HfTools.T("price_watch_list", J, "📉 Price watches", "Read out the price-drop watches with the last price seen.", emptyList(), S, H, false, "n:price_watch_list",
            k("price watch list", "kaun se price watch", "price alerts dikhao"), k("mere price watch dikhao", "kaun kaun se price alert lage hain")),
        HfTools.T("price_watch_stop", J, "📉 Price watch hatao", "Remove a price-drop watch (or all).", listOf(s("which", "product name or saare")), S, H, false, "n:price_watch_stop",
            k("price watch hatao", "price alert band", "price watch band"), k("redmi wala price watch hatao", "saare price alert band karo")),
        HfTools.T("pdf_ask", J, "📄 Downloads PDF se poocho", "Ask a question from the newest PDF in Downloads (or the last PDF chat document) without opening a screen; answer spoken.",
            listOf(s("question", "his question")), S, H, false, "n:pdf_ask",
            k("downloads ki pdf", "last pdf se", "latest pdf", "pdf se poocho"), k("downloads ki last pdf se poocho chapter 2 mein kya hai", "latest pdf se batao exam kab hai"), listOf("text")),
        HfTools.T("pdf_flashcards", J, "🃏 PDF se flashcards", "Flashcards from the newest Downloads PDF / notes (AI with a key, offline sentence rules without); copied.",
            listOf(i("count", "how many (default 10)")), S, H, false, "n:pdf_flashcards",
            k("flashcards", "flash cards", "revision cards"), k("is pdf se 10 flashcards bana", "notes se flashcards banao")),
        HfTools.T("pdf_quiz", J, "🧠 Quiz lo", "Voice quiz from the flashcards / newest PDF: asks question by question, listens, says right/wrong and the score.",
            listOf(i("count", "how many questions (default 5)")), S, O, false, "n:pdf_quiz",
            k("quiz lo", "mera quiz", "test lo", "quiz shuru"), k("quiz lo", "is pdf se 5 sawal ka quiz lo")),
        HfTools.T("link_reel_text", F, "🔗 Reel ka text", "Text of a reel/video link: Instagram caption without login (spoken words are not public — says so), YouTube transcript.",
            listOf(url("url", "the link")), S, H, false, "n:link_reel_text",
            k("reel ka transcript", "kya bola hai", "reel ka text", "transcript"), k("is reel ka transcript nikalo", "is reel mein kya bola hai"), listOf("text", "title")),
        HfTools.T("link_to_app", Persona.EDITH, "🔗 Video jaisa app", "Link → what the video shows → handed to Friday App Builder as the app request.",
            listOf(url("url", "the link")), S, H, false, "n:link_to_app",
            k("is video jaisa app", "reel jaisa app", "aisa app bana"), k("is video jaisa isha app bana", "is video jaisa edith app bana", "is reel jaisa app banao")),
        HfTools.T("link_to_reel", F, "🔗 Reel jaisa reel", "Link → its topic → Friday Creator Reel (or Cartoon Short) from his newest recording.",
            listOf(url("url", "the link"), e("style", "look", "creator", "cartoon")), S, H, false, "n:link_to_reel",
            k("is reel jaisa reel", "is video jaisa reel", "aisi reel bana"), k("is reel jaisa friday reel bana", "is video jaisa cartoon short bana"))
    )

    override val OVERRIDES: List<HfTools.T> = listOf(
        HfTools.T("post_schedule", F, "📤 Post schedule", "Queue Friday's latest video for YouTube Shorts / Instagram Reels at a time; at that time a spoken reminder + notification with the video and caption pre-filled in the share (his tap posts).",
            listOf(HfTools.P("when", "time", "date/time", true), e("platform", "where", "youtube", "instagram", "both"), s("caption", "caption (else FRIDAY writes it)")), C, H, false, "n:friday_post_schedule",
            k("post schedule", "post karo", "upload karo", "daal dena"), k("kal 6 baje ye reel instagram pe post schedule karo", "shorts pe shaam 7 baje upload schedule karo")),
        HfTools.T("comment_reply", F, "💬 Comment reply", "3 replies to a comment on his video (AI with any key, else ready templates by mood) — spoken, first one copied.",
            listOf(s("comment", "the comment", true)), S, H, false, "n:friday_comment_reply",
            k("comment reply", "comment ka jawab"), k("is comment ka reply likho bhai bakwas video", "comment ka jawab do nice video bro"), listOf("text")),
        HfTools.T("link_summary", J, "🔗 Link summary", "Summary of ANY link (web article, YouTube/Shorts transcript, Instagram caption) through his AI (any key), else an offline summary; short / full / key points; copied.",
            listOf(url("url", "the link", true), e("style", "how long", "short", "full", "points")), S, H, false, "n:link_summary_v2",
            k("summary", "is link", "is video ka summary", "summarize"), k("is video ka summary do", "ye link summarize karo points mein"), listOf("text", "title"))
    )

    // ------------------------------------------------------------------ offline routes (precise: each needs two signals)
    private fun has(re: String, t: String) = Regex(re).containsMatchIn(t)
    override fun route(t0: String, raw: String): HfRouter.Route? {
        val t = V146FText.norm(t0)
        // quiz state: a running voice quiz takes "quiz band"
        if (has("\\bquiz\\b", t) && has("\\b(?:lo|le|lena|lijiye|shuru|start|karo|chalu)\\b", t) && !has("\\b(?:app|application|game|banao|bana do|website|compose|mixer|block)\\b", t)) return r("pdf_quiz", mapOf("count" to V146FText.count(t, 5, 20).toString()))
        if (has("\\bflash ?cards?\\b|\\brevision cards?\\b", t) && !has("\\bapp\\b", t)) return r("pdf_flashcards", mapOf("count" to V146FText.count(t, 10).toString()))
        if (has("\\bpdf\\b", t) && has("\\b(?:downloads?|last|latest|aakhri|akhri|nayi|naya|recent|pichli)\\b", t) && has("\\b(?:poocho|pucho|puchho|puchhna|sawal|batao|bata|samjhao|samjha|kya likha|summary)\\b", t) && !has("\\b(?:dhundo|dhoondo|kholo|dikhao|share|delete|bhejo)\\b", t))
            return r("pdf_ask", mapOf("question" to raw.replace(Regex("(?i)^.*?\\bpdf\\b\\s*(?:se|mein|me|ko)?\\s*(?:poocho|pucho|puchho|batao|bata)?\\s*"), "").trim()))
        // links → chains
        if (has("\\b(?:is|iss|ye|yeh|us)\\s+(?:video|reel|link|short)\\s+(?:jaisa|jaisi|jaise|ke jaisa|ki tarah)\\b", t)) {
            if (has("\\bapp\\b", t) && has("\\b(?:bana|banao|banado|bana do|build)\\b", t)) return r("link_to_app", V146FText.url(raw)?.let { mapOf("url" to it) } ?: emptyMap())
            if (has("\\b(?:reel|short|cartoon)\\b", t) && has("\\b(?:bana|banao|banado|bana do)\\b", t) && !has("\\b(?:script|hook|caption|edit)\\b", t)) return r("link_to_reel", (V146FText.url(raw)?.let { mapOf("url" to it) } ?: emptyMap()) + (if (has("\\b(?:cartoon|faceless)\\b", t)) mapOf("style" to "cartoon") else emptyMap()))
        }
        if (has("\\b(?:reel|video|link|short)\\b", t) && has("\\b(?:transcript|kya bola|kya bol raha|kya bol rahi|bola hai|bol raha hai|text nikal|text nikalo|subtitles?)\\b", t)) return r("link_reel_text", V146FText.url(raw)?.let { mapOf("url" to it) } ?: emptyMap())
        if (has("\\b(?:link|url)\\b", t) && has("\\b(?:summary|summari[sz]e|summarise karo|saar|kya likha|samjhao|samjha do)\\b", t) && !has("\\b(?:pdf|page)\\b", t))
            return r("link_summary", (V146FText.url(raw)?.let { mapOf("url" to it) } ?: emptyMap()) + mapOf("style" to V146FSum.style(t)))
        // FRIDAY
        if (has("\\b(?:creator reel|cartoon short|cartoon reel|faceless (?:reel|short|video))\\b", t) && has("\\b(?:bana|banao|banado|bana do|chahiye|start)\\b", t))
            return r("friday_creator_reel", mapOf("topic" to V146FText.topic(t), "style" to if (has("\\b(?:cartoon|faceless)\\b", t)) "cartoon" else "creator"))
        if (has("\\b(?:videos?|clips?)\\b", t) && has("\\b(?:aaj ki|aaj wali|today|kal ki|kal wali|gallery)\\b", t) && has("\\b(?:reel|short)\\b", t) && has("\\b(?:bana|banao|banado|bana do|jod|edit)\\b", t) && !has("\\bphotos?\\b", t))
            return r("friday_today_reel", mapOf("day" to if (V146FMedia.isYesterday(t)) "kal" else "aaj"))
        if (has("\\b(?:posting plan|content plan|content calendar|post plan|posting)\\b", t) && has("\\b(?:reminders?|yaad dila|yaad dilana|alarm)\\b", t)) return r("friday_plan_reminders")
        // v1.62 (voice audit fix 5): "aaj ki reel banao", "friday aaj ka video banao" → today's clips as one reel
        if (has("\\baaj (?:ki|ka|ke|wali|wala) (?:reel|video|short|videos)\\b", t) && has("\\b(?:bana|banao|banado|bana do|bana de|chahiye|edit)\\b", t) && !has("\\b(?:idea|ideas|script|title|reminder|plan)\\b", t))
            return r("friday_today_reel", mapOf("day" to "aaj"))
        // v1.62: cartoon by voice — "is video ko cartoon mein badlo", "cartoon video banao", "cartoon wali video bana do" → his last edited video
        // through Edit Studio's "🎨 Cartoon mein badlo" (no edited video → Cartoon Short from his newest recording); "<topic> pe" → topic video
        if (has("\\b(?:cartoon|kartoon|animated)\\b", t) && has("\\b(?:badlo|badal|badal do|bana|banao|banado|bana do|bana de|convert|kar do|kardo|karo|wali|wala|chahiye)\\b", t) && !has("\\b(?:wallpaper|photo|image|character|chehra|face mode|sticker|avatar)\\b", t)) {
            val topic = V146FText.topic(t)
            val onTopic = has("\\b(?:pe|par|ke upar|ke baare mein|about|topic)\\b", t) && topic.isNotBlank()
            return r("friday_creator_reel", mapOf("style" to "cartoon", "topic" to if (onTopic) topic else "") + (if (onTopic) emptyMap() else mapOf("from" to "last_edit")))
        }
        // v1.62: "faceless channel ke liye video banao" (no topic yet → FRIDAY asks the topic by voice)
        if (has("\\bfaceless\\b", t) && has("\\b(?:video|videos|reel|short|content)\\b", t) && has("\\b(?:bana|banao|banado|bana do|bana de|chahiye)\\b", t)) {
            val topic = V146FText.topic(t).replace(Regex("\\b(?:faceless|channel|chanel|ke liye|liye|ek|video|videos)\\b"), " ").replace(Regex("\\s+"), " ").trim()
            return r("friday_creator_reel", mapOf("style" to "cartoon", "topic" to topic, "from" to "faceless"))
        }
        // shopping
        if (has("\\b(?:price|daam|dam|keemat|kimat)\\b", t) && has("\\b(?:watch|alert|track)\\b", t) && has("\\b(?:hatao|band|delete|cancel|stop|mitao)\\b", t)) return r("price_watch_stop", mapOf("which" to t))
        if (has("\\b(?:price|daam|keemat)\\s+(?:watch|watches|alerts?)\\b", t) && has("\\b(?:list|dikhao|dikha|kaun|kya|kitne|mere)\\b", t)) return r("price_watch_list")
        val target = V146FText.price(t)
        if (target != null && has("\\b(?:price|daam|dam|keemat|kimat|rate|sasta|sasti)\\b", t) && has("\\b(?:kam|neeche|niche|below|under|andar|gire|girega|drop)\\b", t) && has("\\b(?:batana|bata dena|bataiyo|batao|notify|alert|yaad|inform|bol dena|bolna)\\b", t))
            return r("price_watch", mapOf("target" to target.toString()) + (V146FText.product(t).takeIf { it.isNotBlank() }?.let { mapOf("query" to it) } ?: emptyMap()))
        // v1.62: "is phone ka price gire to batana" (no number yet → the tool asks the target); "iphone 15 ka sabse sasta price dhundo"
        if (target == null && has("\\b(?:price|daam|dam|keemat|kimat|rate)\\b", t) && has("\\b(?:gire|girega|kam ho|kam hoga|drop|neeche aaye|sasta ho)\\b", t) && has("\\b(?:batana|bata dena|batao|notify|alert|bol dena|bolna)\\b", t))
            return r("price_watch", V146FText.product(t).takeIf { it.isNotBlank() }?.let { mapOf("query" to it) } ?: emptyMap())
        if (has("\\b(?:sabse sasta|sabse sasti|sasta price|lowest price|best price|best deal|kam price)\\b", t) && has("\\b(?:dhundo|dhoondo|dhundho|search|batao|bata do|nikalo|kahan|chahiye|dikhao)\\b", t) && !has("\\b(?:screen|share price|stock|gold|petrol)\\b", t)) {
            val q = V146FText.product(t); if (q.isNotBlank()) return r("shop_compare", mapOf("query" to q)) }
        val sites = V146FText.sitesIn(t)
        if (sites.size <= 1 && !has("\\b(?:share price|stock|shares|sensex|nifty|bitcoin|gold|silver|petrol)\\b", t) &&
            (has("\\b(?:kahan|kaha|kidhar|kis site)\\b.*\\b(?:sasta|sasti|saste|kam price)\\b|\\bsabse sasta\\b.*\\b(?:kahan|kaha|site)\\b", t) ||
             (has("\\b(?:compare|comparison|tulna)\\b", t) && has("\\b(?:price|prices|daam|keemat)\\b", t) && (sites.isEmpty() || has("\\b(?:sab|saari|sari|har|sabhi|all)\\s+(?:site|sites|jagah)\\b", t))))) {
            val q = V146FText.product(t); if (q.isNotBlank()) return r("shop_compare", mapOf("query" to q))
        }
        if (sites.size >= 2 && has("\\b(?:compare|price|daam|sasta|kahan)\\b", t)) { val q = V146FText.product(t); if (q.isNotBlank()) return r("shop_compare", mapOf("query" to q, "sites" to sites.joinToString(","))) }
        return null
    }

    override fun native(ctx: Context, name: String, a: Map<String, String>, heard: String): HfResults.R? = when (name) {
        "friday_today_reel" -> V146FAndroid.todayReel(ctx, a, heard)
        "friday_creator_reel" -> V146FAndroid.creatorReel(ctx, a, heard)
        "friday_post_schedule" -> V146FAndroid.postSchedule(ctx, a, heard)
        "friday_comment_reply" -> V146FAndroid.commentReply(ctx, a, heard)
        "friday_plan_reminders" -> V146FAndroid.planReminders(ctx, a, heard)
        "shop_compare" -> V146FAndroid.compare(ctx, a, heard)
        "price_watch" -> V146FAndroid.watchAdd(ctx, a, heard)
        "price_watch_list" -> V146FAndroid.watchList(ctx)
        "price_watch_stop" -> V146FAndroid.watchStop(ctx, a, heard)
        "pdf_ask" -> V146FAndroid.pdfAsk(ctx, a, heard)
        "pdf_flashcards" -> V146FAndroid.flashcards(ctx, a, heard)
        "pdf_quiz" -> V146FAndroid.quizStart(ctx, a, heard)
        "link_reel_text" -> V146FAndroid.reelText(ctx, a, heard)
        "link_to_app" -> V146FAndroid.linkToApp(ctx, a, heard)
        "link_to_reel" -> V146FAndroid.linkToReel(ctx, a, heard)
        "link_summary_v2" -> V146FAndroid.linkSummary(ctx, a, heard)
        else -> null
    }
}
