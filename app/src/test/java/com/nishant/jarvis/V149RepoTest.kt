package com.nishant.jarvis

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** v1.49 EDITH Repo AI — pure logic on REAL GitHub API responses (needle, Obtainium, awesome-python, fetched 2026-11-01) + real APK manifests checked against aapt2. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class V149RepoTest {
    private val NOW = java.time.Instant.parse("2026-11-01T02:00:00Z").toEpochMilli()
    private fun res(p: String): String = javaClass.classLoader!!.getResourceAsStream("v149/$p")!!.bufferedReader().readText()
    private fun bytes(p: String): ByteArray = javaClass.classLoader!!.getResourceAsStream("v149/$p")!!.readBytes()
    private fun has(p: String) = javaClass.classLoader!!.getResource("v149/$p") != null
    private val app: android.app.Application get() = org.robolectric.RuntimeEnvironment.getApplication()

    /** Serves the saved GitHub responses like api.github.com / raw.githubusercontent.com would. */
    private val urls = ArrayList<String>()
    private fun mock(limit: Boolean = false) {
        RepoNet.now = { NOW }
        RepoNet.http = { u ->
            urls += u
            val api = Regex("https://api\\.github\\.com/repos/([^/]+)/([^/?]+)(.*)").find(u)
            val raw = Regex("https://raw\\.githubusercontent\\.com/([^/]+)/([^/]+)/[^/]+/(.+)").find(u)
            when {
                limit && u.contains("api.github.com") -> RepoNet.Resp(403, "{\"message\":\"API rate limit exceeded\"}", mapOf("x-ratelimit-remaining" to "0", "x-ratelimit-reset" to ((NOW / 1000) + 1500).toString()))
                api != null -> { val d = "${api.groupValues[1]}~${api.groupValues[2]}"; val rest = api.groupValues[3]
                    val f = when { rest.isEmpty() -> "meta.json"; rest.startsWith("/git/trees") -> "tree.json"; rest.startsWith("/releases") -> "releases.json"; else -> "" }
                    if (f.isNotEmpty() && has("$d/$f")) RepoNet.Resp(200, res("$d/$f"), mapOf("x-ratelimit-remaining" to "50")) else RepoNet.Resp(404, "{\"message\":\"Not Found\"}", emptyMap()) }
                raw != null -> { val p = "${raw.groupValues[1]}~${raw.groupValues[2]}/${android.net.Uri.decode(raw.groupValues[3])}"; if (has(p)) RepoNet.Resp(200, res(p), emptyMap()) else RepoNet.Resp(404, "404", emptyMap()) }
                else -> RepoNet.Resp(404, "", emptyMap())
            }
        }
    }
    @Before fun setUp() { Prefs.init(app); File(app.filesDir, "repoai").deleteRecursively(); urls.clear(); RepoNet.calls = 0 }
    @After fun tearDown() { RepoNet.http = { throw IllegalStateException("no net in tests") }; RepoNet.now = { System.currentTimeMillis() }; RepoAiActivity.syncForTests = false; RepoAiActivity.aiForTests = null; V149Repo.enabled = true }
    private fun load(r: String): RepoData { mock(); return RepoNet.load(app, RepoLink.parse("https://github.com/$r")!!) }

    // ---------------------------------------------------------------- links
    @Test fun githubLinksInEveryShape() {
        val cases = mapOf(
            "https://github.com/cactus-compute/needle" to "cactus-compute/needle",
            "github.com/cactus-compute/needle" to "cactus-compute/needle",
            "https://www.github.com/ImranR98/Obtainium/releases/latest" to "ImranR98/Obtainium",
            "http://m.github.com/vinta/awesome-python#readme" to "vinta/awesome-python",
            "https://github.com/user/my.repo.git" to "user/my.repo",
            "https://github.com/a-b/c_d/tree/main/src/x.py" to "a-b/c_d",
            "https://github.com/a/b/blob/master/notebook.ipynb?plain=1" to "a/b",
            "git clone https://github.com/torvalds/linux.git" to "torvalds/linux",
            "git@github.com:openai/whisper.git" to "openai/whisper",
            "https://raw.githubusercontent.com/owner/repo/main/README.md" to "owner/repo",
            "https://afshinm.github.io/cactus-needle/" to "afshinm/cactus-needle",
            "(see https://github.com/foo/bar)." to "foo/bar")
        for ((t, want) in cases) assertEquals(t, want, RepoLink.parse(t)?.full)
        for (bad in listOf("https://github.com/features/copilot", "https://github.com/topics/python", "https://github.com/login", "https://github.com/trending/python", "hello 24/7 support", "https://gitlab.com/a/b", "github.com", "https://github.com/sponsors/foo"))
            assertNull(bad, RepoLink.parse(bad))
    }

    @Test fun linkInsideAnInstagramCaption() {
        val cap = "🚀 This tiny AI runs on your phone without internet!! 🤯\n\nRepo 👉 github.com/cactus-compute/needle ✅\n\nFollow @codewithx for more 🔥 #ai #github #android"
        assertEquals("cactus-compute/needle", RepoLink.parse(cap)?.full)
        val two = "1️⃣ https://github.com/vinta/awesome-python\n2️⃣ github.com/ImranR98/Obtainium\n3️⃣ https://github.com/vinta/awesome-python (again)"
        assertEquals(listOf("vinta/awesome-python", "ImranR98/Obtainium"), RepoLink.findAll(two).map { it.full })
        // no link, but "github" + owner/repo in the caption
        assertEquals("cactus-compute/needle", RepoLink.parse("Comment 'AI' and check GitHub: cactus-compute/needle 🔥")?.full)
        assertNull(RepoLink.parse("Mai roz 24/7 coding karta hu, 1/2 ghanta break"))
        assertTrue(RepoLink.isInstagram("https://www.instagram.com/reel/De55SxmBC8S/?rpxt=ZHd4N3UweW51NWR4"))
        assertTrue(RepoLink.isRepoLink("dekho ye https://github.com/a/b"))
        assertFalse(RepoLink.isRepoLink("github kholo"))
    }

    @Test fun instagramReelResolvesThroughItsCaption() {
        mock()
        RepoFind.page = { u -> if (u.contains("instagram.com")) "<html><head><meta property=\"og:title\" content=\"Code With X on Instagram: &quot;offline AI 🤯 github.com/cactus-compute/needle&quot;\"><meta property=\"og:description\" content=\"12K likes - codewithx on November 1, 2026: &quot;offline AI 🤯 github.com/cactus-compute/needle&quot;\"></head></html>" else "" }
        val r = RepoFind.resolve("https://www.instagram.com/reel/De55SxmBC8S/?rpxt=ZHd4N3UweW51NWR4")
        assertEquals("cactus-compute/needle", (r as RepoFind.R.One).ref.full)
        RepoFind.page = { "<html><title>Instagram</title></html>" }
        assertTrue(RepoFind.resolve("https://www.instagram.com/reel/abc/") is RepoFind.R.None)
        assertEquals("Needle Cactus", RepoFind.searchQuery("This tiny model Needle by Cactus runs offline!! follow for more #ai"))
        RepoFind.page = { u -> ToolExec.get(u) }
    }

    // ---------------------------------------------------------------- fetch, cache, rate limit
    @Test fun threeApiCallsThenCacheAndFriendlyRateLimit() {
        val d = load("cactus-compute/needle")
        assertEquals(3, RepoNet.calls)
        assertEquals(14421, d.meta.stars); assertEquals("Apache-2.0", d.meta.license); assertEquals("main", d.meta.defaultBranch)
        assertTrue(d.readme.contains("pip install cactus-needle")); assertEquals("README.md", d.readmePath)
        assertTrue(d.files.keys.containsAll(listOf("requirements.txt", "pyproject.toml")))
        assertTrue(urls.none { it.contains("raw.githubusercontent.com") && it.contains("api.github") })
        val again = RepoNet.load(app, RepoRef("cactus-compute", "needle"))
        assertEquals(3, RepoNet.calls); assertTrue(again.fromCache)
        // 7 h later + rate limited → stale cache with an honest note
        mock(limit = true); RepoNet.now = { NOW + 7 * 3_600_000L }
        val stale = RepoNet.load(app, RepoRef("cactus-compute", "needle"))
        assertTrue(stale.note!!, stale.note!!.contains("60 requests/ghanta") && stale.note!!.contains("pichla saved data"))
        // never fetched + limited → RepoErr with minutes
        try { RepoNet.load(app, RepoRef("ImranR98", "Obtainium")); throw AssertionError("expected RepoErr") } catch (e: RepoErr) { assertTrue(e.limited); assertTrue(e.message!!, e.message!!.contains("min baad")) }
        mock(); try { RepoNet.load(app, RepoRef("nobody", "nothing")); throw AssertionError() } catch (e: RepoErr) { assertTrue(e.message!!.contains("Repo nahi mila")) }
        assertEquals(25, RepoLimit.minutesLeft(mapOf("x-ratelimit-reset" to ((NOW / 1000) + 1440).toString()), NOW))
    }

    /** One real call path check (HttpURLConnection, headers, raw README): only when V149_LIVE=1 (3 GitHub API calls). */
    @Test fun liveGithubOnce() {
        if (System.getenv("V149_LIVE") != "1") return
        RepoNet.http = { u -> RepoNet.realGet(u) }
        val d = RepoNet.load(app, RepoRef("cactus-compute", "needle"), force = true)
        File("/tmp/v149/live_needle.txt").writeText("stars=${d.meta.stars} tree=${d.tree.size} readme=${d.readme.length} files=${d.files.keys} releases=${d.releases.size} calls=${RepoNet.calls}")
        assertTrue(d.meta.stars > 10000); assertTrue(d.readme.contains("needle")); assertTrue(d.tree.size > 20)
    }

    // ---------------------------------------------------------------- type, verdict, plan
    @Test fun typesOfRealRepos() {
        val needle = load("cactus-compute/needle"); val k1 = RepoKinds.classify(needle)
        assertEquals(k1.toString(), RepoKind.AI_MODEL, k1.first()); assertTrue(RepoKind.LIBRARY in k1)
        val obt = load("ImranR98/Obtainium"); assertEquals(RepoKind.ANDROID, RepoKinds.classify(obt).first())
        assertEquals("app-arm64-v8a-release.apk", RepoKinds.apks(obt).first().second.name)       // his phone's APK first, not fdroid/x86
        val aw = load("vinta/awesome-python"); assertEquals(RepoKind.LIST, RepoKinds.classify(aw).first())
        assertTrue(RepoKinds.demoLinks(needle).any { it.contains("cactuscompute.com") })
    }

    private fun synth(stars: Int = 50, created: String = "2026-10-25T00:00:00Z", pushed: String = "2026-10-30T00:00:00Z", license: String? = null, archived: Boolean = false,
                      desc: String = "a tool", readme: String = "# Tool\nSome text here.", name: String = "x/tool"): RepoData {
        val m = RepoMeta(name, desc, stars, 3, 1, RepoParse.time(pushed), RepoParse.time(created), license, emptyList(), null, "Python", archived, false, "main", 10)
        return RepoData(RepoRef(name.substringBefore('/'), name.substringAfter('/')), m, listOf(RepoFile("main.py", 100), RepoFile("requirements.txt", 20)), false, readme, "README.md", emptyList(), mapOf("requirements.txt" to "requests\n"), NOW)
    }

    @Test fun verdictRules() {
        val needle = RepoVerdict.judge(load("cactus-compute/needle"), NOW)
        assertEquals(needle.points.toString(), Verdict.Level.KAAM_KA, needle.level)
        assertTrue(needle.points.any { it.contains("14.4k stars") }); assertTrue(needle.points.any { it.contains("Apache-2.0") })
        assertEquals(Verdict.Level.RISKY, RepoVerdict.judge(synth(stars = 900, license = "MIT", desc = "Instagram followers hack + free followers", created = "2024-01-01T00:00:00Z"), NOW).level)
        assertEquals(Verdict.Level.RISKY, RepoVerdict.judge(synth(stars = 3000, license = "MIT", readme = "# SMS Bomber\nfast sms bomber for india", created = "2023-01-01T00:00:00Z"), NOW).level)
        val stale = RepoVerdict.judge(synth(stars = 300, license = "MIT", created = "2019-01-01T00:00:00Z", pushed = "2022-03-01T00:00:00Z"), NOW)
        assertEquals(Verdict.Level.HYPE, stale.level); assertTrue(stale.points.any { it.contains("2 saal+") })
        val hype = RepoVerdict.judge(synth(stars = 5000, license = "MIT", created = "2026-10-20T00:00:00Z"), NOW)
        assertEquals(Verdict.Level.HYPE, hype.level); assertTrue(hype.points.any { it.contains("Bilkul naya") })
        assertEquals(Verdict.Level.HYPE, RepoVerdict.judge(synth(stars = 12, license = null, created = "2025-01-01T00:00:00Z"), NOW).level)
        assertEquals(Verdict.Level.THEEK, RepoVerdict.judge(synth(stars = 200, license = "MIT", created = "2025-01-01T00:00:00Z"), NOW).level)
        assertEquals(Verdict.Level.HYPE, RepoVerdict.judge(synth(stars = 2000, license = "MIT", archived = true, created = "2020-01-01T00:00:00Z"), NOW).level)
        assertTrue(RepoVerdict.judge(synth(stars = 2000, license = "MIT", created = "2020-01-01T00:00:00Z"), NOW, apkHigh = 3).level == Verdict.Level.RISKY)
        assertEquals("14.4k", RepoVerdict.k(14421)); assertEquals("331.6k", RepoVerdict.k(331629)); assertEquals("999", RepoVerdict.k(999)); assertEquals("1.2M", RepoVerdict.k(1_200_000))
    }

    @Test fun phonePlanTermuxColabApk() {
        val needle = load("cactus-compute/needle"); val p = RepoRun.plan(needle, RepoKinds.classify(needle))
        val t = p.first { it.title.contains("Termux") }
        assertEquals(listOf("pkg update -y && pkg install -y python", "pip install cactus-needle"), t.commands)
        assertTrue(p.any { it.link?.contains("cactuscompute.com") == true })
        val rc = p.first { it.title.contains("README") }.commands
        assertTrue(rc.toString(), rc.contains("pip install cactus-needle")); assertTrue(rc.toString(), rc.any { it.startsWith("./macos-arm64/needle") && it.endsWith("# ⚠️ phone pe nahi") })
        val obt = load("ImranR98/Obtainium"); val po = RepoRun.plan(obt, RepoKinds.classify(obt))
        assertTrue(po.first().title.contains("APK")); assertTrue(po.first().link!!.endsWith("app-arm64-v8a-release.apk"))
        val aw = load("vinta/awesome-python"); assertTrue(RepoRun.plan(aw, RepoKinds.classify(aw)).first().title.contains("Install kuch nahi"))
        // notebook repo (synthetic tree) → Colab + Kaggle links, heavy deps → Colab cells, sudo marked
        val nb = synth(stars = 800, license = "MIT", created = "2024-01-01T00:00:00Z", readme = "# Demo\n```bash\nsudo apt install ffmpeg\npip install -r requirements.txt\npython app.py\n```\n").let { d ->
            d.copy(tree = d.tree + RepoFile("notebooks/Demo Run.ipynb", 4000), files = mapOf("requirements.txt" to "torch==2.3\ntransformers\n"), meta = d.meta.copy(topics = listOf("llm"))) }
        val pn = RepoRun.plan(nb, RepoKinds.classify(nb))
        assertEquals("https://colab.research.google.com/github/x/tool/blob/main/notebooks/Demo%20Run.ipynb", pn.first { it.title.contains("Colab / Kaggle") }.link)
        assertTrue(RepoRun.kaggle(nb, "notebooks/a.ipynb").startsWith("https://www.kaggle.com/kernels/welcome?src=https%3A%2F%2Fgithub.com%2Fx%2Ftool%2Fblob%2Fmain%2Fnotebooks%2Fa.ipynb"))
        val heavy = pn.first { it.title.contains("Colab mein chalao") }
        assertEquals(listOf("!git clone https://github.com/x/tool.git", "%cd tool", "!pip install -r requirements.txt", "!python main.py"), heavy.commands)
        assertTrue(pn.none { it.title.contains("Termux mein chalao") })
        val cmds = RepoRun.readmeCommands(nb.readme)
        assertEquals(false, cmds.first { it.first.startsWith("sudo") }.second); assertEquals(true, cmds.first { it.first.startsWith("pip") }.second)
    }

    // ---------------------------------------------------------------- APK manifest (binary XML) vs aapt2
    private fun aaptPerms(f: String) = Regex("uses-permission: name='([^']+)'").findAll(res(f)).map { it.groupValues[1] }.toSet()
    @Test fun manifestParserMatchesAapt2() {
        val obt = Axml.parse(bytes("obt_manifest.bin"))
        assertEquals("dev.imranr.obtainium", obt.pkg); assertEquals(26, obt.minSdk); assertEquals(36, obt.targetSdk); assertEquals("1.7.3", obt.versionName)
        assertEquals(aaptPerms("obt_perms.txt"), obt.permissions.toSet())
        val jv = Axml.parse(bytes("jarvis_manifest.bin"))
        assertEquals("com.nishant.jarvis", jv.pkg); assertEquals(aaptPerms("jarvis_perms.txt"), jv.permissions.toSet())
        assertTrue(jv.boundServices.containsAll(listOf("android.permission.BIND_ACCESSIBILITY_SERVICE", "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE")))
        try { Axml.parse("<manifest/>".toByteArray()); throw AssertionError() } catch (_: IllegalArgumentException) {}
    }
    @Test fun dangerousPermissionsInHinglish() {
        val jv = Axml.parse(bytes("jarvis_manifest.bin"))
        assertTrue(ApkRisk.summary(jv), ApkRisk.summary(jv).startsWith("⛔ Bahut risky"))     // SMS + accessibility: the honest answer even for JARVIS itself
        val r = ApkRisk.rate(jv); assertEquals(ApkRisk.Lvl.HIGH, r.first().lvl)
        assertTrue(r.first { it.name == "READ_CALL_LOG" }.say.contains("Call history"))
        val obt = Axml.parse(bytes("obt_manifest.bin"))
        assertEquals(1, ApkRisk.high(obt)); assertTrue(ApkRisk.summary(obt), ApkRisk.summary(obt).startsWith("⚠️ Dhyaan se: REQUEST_INSTALL_PACKAGES"))
        val safe = ApkInfo("a.b", "1", 24, 34, listOf("android.permission.INTERNET", "android.permission.VIBRATE"), emptyList())
        assertTrue(ApkRisk.summary(safe).startsWith("✅"))
        assertEquals(ApkRisk.Lvl.LOW, ApkRisk.of("com.foo.permission.C2D_MESSAGE").lvl)
    }

    // ---------------------------------------------------------------- AI text, offline, chat, handoff
    @Test fun aiPromptSectionsAndOfflineSummary() {
        val d = load("cactus-compute/needle"); val k = RepoKinds.classify(d); val v = RepoVerdict.judge(d, NOW)
        Prefs.apiKey = "AIzaFAKE_never_in_prompt_123"
        val u = RepoAiText.user(d, k, v)
        assertFalse(u.contains("AIzaFAKE")); assertTrue(u.contains("cactus-compute/needle")); assertTrue(u.length < 20_000)
        Prefs.apiKey = ""
        val s = RepoAiText.sections("YE KYA HAI: Ek chhota AI model jo phone pe chalta hai.\nKYA KAR SAKTE HO:\n• tool call\n• offline\nPHONE PE: pip install se Termux mein.\nKAAM KA YA HYPE: kaam ka, 14k stars.")!!
        assertEquals("Ek chhota AI model jo phone pe chalta hai.", s.what); assertTrue(s.can.contains("• offline")); assertEquals("kaam ka, 14k stars.", s.hype)
        assertNull(RepoAiText.sections("sorry I can't"))
        val off = RepoAiText.offline(d, k, v)
        assertTrue(off.what, off.what.contains("AI model")); assertTrue(off.can, off.can.contains("Whistle")); assertTrue(off.hype.startsWith("✅ Kaam ka"))
        val aw = load("vinta/awesome-python"); assertTrue(RepoAiText.offline(aw, RepoKinds.classify(aw), RepoVerdict.judge(aw, NOW)).phone.contains("README padho"))
    }
    @Test fun chatIsGroundedOnRepoText() {
        val d = load("cactus-compute/needle"); val ch = RepoChat.chunks(d)
        assertTrue(ch.size > 5)
        assertTrue(RepoChat.search(ch, "whistle kitna bada hai").take(3).any { it.text.contains("16.9 MB") })
        assertTrue(RepoChat.search(ch, "license kya hai").any { it.text.contains("Apache-2.0") })
        assertTrue(RepoChat.search(ch, "finetune kaise karein").first().text.contains("finetune", true))
        val u = RepoChat.user(d, "q?", ch.take(2)); assertTrue(u.contains("Snippets")); assertTrue(RepoChat.SYSTEM.contains("Repo mein ye nahi likha"))
        assertTrue(RepoChat.offline("q", ch.take(2)).startsWith("AI nahi mila"))
    }
    @Test fun addToJarvisGoesToTabOnWhatsApp() {
        val u = RepoHandoff.url(RepoRef("cactus-compute", "needle"), "offline commands samajhna", RepoKind.AI_MODEL)
        assertTrue(u.startsWith("https://wa.me/12512765320?text="))
        val t = java.net.URLDecoder.decode(u.substringAfter("text="), "UTF-8")
        assertTrue(t.contains("https://github.com/cactus-compute/needle")); assertTrue(t.contains("Feature chahiye: offline commands samajhna")); assertFalse(u.contains("+"))
    }

    // ---------------------------------------------------------------- voice routing
    private val MINE = listOf("is repo ko samjhao", "github repo check karo", "ye github repo kya hai", "repo ai kholo", "github link samjha do", "ye repo kaam ka hai ya hype",
        "is github repo ka safety check karo", "repository explain karo", "https://github.com/cactus-compute/needle samjhao", "github.com/ImranR98/Obtainium check karo",
        "jarvis is repo ko samjha", "repo samjha do", "github wala repo batao kya karta hai", "गिटहब रिपो समझाओ", "edith github repo samjhao")
    private val NOT_MINE = listOf("github kholo", "github open karo", "code github pe push karo", "site github pe publish karo", "github account banao", "repo banao github pe",
        "instagram kholo", "is video ko samjhao", "is link ka summary bata", "pdf samjhao", "ye app kya karta hai", "chatgpt se thumbnail banao", "whatsapp kholo", "screen padh ke samjhao")
    @Test fun voiceRoutesToRepoAiWithoutStealing() {
        var ok = 0; val miss = ArrayList<String>()
        for (p in MINE) { val g = HfRouter.route(p)?.tool; if (g == V149Repo.ID) ok++ else miss += "$p → $g" }
        val stolen = NOT_MINE.filter { HfRouter.route(it)?.tool == V149Repo.ID }
        try { File("/tmp/v149").mkdirs(); File("/tmp/v149/repo_router.txt").writeText("repo phrases $ok/${MINE.size}\nmiss: $miss\nnot-mine kept ${NOT_MINE.size - stolen.size}/${NOT_MINE.size}\n" + NOT_MINE.joinToString("\n") { "$it → ${HfRouter.route(it)?.tool}" }) } catch (_: Exception) {}
        assertEquals("misses: $miss", MINE.size, ok); assertTrue("stolen: $stolen", stolen.isEmpty())
        assertEquals("https://github.com/cactus-compute/needle", HfRouter.route("https://github.com/cactus-compute/needle samjhao")!!.args["url"])
        val t = HfTools.byId(V149Repo.ID)!!
        assertEquals(Persona.EDITH, t.persona); assertEquals(HfTools.Risk.SAFE, t.risk); assertTrue(V149Repo.ID in V146.NATIVES)
        for (e in t.examples) assertEquals(e, V149Repo.ID, HfRouter.route(e)?.tool)
        org.json.JSONObject(HfTools.schema(t).toString()); org.json.JSONObject(HfTools.geminiSchema(t).toString())
        assertEquals(HfTools.ALL.size, HfTools.ids.toSet().size)
    }
    private fun corpus(name: String): List<Pair<String, String>> = javaClass.classLoader!!.getResourceAsStream("v145/$name.tsv")!!.bufferedReader().readLines()
        .filter { it.contains('\t') && !it.startsWith("#") }.map { it.substringBefore('\t').trim() to it.substringAfter('\t').trim() }
    private fun score(rows: List<Pair<String, String>>) = rows.count { (p, w) -> (HfRouter.route(p)?.tool ?: "chat") == w }
    @Test fun heldOutAndBlindDoNotDrop() {
        val ho = corpus("holdout"); val bl = corpus("corpus")
        V149Repo.enabled = false; val hb = score(ho); val bb = score(bl)
        V149Repo.enabled = true; val ha = score(ho); val ba = score(bl)
        val taken = (ho + bl).filter { (p, w) -> HfRouter.route(p)?.tool == V149Repo.ID && w != V149Repo.ID }
        try { File("/tmp/v149/repo_heldout.txt").writeText("HELD-OUT ${ho.size}: without $hb with $ha\nBLIND ${bl.size}: without $bb with $ba\ntaken ${taken.size}: $taken\n") } catch (_: Exception) {}
        assertTrue("taken: $taken", taken.isEmpty()); assertEquals(hb, ha); assertEquals(bb, ba)
        assertTrue("held-out $ha", ha * 1000 >= 950 * ho.size); assertTrue("blind $ba", ba * 1000 >= 978 * bl.size)
    }
    @Test fun voiceOpensTheScreenWithTheLastSharedLink() {
        ToolExec.lastUrl = "https://github.com/ImranR98/Obtainium"; ToolExec.lastUrlAt = System.currentTimeMillis()
        val r = V146.native(app, V149Repo.ID, emptyMap(), "is repo ko samjhao")!!
        assertTrue(r.toString(), r.toString().contains("ImranR98/Obtainium"))
        val st = org.robolectric.Shadows.shadowOf(app).nextStartedActivity
        assertEquals(RepoAiActivity::class.java.name, st.component!!.className); assertEquals("https://github.com/ImranR98/Obtainium", st.getStringExtra(RepoAiActivity.EXTRA_Q))
        ToolExec.lastUrl = null
    }
    @Test fun sharedGithubLinkOpensRepoAi() {
        val i = android.content.Intent(android.content.Intent.ACTION_SEND).putExtra(android.content.Intent.EXTRA_TEXT, "dekh ye https://github.com/cactus-compute/needle 🔥").setType("text/plain")
        org.robolectric.Robolectric.buildActivity(LinkShareActivity::class.java, i).create()
        val st = org.robolectric.Shadows.shadowOf(app).nextStartedActivity
        assertEquals(RepoAiActivity::class.java.name, st.component!!.className)
    }
}
