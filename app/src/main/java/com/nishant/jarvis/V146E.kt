package com.nishant.jarvis

import android.content.Context

/**
 * v1.46 slice: EDITH coding ("EDITH coding bhot advance").
 *  - app_build / app_edit → headless (EdithVoice: ForgeEngine without a screen, progress notification, CodeAssist + Dekho actions, undo kept)
 *  - code_run → Python by voice through Code Studio's runner (EdithCode / PyVoice), spoken output
 *  - site_publish → the newest EDITH website through the v1.30 publish flow, URL spoken + copied (EdithPublish)
 *  - design_buy / design_pdf / design_pdf_share → Gadget Designer shop links + PDF build sheet (EdithGadget)
 */
object V146E : V146.Slice {
    private val E = V146T.E; private val S = V146T.S; private val C = V146T.C
    private val H = V146T.H; private val SC = V146T.SC; private val X = V146T.X

    override val TOOLS: List<HfTools.T> = listOf(
        HfTools.T("code_run", E, "🐍 Python chalao", "Run a Python program by voice (his copied code, the last code, or Friday writes it: tables, factorial, primes… offline; anything else with his AI key) on Code Studio's free online runner and speak the output.",
            listOf(V146T.s("request", "what the program should do, or 'ye code chalao'", true), V146T.s("code", "exact Python code, if he dictated it")), S, H, false, "n:e_code_run",
            V146T.k("python chalao", "code chalao", "python mein print", "program chalao", "run karo", "पाइथन"), V146T.k("python mein 1 se 10 tak table print karo", "ye python code chalao"), listOf("stdout", "code")),
        HfTools.T("design_buy", E, "🛒 Parts kahan milenge", "Shopping links (Robu.in / Amazon.in / Flipkart search) + price estimate for every part of his current gadget/robot design.",
            listOf(V146T.s("idea", "a ready design name, blank = current design")), S, H, false, "n:e_design_buy",
            V146T.k("parts kahan milenge", "parts kahan se", "saman kahan", "parts ke link", "kharidna"), V146T.k("is gadget ke parts kahan milenge", "robot ke parts ke links do"), listOf("text", "url")),
        HfTools.T("design_pdf", E, "📄 Build sheet PDF", "PDF build sheet of his current gadget/robot design (parts table with qty + ₹ estimate, wiring, steps, code), saved to Download/Friday and opened.",
            listOf(V146T.s("idea", "a ready design name, blank = current design")), S, H, false, "n:e_design_pdf",
            V146T.k("build sheet", "pdf bana", "design ki pdf", "parts ki pdf"), V146T.k("build sheet PDF bana", "is robot ki pdf bana do"), listOf("file", "pages")),
        HfTools.T("design_pdf_share", E, "📤 Build sheet share", "Make the build sheet PDF and open the share sheet (WhatsApp / Drive / anyone).",
            listOf(V146T.s("idea", "a ready design name, blank = current design")), C, X, false, "n:e_design_share",
            V146T.k("build sheet share", "pdf bhejo", "pdf share karo"), V146T.k("build sheet share karo", "robot ki pdf whatsapp pe bhejo"), listOf("file")),
        // v1.62 (voice audit row 127): the hacker + design guard on demand for his last EDITH website/app (was: only inside a build)
        HfTools.T("edith_guard", E, "🛡️ Hacker check", "Runs Friday's hacker check (exposed keys, unsafe scripts/forms, http links) + design check on his latest Friday website/app; safe fixes applied offline and saved.",
            emptyList(), S, H, false, "n:e_guard", V146T.k("hacker check", "security check", "hack check", "site safe hai", "website security"), V146T.k("website ka security check karo", "hacker check karo meri site pe"), listOf("text")),
        // 🧠 EDITH Idea Lab (his ask Oct 31, 6:29 PM: "pehle product strategist, phir code")
        HfTools.T("idea_plan", E, "🧠 Idea plan", "Friday researches his app/product idea and makes a full plan BEFORE code: problem, users, 3-5 competitors + what they lack, USP, MVP vs later, free stack, money, risks, 7-day launch plan, 5 names + tagline, honest 0-10 score. Card screen + PDF + spoken summary.",
            listOf(V146T.s("idea", "the idea in his words", true)), S, H, false, "n:e_idea_plan",
            V146T.k("app ka idea hai", "is idea pe plan", "idea ka plan", "startup idea", "business plan"), V146T.k("app ka idea hai bolke video edit karne wala, is pe plan banao", "is idea pe plan bana: gym diary voice se"), listOf("title", "score")),
        HfTools.T("idea_best", E, "💡 Best ideas", "5 ranked app/product ideas (optionally on a topic), each with one honest line why it would or wouldn't work.",
            listOf(V146T.s("topic", "topic, blank = any")), S, H, false, "n:e_idea_best",
            V146T.k("best idea do", "kuch app idea do", "kya banau", "app ideas batao"), V146T.k("kuch app idea do creators ke liye", "best app ideas batao"), listOf("title")),
        HfTools.T("idea_test_page", E, "🧪 Idea test page", "Waitlist landing page for his last idea plan (hero, 3 benefits, free email signup via Formsubmit to his email), saved as an Friday website — publish separately (asks first).",
            listOf(V146T.s("email", "where signups arrive, blank = his saved email")), S, H, false, "n:e_idea_test",
            V146T.k("idea test karo", "waitlist page", "landing page idea", "idea ko test"), V146T.k("idea test karo", "waitlist page bana, email nishant@gmail.com"), listOf("project")),
        HfTools.T("idea_validate", E, "📊 Idea validate", "What to measure for 7 days, or a build / tweak / not-yet verdict from the numbers he says (signups, visitors, views, comments).",
            listOf(V146T.s("result", "his numbers in words, blank = checklist")), S, H, false, "n:e_idea_validate",
            V146T.k("idea validate", "idea result", "banau ya nahi", "signups aaye"), V146T.k("idea result: 300 visitors, 40 signups", "idea validate kaise karun"), listOf("verdict")),
        HfTools.T("idea_pdf_share", E, "📤 Plan PDF share", "Share his last idea plan as a PDF (share sheet).", emptyList(), C, X, false, "n:e_idea_share",
            V146T.k("plan ki pdf", "idea ki pdf share", "plan bhejo"), V146T.k("plan ki pdf share karo", "idea ki pdf whatsapp pe bhejo"), listOf("file")),
    )

    override val OVERRIDES: List<HfTools.T> = listOf(
        HfTools.T("app_build", E, "📱 App Builder", "Build an Android app with Friday (AI or ready template) in Java/Kotlin/Compose with the Design Kit — fully in the background (no screen): progress in a notification, then 'CodeAssist mein kholo' / 'Dekho'.",
            listOf(V146T.s("request", "what app", true), V146T.e("stack", "language", "java", "kotlin", "compose", "auto"), V146T.e("palette", "colour", "ocean", "sunset", "mint", "purple", "dark"),
                V146T.e("ui_style", "UI style", "modern", "minimal", "glass", "playful")), S, H, false, "n:e_app_build",
            V146T.k("app banao", "android app", "application banao", "apk", "app bana do"), V146T.k("ek calculator app banao", "kotlin mein todo app banao sunset colour mein"), listOf("project")),
        HfTools.T("app_edit", E, "✏️ App badlo", "Change his LAST Friday app in the background (dark mode, button colour, new login screen…) — files changed are listed, undo works.",
            listOf(V146T.s("change", "the change", true)), S, H, false, "n:e_app_edit",
            V146T.k("is app mein", "isme", "app mein add", "app badlo", "button ka color"), V146T.k("isme dark mode add karo", "button ka color blue karo"), listOf("project", "files_changed")),
        HfTools.T("site_publish", E, "🚀 Website publish", "Put his newest Friday website live (free Netlify link via Friday Browser); the link is spoken and copied. Public → asks first.",
            emptyList(), C, SC, false, "n:e_site_publish",
            V146T.k("publish", "live karo", "website live", "site publish"), V146T.k("last site publish karo", "meri website live karo"), listOf("url")),
    )

    // ---------------------------------------------------------------- offline routing (precise: only clear EDITH asks)
    private val RUNV = Regex("\\b(?:chalao|chala do|chala de|chalaao|run karo|run kar do|run kar|run|execute karo|execute|print karo|print kar do|print karwao|output batao|output dikhao|output kya)\\b")
    private val PY = Regex("\\b(?:python|pyhton|pythan|paython|py|पाइथन)\\b")
    /** Bare "python code chalao" (nothing to run named, no "ye/is") = open Code Studio, as in v1.45. */
    private val BARE_PY = Regex("^(?:(?:edith|jarvis|bhai|boss|zara|please)\\s+)*(?:python|pyhton|pythan|paython|py|पाइथन)(?:\\s+(?:code|program|script|studio))?\\s+(?:chalao|chala do|chala de|chalaao|run karo|run kar do|run kar|run|kholo)$")
    private val THIS_CODE = Regex("^(?:edith\\s+|jarvis\\s+)?(?:ye|yeh|is|iss|isko|ise|copied|clipboard (?:wala|ka)|mera|last)\\s+(?:python\\s+)?(?:code|program|script)(?:\\s+ko)?\\s+(?:chalao|chala do|chala ke dikhao|run karo|run kar do|chalake dikhao)\\b")
    private val SITE = Regex("\\b(?:site|website|web site|webpage|web page|portfolio|landing page|वेबसाइट)\\b")
    private val PUB = Regex("\\b(?:publish|live|online|internet pe daalo|netlify)\\b")
    private val NOT_SITE = Regex("\\b(?:video|reel|post|youtube|instagram|insta|story|status|match|stream)\\b")
    private val PARTS = Regex("\\b(?:parts|part|components|component|saman|samaan|saaman|cheezein)\\b")
    private val BUY = Regex("\\b(?:kahan milenge|kaha milenge|kahan se milenge|kahan se lu|kahan se le|kahan milega|kaha milega|kharid\\w*|buy|shopping|order|links?|online kahan)\\b")
    private val NOT_GADGET = Regex("\\b(?:phone|mobile|laptop|bike|scooter|tv|fridge|ac|car ke spare|bhai)\\b")
    private val SHEET = Regex("\\b(?:build sheet|buildsheet|build guide pdf|design ki pdf|robot ki pdf|gadget ki pdf|parts ki pdf|wiring ki pdf|project ki pdf)\\b")
    private val PDFW = Regex("\\bpdf\\b")
    private val GADGET = Regex("\\b(?:gadget|robot|design|arduino|esp32|project|wiring|parts)\\b")
    private val SHARE = Regex("\\b(?:share|bhejo|bhej do|send|whatsapp)\\b")
    private val POLISH = Regex("\\b(?:ui sudhaar\\w*|ui sudhar\\w*|design (?:acha|achha|accha) karo|ui better|restyle|ui polish)\\b")
    private val UI_NOUN = Regex("\\b(?:button|buttons|colou?r|rang|dark mode|light mode|theme|screen|login|signup|page|font|text size|icon|background|header|navbar|menu|splash|settings screen)\\b")
    private val EDIT_VERB = Regex("\\b(?:add karo|add kar do|add kardo|daalo|dalo|daal do|laga do|lagao|jodo|jod do|hata do|hatao|badlo|badal do|change karo|change kar do|karo|kar do|bana do|banao)\\b")
    private val NOT_EDIT = Regex("\\b(?:on|off|band|chalu|start|stop)\\s+(?:karo|kar do|kardo|kar de)\\b|\\b(?:jarvis|wallpaper|phone ka|phone ki|mobile ka|youtube|insta|video|reel|whatsapp|website|site|torch|brightness|volume|wifi|bluetooth|hud|overlay)\\b")

    private fun ctxActive(): Pair<Boolean, Boolean> = try {
        val c = AppCtx.ctx; if (c == null) false to false else (ForgeStore.active(c) || EdithVoice.running) to ForgeStore.list(c).isNotEmpty()
    } catch (_: Throwable) { false to false }

    private val IDEA_PLAN = Regex("\\b(?:(?:app|startup|business|product|mera|meri|ek|naya)\\s+(?:ka\\s+)?idea (?:hai|he)|idea (?:hai|he) ki|is idea (?:pe|par|ka)|idea (?:pe|par) (?:pura )?plan|idea ka (?:pura |business )?plan|plan bana(?:o|do)? (?:is|mere) idea|startup plan|product strategy)\\b")
    private val IDEA_BEST = Regex("\\b(?:best (?:app |startup )?ideas?|top (?:5 |paanch )?(?:app )?ideas?|kuch (?:app |startup |naya )?ideas? (?:do|de|batao|chahiye|dena)|(?:app|startup|business) ideas? (?:do|de|batao|chahiye|dena)|kya banau|kya banaun|kaunsa app banau|kaun sa app banau|kaunsa app banaun)\\b")
    private val NOT_IDEA = Regex("\\b(?:video|reel|youtube|content|post|caption|thumbnail|shorts|story)\\b")
    private val IDEA_TEST = Regex("\\b(?:idea (?:ko )?test|test (?:karo|kar do) (?:idea|is idea)|waitlist (?:page|website|site)|idea ka (?:landing|waitlist) page)\\b")
    private val IDEA_VAL = Regex("\\b(?:idea (?:validate|result|ka result)|validate (?:karo|idea)|(?:banau|banaun|build karun|banana chahiye) ya nahi|signups? (?:aaye|aye|hue))\\b")
    private val IDEA_PDF = Regex("\\b(?:plan|idea) ki pdf\\b")
    private val BUILD_IT = Regex("^(?:ab |to |toh |chalo |theek hai )?(?:isko|ise|is idea ko|iska app|is idea ka app|plan wala app|is plan ka app)\\s+(?:banao|bana do|bana de|build karo|bana)\\b")
    private val EMAIL = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    fun emailIn(s: String) = EMAIL.find(s)?.value

    private val GUARDW = Regex("\\b(?:hacker|hackers|hack|hacking|hacked|security|secure|surakshit|safe)\\b")
    private val GUARD_ON = Regex("\\b(?:website|site|web|app|page|project|edith)\\b")
    override fun route(t: String, raw: String): HfRouter.Route? {
        // v1.62: "website ka security check karo", "hacker check karo meri site pe", "koi hack to nahi kar raha (meri site)"
        if (GUARDW.containsMatchIn(t) && (GUARD_ON.containsMatchIn(t) || Regex("\\b(?:hacker check|security check|hack check|koi hack)\\b").containsMatchIn(t)) &&
            Regex("\\b(?:check|scan|jaanch|jaanch|dekho|dekh lo|karo|kar do|to nahi|hai kya|safe)\\b").containsMatchIn(t) && !Regex("\\b(?:phone|mobile|wifi|whatsapp|instagram|account|password|gmail)\\b").containsMatchIn(t))
            return V146T.r("edith_guard", via = "v1.62 isha guard")
        // 🧠 Idea Lab (before the builders: "is idea pe plan bana" is a plan, not an app)
        if (BUILD_IT.containsMatchIn(t)) { val p = try { AppCtx.ctx?.let { IdeaStore.recent(it) } } catch (_: Throwable) { null }
            if (p != null) return V146T.r("app_build", mapOf("request" to IdeaLab.buildRequest(p)), "v1.46 isha idea") }
        if (IDEA_PDF.containsMatchIn(t) && !GADGET.containsMatchIn(t.replace("project", ""))) return V146T.r("idea_pdf_share", via = "v1.46 isha idea")
        if (IDEA_TEST.containsMatchIn(t)) return V146T.r("idea_test_page", emailIn(raw)?.let { mapOf("email" to it) } ?: emptyMap(), "v1.46 isha idea")
        if (IDEA_VAL.containsMatchIn(t)) return V146T.r("idea_validate", mapOf("result" to raw), "v1.46 isha idea")
        if (IDEA_BEST.containsMatchIn(t) && !NOT_IDEA.containsMatchIn(t)) return V146T.r("idea_best", mapOf("topic" to raw), "v1.46 isha idea")
        if (IDEA_PLAN.containsMatchIn(t)) return V146T.r("idea_plan", mapOf("idea" to raw), "v1.46 isha idea")
        // 🐍 python by voice
        if ((PY.containsMatchIn(t) && RUNV.containsMatchIn(t) && !BARE_PY.matches(t.trim())) || THIS_CODE.containsMatchIn(t)) return V146T.r("code_run", mapOf("request" to raw), "v1.46 isha")
        // 🛒 / 📄 gadget
        if (PARTS.containsMatchIn(t) && BUY.containsMatchIn(t) && !NOT_GADGET.containsMatchIn(t) && !SITE.containsMatchIn(t)) return V146T.r("design_buy", via = "v1.46 isha")
        if (SHEET.containsMatchIn(t) || (PDFW.containsMatchIn(t) && GADGET.containsMatchIn(t) && Regex("\\b(?:bana|banao|bana do|banado|chahiye|do|de do|share|bhejo)\\b").containsMatchIn(t)))
            return V146T.r(if (SHARE.containsMatchIn(t)) "design_pdf_share" else "design_pdf", via = "v1.46 isha")
        // 🚀 website
        if (SITE.containsMatchIn(t) && PUB.containsMatchIn(t) && Regex("\\b(?:karo|kar do|kardo|kar de|karna|chahiye|daalo|publish)\\b").containsMatchIn(t) && !NOT_SITE.containsMatchIn(t) && !Regex("\\b(?:banao|bana do|bana)\\b").containsMatchIn(t))
            return V146T.r("site_publish", via = "v1.46 isha")
        // 📱 app build / edit (the App Builder's own parser, then the headless tools)
        val (active, has) = ctxActive()
        val a = try { ForgeParser.parse(raw, ForgeParser.Ctx(active = active, hasProjects = has)) } catch (_: Throwable) { null }
        if (a != null) when (a.kind) {
            ForgeParser.Kind.BUILD -> if (!Mixer.wants(raw) && !POLISH.containsMatchIn(t)) return V146T.r("app_build", mapOf("request" to raw), "v1.46 isha")
            ForgeParser.Kind.EDIT -> if (!POLISH.containsMatchIn(t)) return V146T.r("app_edit", mapOf("change" to raw), "v1.46 isha")
            else -> return null
        }
        // "button ka color blue karo" / "login screen add karo" right after working on an app
        if (active && UI_NOUN.containsMatchIn(t) && EDIT_VERB.containsMatchIn(t) && !NOT_EDIT.containsMatchIn(t) && !POLISH.containsMatchIn(t)) return V146T.r("app_edit", mapOf("change" to raw), "v1.46 isha (last app)")
        return null
    }

    override fun native(ctx: Context, name: String, a: Map<String, String>, heard: String): HfResults.R? = when (name) {
        "e_app_build" -> EdithVoice.build(ctx, a["request"].orEmpty().ifBlank { heard }, a["stack"], a["palette"], a["ui_style"])
        "e_app_edit" -> EdithVoice.edit(ctx, a["change"].orEmpty().ifBlank { heard })
        "e_site_publish" -> EdithPublish.publishLast(ctx)
        "e_guard" -> EdithGuardVoice.run(ctx)
        "e_code_run" -> EdithCode.run(ctx, a["request"].orEmpty().ifBlank { heard }, a["code"])
        "e_design_buy" -> EdithGadget.shop(ctx, a["idea"])
        "e_design_pdf" -> EdithGadget.pdf(ctx, a["idea"], share = false)
        "e_design_share" -> EdithGadget.pdf(ctx, a["idea"], share = true)
        "e_idea_plan" -> EdithIdeas.plan(ctx, a["idea"].orEmpty().ifBlank { heard })
        "e_idea_best" -> EdithIdeas.best(ctx, a["topic"].orEmpty().ifBlank { heard })
        "e_idea_test" -> EdithIdeas.testPage(ctx, a["email"]?.takeIf { it.isNotBlank() } ?: emailIn(heard))
        "e_idea_validate" -> EdithIdeas.validate(ctx, a["result"].orEmpty().ifBlank { heard })
        "e_idea_share" -> IdeaStore.last(ctx)?.let { p -> val f = BuildSheet.writeBlocks(ctx, IdeaPdf.blocks(p), p.title, Forge.folderName(p.title) + "_idea_plan.pdf").first
            try { PowerPack.shareFile(ctx, f) } catch (_: Throwable) {}
            HandsFree.show("idea_pdf_share", "📤 \"${p.title}\" plan ki PDF — share sheet khula, app chuno.", "Plan ki PDF share kar rahi hoon.", mapOf("file" to f.absolutePath)) }
            ?: HandsFree.show("idea_pdf_share", "Pehle idea ka plan banao: \"app ka idea hai … is pe plan banao\".", "Pehle idea ka plan banao.")
        else -> null
    }
}


/** v1.62: EDITH's hacker + design check on demand (the same EdithGuard the builds use; deterministic fixes only, no AI call, no key). */
object EdithGuardVoice {
    fun run(ctx: Context): HfResults.R {
        val p = try { EdithStore.all(ctx).filter { it.files.isNotEmpty() }.maxByOrNull { it.updated } } catch (_: Throwable) { null }
            ?: return HandsFree.show("edith_guard", "🛡️ Abhi koi Friday website ya app nahi hai. Pehle bolo \"meri dukaan ki website banao\", phir hacker check karunga.", "Pehle Friday se website banwao, phir check karunga.")
        val (fixed, notes) = try { EdithGuard.autoFix(p.files) } catch (_: Throwable) { p.files to emptyList() }
        if (fixed != p.files) try { EdithStore.save(ctx, p.copy(files = fixed, updated = System.currentTimeMillis())) } catch (_: Throwable) {}
        val rep = EdithGuard.review(fixed)
        val text = "🛡️ ${p.name}: ${rep.line()}" + (if (notes.isNotEmpty()) "\nTheek kiya: " + notes.take(5).joinToString(", ") else "") +
            (if (!rep.securityOk) "\nBaaki: Friday mein bolo \"hacker issues theek karo\"." else "")
        val spoken = if (rep.ok) "${p.name} check kar li. Hacker check aur design check dono theek hain." else "${p.name} mein kuch issue mile, list screen pe hai."
        return HandsFree.show("edith_guard", text, spoken)
    }
}
