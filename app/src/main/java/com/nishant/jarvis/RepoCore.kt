package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * v1.49 EDITH "Repo AI" — pure logic (unit-tested): GitHub link parsing (incl. links inside a shared Instagram caption), GitHub REST
 * response parsing, repo type, "kaam ka ya hype" verdict, phone run plan (Termux / Colab / Kaggle / demo / APK), the APK binary-manifest
 * permission scan, the Hinglish AI prompt + offline summary, and repo chat retrieval. Network + UI live in RepoAi.kt.
 */
data class RepoRef(val owner: String, val repo: String) {
    val full get() = "$owner/$repo"
    val url get() = "https://github.com/$owner/$repo"
    val key get() = full.lowercase(Locale.ROOT)
}

object RepoLink {
    private val RESERVED = setOf("features", "topics", "orgs", "sponsors", "login", "join", "signup", "marketplace", "settings", "about", "explore", "trending",
        "collections", "pricing", "enterprise", "team", "customer-stories", "security", "site", "notifications", "pulls", "issues", "search", "apps", "readme",
        "contact", "events", "codespaces", "copilot", "new", "organizations", "dashboard", "users", "blog", "home", "resources", "solutions", "github-copilot", "logout", "password_reset")
    private const val NAME = "[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})"
    private const val REPO = "[A-Za-z0-9._-]{1,100}"
    private val GH = Regex("(?i)(?:https?://)?(?:www\\.|m\\.)?github\\.com\\s*/\\s*($NAME)\\s*/\\s*($REPO)")
    private val RAW = Regex("(?i)(?:https?://)?raw\\.githubusercontent\\.com/($NAME)/($REPO)/")
    private val PAGES = Regex("(?i)(?:https?://)?($NAME)\\.github\\.io/($REPO)")
    private val CLONE = Regex("(?i)git@github\\.com:($NAME)/($REPO)")
    /** "github: owner/repo", "repo - owner/repo", "🔗 owner/repo" — only trusted when the text talks about GitHub/repo. */
    private val BARE = Regex("(?<![\\w./@-])($NAME)/($REPO)(?![\\w/])")

    private fun clean(o: String, r0: String): RepoRef? {
        var r = r0.trim().trimEnd('.', ',', ')', '!', '?', ':', ';', '"', '\'', '>', ']', '}')
        r = r.removeSuffix(".git").trimEnd('.')
        if (o.isBlank() || r.isBlank() || r == "." || r == "..") return null
        if (o.lowercase(Locale.ROOT) in RESERVED) return null
        return RepoRef(o, r)
    }

    /** All repos mentioned, in order (deduped). Handles plain links, /tree, /blob, /releases, raw, .github.io pages, git clone URLs, emoji/punctuation around links. */
    fun findAll(text: String?): List<RepoRef> {
        if (text.isNullOrBlank()) return emptyList()
        val t = text.replace('\u00A0', ' ')
        val out = LinkedHashMap<String, RepoRef>()
        val hits = ArrayList<Pair<Int, RepoRef>>()
        for (re in listOf(GH, RAW, CLONE)) for (m in re.findAll(t)) clean(m.groupValues[1], m.groupValues[2])?.let { hits += m.range.first to it }
        for (m in PAGES.findAll(t)) { val o = m.groupValues[1]; if (!o.equals("www", true)) clean(o, m.groupValues[2])?.let { hits += m.range.first to it } }
        if (hits.isEmpty() && Regex("(?i)\\b(?:github|git hub|repo|repository|गिटहब)\\b").containsMatchIn(t)) {
            for (m in BARE.findAll(t)) {
                val o = m.groupValues[1]; val r = m.groupValues[2]
                if (Regex("^\\d+$").matches(o) || Regex("^\\d+$").matches(r)) continue          // "24/7", "1/2"
                if (o.lowercase(Locale.ROOT) in setOf("and", "or", "http", "https", "www", "com", "the", "aur", "ya")) continue
                if (Regex("(?i)\\.(?:com|in|org|net|io|me|app|dev)$").containsMatchIn(o)) continue
                clean(o, r)?.let { hits += m.range.first to it }
            }
        }
        for ((_, r) in hits.sortedBy { it.first }) out.putIfAbsent(r.key, r)
        return out.values.toList()
    }
    fun parse(text: String?): RepoRef? = findAll(text).firstOrNull()
    fun isRepoLink(text: String?): Boolean = text != null && (GH.containsMatchIn(text) || RAW.containsMatchIn(text) || CLONE.containsMatchIn(text)) && parse(text) != null
    fun isInstagram(text: String?): Boolean = text != null && Regex("(?i)\\b(?:instagram\\.com|instagr\\.am)/").containsMatchIn(text)
}

// ---------------------------------------------------------------- data from the GitHub REST API

data class RepoMeta(val full: String, val description: String, val stars: Int, val forks: Int, val openIssues: Int, val pushedAt: Long, val createdAt: Long,
                    val license: String?, val topics: List<String>, val homepage: String?, val language: String?, val archived: Boolean, val fork: Boolean,
                    val defaultBranch: String, val sizeKb: Int)
data class RepoAsset(val name: String, val size: Long, val url: String, val downloads: Int)
data class RepoRelease(val tag: String, val name: String, val publishedAt: Long, val prerelease: Boolean, val assets: List<RepoAsset>)
data class RepoFile(val path: String, val size: Long)
data class RepoData(val ref: RepoRef, val meta: RepoMeta, val tree: List<RepoFile>, val treeTruncated: Boolean, val readme: String, val readmePath: String?,
                    val releases: List<RepoRelease>, val files: Map<String, String>, val fetchedAt: Long, val fromCache: Boolean = false, val note: String? = null)

object RepoParse {
    fun time(s: String?): Long = try { if (s.isNullOrBlank() || s == "null") 0L else java.time.Instant.parse(s).toEpochMilli() } catch (_: Exception) { 0L }
    private fun str(o: JSONObject, k: String): String? = if (o.isNull(k)) null else o.optString(k).takeIf { it.isNotBlank() && it != "null" }
    fun meta(json: String): RepoMeta {
        val o = JSONObject(json)
        val lic = o.optJSONObject("license")?.let { l -> (str(l, "spdx_id")?.takeIf { it != "NOASSERTION" } ?: str(l, "name")) }
        val topics = o.optJSONArray("topics")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
        return RepoMeta(o.optString("full_name"), str(o, "description") ?: "", o.optInt("stargazers_count"), o.optInt("forks_count"), o.optInt("open_issues_count"),
            time(str(o, "pushed_at")), time(str(o, "created_at")), lic, topics, str(o, "homepage"), str(o, "language"), o.optBoolean("archived"), o.optBoolean("fork"),
            str(o, "default_branch") ?: "main", o.optInt("size"))
    }
    fun tree(json: String): Pair<List<RepoFile>, Boolean> {
        val o = JSONObject(json); val a = o.optJSONArray("tree") ?: JSONArray()
        val l = (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.takeIf { it.optString("type") == "blob" }?.let { RepoFile(it.optString("path"), it.optLong("size")) } }
        return l to o.optBoolean("truncated")
    }
    fun releases(json: String): List<RepoRelease> {
        val a = JSONArray(json)
        return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i) }.filter { !it.optBoolean("draft") }.map { r ->
            val asA = r.optJSONArray("assets") ?: JSONArray()
            RepoRelease(r.optString("tag_name"), str(r, "name") ?: r.optString("tag_name"), time(str(r, "published_at")), r.optBoolean("prerelease"),
                (0 until asA.length()).mapNotNull { j -> asA.optJSONObject(j) }.map { x -> RepoAsset(x.optString("name"), x.optLong("size"), x.optString("browser_download_url"), x.optInt("download_count")) })
        }
    }
    /** A README file in the tree (root first): README.md, readme.md, README.rst, README, docs/README.md. */
    fun readmePath(tree: List<RepoFile>): String? {
        val root = tree.filter { !it.path.contains('/') && it.path.lowercase(Locale.ROOT).startsWith("readme") }
        return (root.sortedBy { if (it.path.lowercase(Locale.ROOT).endsWith(".md")) 0 else 1 } + tree.filter { it.path.lowercase(Locale.ROOT).matches(Regex("(?:docs|\\.github)/readme(?:\\.md)?")) }).firstOrNull()?.path
    }
    /** The few source files worth reading (≤ 6, small first): deps + entry points. */
    fun keyFiles(tree: List<RepoFile>, repo: String): List<String> {
        val small = tree.filter { it.size in 1..60_000 }
        val p = small.map { it.path }.toSet()
        val want = ArrayList<String>()
        for (f in listOf("requirements.txt", "package.json", "pyproject.toml", "setup.py", "app/build.gradle", "app/build.gradle.kts", "Dockerfile", "environment.yml")) if (f in p) want += f
        val entries = listOf("main.py", "app.py", "run.py", "cli.py", "${repo.lowercase(Locale.ROOT)}.py", "index.js", "server.js", "src/main.py", "src/app.py", "index.html", "demo.py", "inference.py")
        for (f in entries) if (f in p && f !in want) want += f
        if (want.size < 4) small.filter { it.path.endsWith(".py") && !it.path.contains("test", true) && it.path.count { c -> c == '/' } <= 1 }.sortedBy { it.size }.take(2).forEach { if (it.path !in want) want += it.path }
        return want.take(6)
    }
}

// ---------------------------------------------------------------- type, verdict, run plan

enum class RepoKind(val label: String, val emoji: String) {
    LIST("List / roadmap (bas padhna)", "📚"), WEBSITE("Website / web tool", "🌐"), ANDROID("Android app (APK)", "📱"),
    PYTHON("Python script", "🐍"), AI_MODEL("AI model", "🧠"), LIBRARY("Library (developers ke liye)", "🧩"), OTHER("Code project", "💻")
}

object RepoKinds {
    private val AI_TOPICS = setOf("llm", "machine-learning", "deep-learning", "ai", "artificial-intelligence", "transformer", "transformers", "diffusion", "stable-diffusion",
        "nlp", "computer-vision", "pytorch", "tensorflow", "huggingface", "gguf", "generative-ai", "gpt", "chatgpt", "speech-recognition", "tts", "text-to-speech",
        "object-detection", "yolo", "onnx", "neural-network", "agents", "ai-agents", "rag", "tool-calling", "function-calling", "on-device-ai")
    fun ext(p: String) = p.substringAfterLast('/').substringAfterLast('.', "").lowercase(Locale.ROOT)
    /** Release APKs, the one for his phone first: latest stable release, arm64 › universal › armv7 › x86, non-"fdroid"/"debug" builds before those. */
    fun apks(d: RepoData): List<Pair<RepoRelease, RepoAsset>> {
        val rel = d.releases.sortedWith(compareBy<RepoRelease> { it.prerelease }.thenByDescending { it.publishedAt })
        fun rank(n0: String): Int { val n = n0.lowercase(Locale.ROOT); var s = when { n.contains("arm64") || n.contains("aarch64") || n.contains("v8a") -> 0; n.contains("x86") -> 30; n.contains("armeabi") || n.contains("v7a") || n.contains("arm32") -> 20; else -> 10 }
            if (n.contains("fdroid") || n.contains("debug") || n.contains("unsigned")) s += 5; return s }
        return rel.flatMapIndexed { i, r -> r.assets.filter { it.name.lowercase(Locale.ROOT).endsWith(".apk") }.map { Triple(i, r, it) } }
            .sortedWith(compareBy({ it.first }, { rank(it.third.name) })).map { it.second to it.third }
    }
    fun libInstall(d: RepoData): String? = Regex("(?m)^\\s*(?:\\$\\s*)?(pip3? install [\"']?[a-z0-9][\\w.\\[\\]-]*[\"']?)\\s*$").find(d.readme)?.groupValues?.get(1)?.takeIf { !it.contains("[train]") && !it.contains("-r ") }
    fun notebooks(d: RepoData): List<String> = d.tree.map { it.path }.filter { it.endsWith(".ipynb") }.sortedBy { it.count { c -> c == '/' } * 100 + it.length }
    fun links(md: String): List<String> = Regex("https?://[^\\s)\\]>\"'`]+").findAll(md).map { it.value.trimEnd('.', ',', ')') }.toList()

    /** Primary type first, then the other types that also apply. */
    fun classify(d: RepoData): List<RepoKind> {
        val m = d.meta; val paths = d.tree.map { it.path }; val pl = paths.map { it.lowercase(Locale.ROOT) }
        val readme = d.readme.lowercase(Locale.ROOT)
        val exts = pl.groupingBy { ext(it) }.eachCount()
        val code = listOf("py", "js", "ts", "kt", "java", "go", "rs", "c", "cpp", "cc", "h", "swift", "dart", "rb", "php", "cs", "tsx", "jsx", "vue", "svelte").sumOf { exts[it] ?: 0 }
        val topics = m.topics.map { it.lowercase(Locale.ROOT) }.toSet()
        val deps = (d.files["requirements.txt"] ?: "") + (d.files["pyproject.toml"] ?: "") + (d.files["setup.py"] ?: "")
        val pkg = d.files["package.json"] ?: ""
        val out = LinkedHashSet<RepoKind>()
        val linkCount = links(d.readme).size
        val isList = m.full.substringAfter('/').lowercase(Locale.ROOT).let { it.startsWith("awesome") || it.contains("roadmap") || it.contains("free-programming-books") || it.endsWith("-resources") || it.contains("interview") && code < 5 } ||
            topics.any { it in setOf("awesome", "awesome-list", "list", "roadmap", "resources", "lists", "books", "tutorials", "learning-resources") } || (linkCount >= 40 && code < 5)
        if (isList && code < 15) out += RepoKind.LIST
        if (apks(d).isNotEmpty()) out += RepoKind.ANDROID
        val ai = topics.any { it in AI_TOPICS } || Regex("\\b(?:torch|tensorflow|transformers|diffusers|onnxruntime|llama|vllm|ultralytics|keras|jax)\\b").containsMatchIn(deps.lowercase(Locale.ROOT)) ||
            (readme.contains("huggingface.co/") && Regex("\\b(?:model|weights|checkpoint)\\b").containsMatchIn(readme)) || pl.any { it.endsWith(".gguf") || it.endsWith(".safetensors") || it.endsWith(".onnx") || it.endsWith(".tflite") }
        if (ai) out += RepoKind.AI_MODEL
        val android = pl.any { it.endsWith("androidmanifest.xml") } && pl.any { it.endsWith("build.gradle") || it.endsWith("build.gradle.kts") }
        if (android && m.language in setOf("Kotlin", "Java", "Dart", null)) out += RepoKind.ANDROID
        val lib = Regex("(?m)^\\s*(?:\\$\\s*)?(?:pip3? install|npm (?:i|install)|yarn add|cargo add|go get|composer require)\\s+(?!-r\\b)(?!\\.)[a-z0-9@][\\w./@-]*").containsMatchIn(readme) &&
            (pl.contains("setup.py") || pl.contains("pyproject.toml") || pkg.contains("\"main\"") || pkg.contains("\"exports\"") || pl.contains("cargo.toml"))
        val web = !m.homepage.isNullOrBlank() && !m.homepage.contains("github.com/${m.full}", true) || pl.contains("index.html") ||
            Regex("\"(?:next|vite|react-scripts|vue|svelte|@sveltejs/kit|astro|nuxt|gatsby)\"").containsMatchIn(pkg) || demoLinks(d).isNotEmpty()
        val py = (exts["py"] ?: 0) > 0 && (m.language == "Python" || (exts["py"] ?: 0) * 2 >= code) || (exts["ipynb"] ?: 0) > 0 && m.language == "Jupyter Notebook"
        if (lib) out += RepoKind.LIBRARY
        if (web && !isList) out += RepoKind.WEBSITE
        if (py && !lib) out += RepoKind.PYTHON
        if (py && lib && !out.contains(RepoKind.PYTHON) && Regex("(?m)^\\s*python3? \\S+\\.py").containsMatchIn(readme)) out += RepoKind.PYTHON
        if (out.isEmpty()) out += RepoKind.OTHER
        // priority: an APK beats everything (he can just install it); AI model beats "python"
        val order = listOf(RepoKind.LIST, RepoKind.ANDROID, RepoKind.AI_MODEL, RepoKind.WEBSITE, RepoKind.LIBRARY, RepoKind.PYTHON, RepoKind.OTHER)
        val prim = when {
            RepoKind.LIST in out -> RepoKind.LIST
            apks(d).isNotEmpty() -> RepoKind.ANDROID
            else -> order.first { it in out }
        }
        return listOf(prim) + out.filter { it != prim }
    }

    fun demoLinks(d: RepoData): List<String> {
        val own = "github.com/${d.meta.full}".lowercase(Locale.ROOT)
        val l = LinkedHashSet<String>()
        d.meta.homepage?.takeIf { it.startsWith("http") && !it.lowercase(Locale.ROOT).contains(own) }?.let { l += it }
        val md = d.readme
        Regex("(?i)\\[([^\\]]{0,60})\\]\\((https?://[^)\\s]+)\\)").findAll(md).forEach { m ->
            val label = m.groupValues[1].lowercase(Locale.ROOT); val u = m.groupValues[2]
            if (Regex("\\b(?:demo|live|try|playground|website|web app|app|online|preview|space)\\b").containsMatchIn(label) && !u.contains("shields.io") && !u.contains("badge") && !u.lowercase(Locale.ROOT).contains(own)) l += u
        }
        links(md).filter { Regex("(?i)(?:\\.vercel\\.app|\\.netlify\\.app|\\.github\\.io|huggingface\\.co/spaces/|\\.streamlit\\.app|\\.onrender\\.com|\\.pages\\.dev|replit\\.com/@)").containsMatchIn(it) && !it.contains("shields.io") }.forEach { l += it }
        return l.take(4)
    }
}

data class Verdict(val level: Level, val points: List<String>, val redFlags: List<String>) {
    enum class Level(val label: String) { KAAM_KA("✅ Kaam ka"), THEEK("👍 Theek-thaak"), HYPE("🤔 Hype zyada"), RISKY("⛔ Risky") }
}

object RepoVerdict {
    private const val DAY = 86_400_000L
    private val FLAGS = listOf("mod apk", "modded apk", "crack", "cracked", "keygen", "free followers", "followers hack", "instagram hack", "whatsapp hack", "facebook hack",
        "account hack", "hack any", "bypass otp", "otp bypass", "sms bomber", "call bomber", "bomber", "keylogger", "stealer", "token grabber", "grabber", "rat builder",
        "remote access trojan", "ransomware", "botnet", "carding", "phishing", "free diamonds", "unlimited money", "spy app", "spyware", "frp bypass")
    fun ago(ms: Long, now: Long): String { val d = ((now - ms) / DAY).toInt(); return when { ms <= 0 -> "pata nahi"; d <= 0 -> "aaj"; d == 1 -> "kal"; d < 31 -> "$d din pehle"; d < 365 -> "${d / 30} mahine pehle"; else -> "${d / 365} saal pehle" } }
    fun k(n: Int): String = when { n >= 1_000_000 -> String.format(Locale.ROOT, "%.1fM", n / 1e6); n >= 10_000 -> String.format(Locale.ROOT, "%.1fk", n / 1000.0); n >= 1000 -> String.format(Locale.ROOT, "%.1fk", n / 1000.0); else -> n.toString() }.replace(".0k", "k").replace(".0M", "M")
    fun flags(d: RepoData): List<String> {
        val hay = (d.meta.full + " " + d.meta.description + " " + d.meta.topics.joinToString(" ") + " " + d.readme.take(6000)).lowercase(Locale.ROOT)
        return FLAGS.filter { f -> Regex("(?<![a-z])" + Regex.escape(f) + "(?![a-z])").containsMatchIn(hay) }.distinct()
    }
    fun judge(d: RepoData, now: Long, apkHigh: Int = 0): Verdict {
        val m = d.meta; val p = ArrayList<String>(); val red = flags(d)
        val ageD = if (m.createdAt > 0) (now - m.createdAt) / DAY else 9999
        val idleD = if (m.pushedAt > 0) (now - m.pushedAt) / DAY else 9999
        p += when { m.stars >= 10_000 -> "✅ ⭐ ${k(m.stars)} stars: bahut log use kar rahe"; m.stars >= 1000 -> "✅ ⭐ ${k(m.stars)} stars: popular"; m.stars >= 100 -> "➖ ⭐ ${m.stars} stars: chhota par theek"; else -> "⚠️ ⭐ ${m.stars} stars: kam log, dhyaan se" }
        p += when { idleD <= 60 -> "✅ Last update ${ago(m.pushedAt, now)}: abhi bhi kaam chal raha"; idleD <= 365 -> "➖ Last update ${ago(m.pushedAt, now)}"; idleD <= 730 -> "⚠️ 1 saal+ se update nahi"; else -> "❌ 2 saal+ se update nahi: shayad band ho chuka" }
        if (m.archived) p += "❌ Owner ne repo band (archived) kar diya"
        p += if (m.license.isNullOrBlank()) "⚠️ License nahi: code apne project mein use karna legally clear nahi" else "✅ Free license: ${m.license}"
        if (ageD < 30 && m.stars >= 1000) p += "⚠️ Bilkul naya repo (${ageD} din) aur stars tezi se: hype ho sakta hai, thoda ruk ke dekho"
        else if (ageD < 14 && m.stars < 50) p += "⚠️ Naya aur unknown repo (${ageD} din purana)"
        if (m.fork) p += "➖ Ye kisi aur repo ki copy (fork) hai: original dekho"
        if (d.readme.isBlank()) p += "⚠️ README nahi: samjhana mushkil"
        if (m.forks >= 200) p += "✅ 🍴 ${k(m.forks)} forks: log isse aage bana rahe"
        for (f in red) p += "❌ Red flag: \"$f\": aise repos mein aksar virus/scam hota hai"
        if (apkHigh > 0) p += "⚠️ APK $apkHigh khatarnak permission maangta hai (Safety card dekho)"
        val level = when {
            red.isNotEmpty() -> Verdict.Level.RISKY
            apkHigh >= 3 -> Verdict.Level.RISKY
            m.archived || (idleD > 730 && m.stars < 1000) -> Verdict.Level.HYPE
            ageD < 30 && m.stars >= 1000 -> Verdict.Level.HYPE
            m.stars < 50 && (m.license.isNullOrBlank() || d.readme.isBlank()) -> Verdict.Level.HYPE
            m.stars >= 500 && idleD <= 365 -> Verdict.Level.KAAM_KA
            else -> Verdict.Level.THEEK
        }
        return Verdict(level, p, red)
    }
}

data class RunStep(val title: String, val commands: List<String> = emptyList(), val note: String? = null, val link: String? = null, val linkLabel: String? = null)

object RepoRun {
    private val HEAVY = Regex("(?im)^\\s*(?:torch|torchvision|torchaudio|tensorflow(?:-gpu)?|jax|jaxlib|xformers|bitsandbytes|vllm|triton|flash-attn|deepspeed|nvidia-[\\w-]+|cupy[\\w-]*|onnxruntime-gpu|llama-cpp-python|ultralytics|diffusers|accelerate)\\b")
    private val NOT_PHONE = Regex("(?i)^\\s*(?:\\./(?:macos|darwin|mac|windows|win)[\\w-]*/|\\S+\\.exe\\b|sudo\\b|apt(?:-get)?\\b|brew\\b|docker\\b|docker-compose\\b|choco\\b|winget\\b|yum\\b|dnf\\b|pacman\\b|nvidia-smi|conda\\b)")
    fun colab(d: RepoData, path: String) = "https://colab.research.google.com/github/${d.meta.full}/blob/${d.meta.defaultBranch}/${path.split('/').joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }}"
    fun kaggle(d: RepoData, path: String) = "https://www.kaggle.com/kernels/welcome?src=" + java.net.URLEncoder.encode("https://github.com/${d.meta.full}/blob/${d.meta.defaultBranch}/$path", "UTF-8")
    /** Core runtime deps only (requirements.txt, pyproject `dependencies = [...]`, setup.py install_requires) — optional extras like [train] don't count. */
    fun coreDeps(d: RepoData): String {
        val req = (d.files["requirements.txt"] ?: "").lines().filter { !it.trim().startsWith("#") }.joinToString("\n")
        val py = Regex("(?ms)^dependencies\\s*=\\s*\\[(.*?)\\]").find(d.files["pyproject.toml"] ?: "")?.groupValues?.get(1) ?: ""
        val st = Regex("(?s)install_requires\\s*=\\s*\\[(.*?)\\]").find(d.files["setup.py"] ?: "")?.groupValues?.get(1) ?: ""
        return (req + "\n" + py + "\n" + st).replace("\"", "\n").replace("'", "\n").replace(",", "\n")
    }
    fun heavy(d: RepoData): List<String> = HEAVY.findAll(coreDeps(d)).map { it.value.trim().lowercase(Locale.ROOT) }.distinct().toList()

    /** Shell lines from the README's fenced blocks (pip/git/npm/python/…), "$ " prompts removed. Lines that cannot run in Termux are marked. */
    fun readmeCommands(md: String): List<Pair<String, Boolean>> {
        val out = ArrayList<Pair<String, Boolean>>()
        val blocks = Regex("(?s)```([a-zA-Z0-9_-]*)\\s*\\n(.*?)```").findAll(md)
        for (b in blocks) {
            val lang = b.groupValues[1].lowercase(Locale.ROOT)
            if (lang.isNotEmpty() && lang !in setOf("bash", "sh", "shell", "console", "zsh", "terminal", "cmd", "powershell", "text")) continue
            for (raw in b.groupValues[2].lines()) {
                val l = raw.trim().removePrefix("$ ").removePrefix("> ").trim()
                if (l.isBlank() || l.startsWith("#")) continue
                if (!Regex("^(?:pip3?|python3?|git|npm|npx|yarn|pnpm|node|cd|bash|sh|curl|wget|chmod|make|cargo|go|pkg|sudo|apt|apt-get|brew|docker|conda|uv|pipx|poetry|streamlit|gradio|flask|uvicorn|export|cp|mkdir|\\./)").containsMatchIn(l)) continue
                if (out.size < 10 && out.none { it.first == l }) out += l to !NOT_PHONE.containsMatchIn(l)
            }
        }
        return out
    }
    fun entry(d: RepoData): String? {
        Regex("(?m)^\\s*(?:\\$\\s*)?python3? ([\\w./-]+\\.py)").find(d.readme)?.groupValues?.get(1)?.let { p -> if (d.tree.any { it.path == p.removePrefix("./") }) return p.removePrefix("./") }
        val p = d.tree.map { it.path }.toSet()
        return listOf("main.py", "app.py", "run.py", "cli.py", "${d.ref.repo.lowercase(Locale.ROOT)}.py", "demo.py", "src/main.py").firstOrNull { it in p }
    }
    fun plan(d: RepoData, kinds: List<RepoKind>): List<RunStep> {
        val s = ArrayList<RunStep>()
        val url = d.ref.url + ".git"
        val dir = d.ref.repo
        val nbs = RepoKinds.notebooks(d)
        val heavy = heavy(d)
        val apks = RepoKinds.apks(d)
        if (RepoKind.LIST in kinds && kinds.first() == RepoKind.LIST) s += RepoStepText.list(d)
        if (apks.isNotEmpty()) { val (r, a) = apks.first(); s += RunStep("📱 APK seedha install", note = "Release ${r.tag}: ${a.name} (${a.size / 1_048_576} MB). Pehle Safety card mein permissions scan karo, phir install.", link = a.url, linkLabel = "🛡️ Scan karke install") }
        RepoKinds.demoLinks(d).firstOrNull()?.let { s += RunStep("🌐 Demo / website", note = "Browser mein seedha chalao, kuch install nahi.", link = it, linkLabel = "🌐 Demo kholo") }
        for (nb in nbs.take(2)) s += RunStep("🧪 Colab / Kaggle (free GPU): ${nb.substringAfterLast('/')}", note = "Notebook 1 tap mein khulega, upar se Run all.", link = colab(d, nb), linkLabel = "▶️ Open in Colab")
        val py = RepoKind.PYTHON in kinds || RepoKind.AI_MODEL in kinds && d.tree.any { it.path.endsWith(".py") }
        if (py) {
            if (heavy.isNotEmpty()) {
                s += RunStep("☁️ Phone pe heavy hai: Colab mein chalao", listOf("!git clone $url", "%cd $dir", if (d.tree.any { it.path == "requirements.txt" }) "!pip install -r requirements.txt" else "!pip install -e .") +
                    (entry(d)?.let { listOf("!python $it") } ?: emptyList()), note = "Isme ${heavy.take(3).joinToString(", ")} hai: phone/Termux pe nahi chalega. colab.research.google.com → New notebook → ye cells paste karo.", link = "https://colab.research.google.com/#create=true", linkLabel = "➕ Naya Colab notebook")
            } else {
                val lib = if (RepoKind.LIBRARY in kinds) RepoKinds.libInstall(d) else null
                if (lib != null) {
                    s += RunStep("🐍 Termux mein install", listOf("pkg update -y && pkg install -y python", lib), note = "Termux (F-Droid wala) kholo, ek-ek command copy karke paste karo. Phir README ka Python example chalao.")
                } else {
                    val c = arrayListOf("pkg update -y && pkg install -y python git", "git clone $url", "cd $dir")
                    if (d.tree.any { it.path == "requirements.txt" }) c += "pip install -r requirements.txt" else if (d.tree.any { it.path == "pyproject.toml" || it.path == "setup.py" }) c += "pip install ."
                    entry(d)?.let { c += "python $it" }
                    s += RunStep("🐍 Termux mein chalao", c, note = "Termux (F-Droid wala) kholo, ek-ek command copy karke paste karo.")
                }
            }
        }
        val pkg = d.files["package.json"]
        if (pkg != null && (RepoKind.WEBSITE in kinds || RepoKind.OTHER in kinds)) {
            val scripts = try { JSONObject(pkg).optJSONObject("scripts") } catch (_: Exception) { null }
            val run = when { scripts?.has("dev") == true -> "npm run dev"; scripts?.has("start") == true -> "npm start"; else -> null }
            s += RunStep("🟢 Termux mein website chalao", listOfNotNull("pkg update -y && pkg install -y nodejs git", "git clone $url", "cd $dir", "npm install", run),
                note = "Chalne ke baad Chrome mein http://localhost:3000 (ya jo port dikhe) kholo.")
        }
        if (RepoKind.LIBRARY in kinds && !py) Regex("(?m)^\\s*(?:\\$\\s*)?((?:pip3? install|npm (?:i|install)) [\\w@./-]+)").find(d.readme)?.groupValues?.get(1)?.let { s += RunStep("🧩 Library: apne code mein use karo", listOf(it), note = "Ye app nahi, developers ka tool hai. Kisi project mein import karke use hota hai.") }
        if (RepoKind.ANDROID in kinds && apks.isEmpty()) s += RunStep("📱 Android source (APK release nahi)", note = "Isko build karna padega. Phone pe aasaan nahi: \"Friday mein add karo\" se Tab ko bhejo, wo bana dega.")
        val rc = readmeCommands(d.readme)
        if (rc.isNotEmpty()) s += RunStep("📋 README ke commands", rc.map { (l, ok) -> if (ok) l else "$l   # ⚠️ phone pe nahi" }, note = "Repo ne khud ye likhe hain. ⚠️ wale PC ke liye hain.")
        if (s.isEmpty()) s += RunStep("👀 Bas dekhna/padhna", note = "Isme chalane layak kuch seedha nahi mila. README padho ya mujhse poocho (Chat with repo).", link = d.ref.url, linkLabel = "GitHub pe kholo")
        return s
    }
}

private object RepoStepText {
    fun list(d: RepoData) = RunStep("📚 Install kuch nahi", note = "Ye list/roadmap hai: README mein links hain. Bookmark karo aur jo topic chahiye wahan se seekho.", link = d.ref.url + "#readme", linkLabel = "📖 README kholo")
}

// ---------------------------------------------------------------- APK safety: binary AndroidManifest.xml (AXML) parser

data class ApkInfo(val pkg: String?, val versionName: String?, val minSdk: Int?, val targetSdk: Int?, val permissions: List<String>, val boundServices: List<String>)

object Axml {
    private const val ATTR_NAME = 0x01010003; private const val ATTR_PERMISSION = 0x01010006
    private const val ATTR_MIN_SDK = 0x0101020c; private const val ATTR_TARGET_SDK = 0x01010270; private const val ATTR_VERSION_NAME = 0x0101021c
    private fun u16(b: ByteArray, o: Int) = (b[o].toInt() and 255) or ((b[o + 1].toInt() and 255) shl 8)
    private fun u32(b: ByteArray, o: Int) = (b[o].toInt() and 255) or ((b[o + 1].toInt() and 255) shl 8) or ((b[o + 2].toInt() and 255) shl 16) or ((b[o + 3].toInt() and 255) shl 24)

    private fun strings(b: ByteArray, off: Int): List<String> {
        val count = u32(b, off + 8); val flags = u32(b, off + 16); val start = u32(b, off + 20); val hdr = u16(b, off + 2)
        val utf8 = flags and 0x100 != 0
        val out = ArrayList<String>(count)
        for (i in 0 until count) {
            val so = off + start + u32(b, off + hdr + i * 4)
            try {
                if (utf8) {
                    var p = so
                    var n = b[p].toInt() and 255; p++; if (n and 0x80 != 0) p++
                    var len = b[p].toInt() and 255; p++; if (len and 0x80 != 0) { len = ((len and 0x7f) shl 8) or (b[p].toInt() and 255); p++ }
                    out += String(b, p, len, Charsets.UTF_8)
                } else {
                    var p = so; var len = u16(b, p); p += 2
                    if (len and 0x8000 != 0) { len = ((len and 0x7fff) shl 16) or u16(b, p); p += 2 }
                    out += String(b, p, len * 2, Charsets.UTF_16LE)
                }
            } catch (_: Exception) { out += "" }
        }
        return out
    }

    /** Parses a compiled AndroidManifest.xml. Throws on a file that is not binary XML. */
    fun parse(b: ByteArray): ApkInfo {
        require(b.size > 8 && u16(b, 0) == 0x0003) { "not a binary manifest" }
        var pool: List<String> = emptyList(); var resIds = IntArray(0)
        var pkg: String? = null; var vName: String? = null; var minSdk: Int? = null; var target: Int? = null
        val perms = LinkedHashSet<String>(); val bound = LinkedHashSet<String>()
        var o = u16(b, 2)
        while (o + 8 <= b.size) {
            val type = u16(b, o); val hsz = u16(b, o + 2); val size = u32(b, o + 4)
            if (size <= 0 || o + size > b.size) break
            when (type) {
                0x0001 -> pool = strings(b, o)
                0x0180 -> resIds = IntArray((size - hsz) / 4) { u32(b, o + hsz + it * 4) }
                0x0102 -> {
                    val nameIdx = u32(b, o + 20); val el = pool.getOrNull(nameIdx) ?: ""
                    val aStart = u16(b, o + 24); val aSize = u16(b, o + 26); val aCount = u16(b, o + 28)
                    val attrs = HashMap<Int, String>(); val named = HashMap<String, String>()
                    for (i in 0 until aCount) {
                        val a = o + 16 + aStart + i * aSize
                        val an = u32(b, a + 4); val raw = u32(b, a + 8); val dt = b[a + 15].toInt() and 255; val data = u32(b, a + 16)
                        val v = when { raw != -1 && raw in pool.indices -> pool[raw]; dt == 0x03 && data in pool.indices -> pool[data]; dt == 0x12 -> (data != 0).toString(); dt in 0x10..0x1f -> data.toString(); else -> data.toString() }
                        val rid = resIds.getOrNull(an) ?: 0
                        if (rid != 0) attrs[rid] = v
                        pool.getOrNull(an)?.takeIf { it.isNotEmpty() }?.let { named[it] = v }
                    }
                    fun at(id: Int, n: String) = attrs[id] ?: named[n]
                    when (el) {
                        "manifest" -> { pkg = named["package"]; vName = at(ATTR_VERSION_NAME, "versionName") }
                        "uses-permission", "uses-permission-sdk-23", "uses-permission-sdk-m" -> at(ATTR_NAME, "name")?.let { perms += it }
                        "uses-sdk" -> { minSdk = at(ATTR_MIN_SDK, "minSdkVersion")?.toIntOrNull(); target = at(ATTR_TARGET_SDK, "targetSdkVersion")?.toIntOrNull() }
                        "service", "receiver" -> at(ATTR_PERMISSION, "permission")?.let { p -> if (p.startsWith("android.permission.BIND_")) bound += p }
                    }
                }
            }
            o += size
        }
        return ApkInfo(pkg, vName, minSdk, target, perms.toList(), bound.toList())
    }
    fun fromApk(f: java.io.File): ApkInfo = java.util.zip.ZipFile(f).use { z -> val e = z.getEntry("AndroidManifest.xml") ?: throw IllegalArgumentException("APK mein manifest nahi"); parse(z.getInputStream(e).use { it.readBytes() }) }
}

object ApkRisk {
    enum class Lvl(val tag: String) { HIGH("🔴"), MED("🟠"), LOW("🟢") }
    data class Perm(val name: String, val lvl: Lvl, val say: String)
    private val T: Map<String, Pair<Lvl, String>> = mapOf(
        "READ_SMS" to (Lvl.HIGH to "SMS padh sakta hai (OTP bhi)"), "RECEIVE_SMS" to (Lvl.HIGH to "Aane wale SMS/OTP dekh sakta hai"), "SEND_SMS" to (Lvl.HIGH to "Tere number se SMS bhej sakta hai (paise kat sakte)"),
        "RECEIVE_MMS" to (Lvl.HIGH to "MMS dekh sakta hai"), "READ_CALL_LOG" to (Lvl.HIGH to "Call history padh sakta hai"), "WRITE_CALL_LOG" to (Lvl.HIGH to "Call history badal sakta hai"),
        "PROCESS_OUTGOING_CALLS" to (Lvl.HIGH to "Tere outgoing calls dekh sakta hai"), "BIND_ACCESSIBILITY_SERVICE" to (Lvl.HIGH to "Accessibility: poori screen padh aur control kar sakta hai"),
        "BIND_DEVICE_ADMIN" to (Lvl.HIGH to "Device admin: phone lock/erase kar sakta hai, uninstall mushkil"), "REQUEST_INSTALL_PACKAGES" to (Lvl.HIGH to "Doosre apps install kar sakta hai"),
        "INSTALL_PACKAGES" to (Lvl.HIGH to "Apps install (system)"), "MANAGE_EXTERNAL_STORAGE" to (Lvl.HIGH to "Saari files padh/delete kar sakta hai"),
        "BIND_NOTIFICATION_LISTENER_SERVICE" to (Lvl.HIGH to "Saari notifications (WhatsApp, OTP) padh sakta hai"), "ACCESS_BACKGROUND_LOCATION" to (Lvl.HIGH to "Hamesha location track (app band hone pe bhi)"),
        "READ_LOGS" to (Lvl.HIGH to "System logs padh sakta hai"), "WRITE_SECURE_SETTINGS" to (Lvl.HIGH to "Secure settings badal sakta hai"), "ANSWER_PHONE_CALLS" to (Lvl.HIGH to "Calls utha/kaat sakta hai"),
        "SYSTEM_ALERT_WINDOW" to (Lvl.MED to "Doosre apps ke upar dikh sakta hai (fake login screen ka khatra)"), "READ_CONTACTS" to (Lvl.MED to "Contacts padh sakta hai"), "WRITE_CONTACTS" to (Lvl.MED to "Contacts badal sakta hai"),
        "GET_ACCOUNTS" to (Lvl.MED to "Phone ke accounts (Gmail id) dekh sakta hai"), "CALL_PHONE" to (Lvl.MED to "Seedha call laga sakta hai"), "READ_PHONE_STATE" to (Lvl.MED to "Phone number/IMEI/call state"),
        "READ_PHONE_NUMBERS" to (Lvl.MED to "Tera phone number padh sakta hai"), "RECORD_AUDIO" to (Lvl.MED to "Mic se record"), "CAMERA" to (Lvl.MED to "Camera"), "ACCESS_FINE_LOCATION" to (Lvl.MED to "Exact location"),
        "ACCESS_COARSE_LOCATION" to (Lvl.MED to "Approx location"), "BODY_SENSORS" to (Lvl.MED to "Body sensors"), "QUERY_ALL_PACKAGES" to (Lvl.MED to "Tere saare installed apps ki list"),
        "PACKAGE_USAGE_STATS" to (Lvl.MED to "Kaunsa app kitna chalaya"), "WRITE_SETTINGS" to (Lvl.MED to "System settings badal sakta hai"), "BIND_VPN_SERVICE" to (Lvl.MED to "VPN: saara internet traffic iske through"),
        "READ_CALENDAR" to (Lvl.MED to "Calendar padh sakta hai"), "USE_BIOMETRIC" to (Lvl.LOW to "Fingerprint prompt"), "READ_EXTERNAL_STORAGE" to (Lvl.LOW to "Photos/files padh sakta hai"),
        "WRITE_EXTERNAL_STORAGE" to (Lvl.LOW to "Files likh sakta hai"), "READ_MEDIA_IMAGES" to (Lvl.LOW to "Photos"), "READ_MEDIA_VIDEO" to (Lvl.LOW to "Videos"), "READ_MEDIA_AUDIO" to (Lvl.LOW to "Audio files"),
        "POST_NOTIFICATIONS" to (Lvl.LOW to "Notifications"), "RECEIVE_BOOT_COMPLETED" to (Lvl.LOW to "Phone on hote hi start"), "FOREGROUND_SERVICE" to (Lvl.LOW to "Background mein chal sakta hai"),
        "INTERNET" to (Lvl.LOW to "Internet"), "VIBRATE" to (Lvl.LOW to "Vibrate"), "WAKE_LOCK" to (Lvl.LOW to "Screen/CPU jagaye rakhna"), "ACCESS_NETWORK_STATE" to (Lvl.LOW to "Net on/off dekhna"),
        "BLUETOOTH_CONNECT" to (Lvl.LOW to "Bluetooth"), "BLUETOOTH_SCAN" to (Lvl.LOW to "Bluetooth scan"), "CHANGE_WIFI_STATE" to (Lvl.LOW to "WiFi on/off"), "NFC" to (Lvl.LOW to "NFC"))
    fun of(name: String): Perm {
        val short = name.substringAfterLast('.')
        val e = if (name.startsWith("android.permission.") || name.startsWith("com.android.")) T[short] else null
        return if (e != null) Perm(short, e.first, e.second) else Perm(short, Lvl.LOW, if (name.startsWith("android.permission.")) "System permission" else "App ki apni permission (${name.substringBeforeLast('.').take(40)})")
    }
    fun rate(info: ApkInfo): List<Perm> = (info.permissions + info.boundServices).distinct().map { of(it) }.sortedBy { it.lvl.ordinal }.distinctBy { it.name }
    fun high(info: ApkInfo) = rate(info).count { it.lvl == Lvl.HIGH }
    fun summary(info: ApkInfo): String {
        val r = rate(info); val h = r.filter { it.lvl == Lvl.HIGH }; val m = r.filter { it.lvl == Lvl.MED }
        val sms = h.any { it.name in setOf("READ_SMS", "RECEIVE_SMS") }; val ctrl = h.any { it.name in setOf("BIND_ACCESSIBILITY_SERVICE", "BIND_NOTIFICATION_LISTENER_SERVICE") }
        return when {
            sms && ctrl -> "⛔ Bahut risky: SMS + screen/notification control dono. OTP chori ka khatra. Sirf tabhi install karo jab developer pe pura bharosa ho."
            h.size >= 3 -> "⛔ Risky: ${h.size} khatarnak permissions. Ye app kya karta hai uske hisaab se zaroori hain kya, soch ke install karo."
            h.isNotEmpty() -> "⚠️ Dhyaan se: ${h.joinToString(", ") { it.name }}. App ke kaam se match karta ho tabhi theek."
            m.size >= 4 -> "🟠 Thik-thaak: ${m.size} normal-sensitive permissions (contacts/location/mic jaisi)."
            else -> "✅ Safe lag raha: koi khatarnak permission nahi (${r.size} total)."
        }
    }
}

// ---------------------------------------------------------------- AI explanation (Hinglish) + offline fallback + repo chat

object RepoAiText {
    const val SYSTEM = "Tum Friday ho, Nishant (phone-only Hinglish coding creator, beginner-friendly) ki coding assistant. GitHub repo ko simple Hinglish (Roman script) mein samjhao, jaise dost ko. " +
        "Sirf diye gaye repo data (metadata, README, files) se bolo; jo nahi pata wo mat banao. Chhota rakho. Markdown headings mat lagao. Exactly in 4 labels ke saath likho:\n" +
        "YE KYA HAI: (2-3 lines, simple)\nKYA KAR SAKTE HO: (3 chhote points, har point '• ' se)\nPHONE PE: (1-2 lines: APK / website / Termux / Colab — jo sach mein possible ho)\nKAAM KA YA HYPE: (1 line, honest)"
    fun user(d: RepoData, kinds: List<RepoKind>, v: Verdict): String = buildString {
        val m = d.meta
        append("Repo: ${m.full}\nDescription: ${m.description}\nStars: ${m.stars}, forks: ${m.forks}, open issues: ${m.openIssues}, language: ${m.language ?: "-"}, license: ${m.license ?: "none"}\n")
        append("Topics: ${m.topics.joinToString(", ")}\nType (rules): ${kinds.joinToString(", ") { it.label }}\nVerdict (rules): ${v.level.label}\n")
        val apks = RepoKinds.apks(d); if (apks.isNotEmpty()) append("Release APKs: ${apks.take(3).joinToString { it.second.name }}\n")
        append("Files (${d.tree.size}): ${d.tree.take(60).joinToString(", ") { it.path }}\n\nREADME:\n${trimReadme(d.readme, 6000)}\n")
        for ((p, c) in d.files.entries.take(4)) append("\n--- $p ---\n${c.take(1500)}\n")
    }
    fun trimReadme(md: String, max: Int): String = md.replace(Regex("(?s)<!--.*?-->"), "").replace(Regex("!\\[[^\\]]*\\]\\([^)]*\\)"), "").replace(Regex("<img[^>]*>", RegexOption.IGNORE_CASE), "").replace(Regex("\\n{3,}"), "\n\n").take(max)
    data class Sections(val what: String, val can: String, val phone: String, val hype: String)
    fun sections(ai: String): Sections? {
        fun grab(label: String, next: List<String>): String {
            val i = ai.indexOf(label, ignoreCase = true); if (i < 0) return ""
            val s = i + label.length
            val e = next.map { ai.indexOf(it, s, ignoreCase = true) }.filter { it > 0 }.minOrNull() ?: ai.length
            return ai.substring(s, e).trim().trimStart(':', '-', ' ').trim().replace("**", "")
        }
        val L = listOf("YE KYA HAI:", "KYA KAR SAKTE HO:", "PHONE PE:", "KAAM KA YA HYPE:")
        val what = grab(L[0], L.drop(1)); if (what.isBlank()) return null
        return Sections(what, grab(L[1], L.drop(2)), grab(L[2], L.drop(3)), grab(L[3], emptyList()))
    }
    /** No key / no internet / quota: a summary built from the README headings + metadata only. */
    fun offline(d: RepoData, kinds: List<RepoKind>, v: Verdict): Sections {
        val m = d.meta
        val md = d.readme.replace(Regex("(?s)```.*?```"), "\n").replace(Regex("(?s)~~~.*?~~~"), "\n")   // code comments ("# ...") are not headings
        val firstPara = trimReadme(md, 4000).lines().map { it.trim() }.filter { it.isNotBlank() && !it.startsWith("#") && !it.startsWith("[!") && !it.startsWith("<") && !it.startsWith("|") && !it.startsWith("```") && it.length > 30 && !it.startsWith("[![") }.firstOrNull()
            ?.replace(Regex("\\[([^\\]]+)\\]\\([^)]*\\)"), "$1")?.replace(Regex("[*_`]"), "")?.take(260)
        val heads = Regex("(?m)^#{1,3}\\s+(.+)$").findAll(md).map { it.groupValues[1].replace(Regex("[*_`#]|:\\w+:"), "").replace(Regex("\\[([^\\]]+)\\]\\([^)]*\\)"), "$1").trim() }
            .filter { it.length in 3..50 && !Regex("(?i)^(?:license|contributing|contributors|table of contents|contents|star history|acknowledg|citation|sponsors?|support|faq)").containsMatchIn(it) }.distinct().take(6).toList()
        val what = listOfNotNull(m.description.takeIf { it.isNotBlank() }, firstPara?.takeIf { it != m.description && (m.description.length < 120 || m.description.isBlank()) }).joinToString(" — ").ifBlank { "${m.full}: README mein short description nahi mila." } +
            "\nType: ${kinds.first().emoji} ${kinds.first().label}."
        val can = if (heads.isNotEmpty()) heads.joinToString("\n") { "• $it" } else "• README mein sections nahi mile"
        val phone = when (kinds.first()) {
            RepoKind.LIST -> "Install kuch nahi, bas README padho."
            RepoKind.ANDROID -> if (RepoKinds.apks(d).isNotEmpty()) "Release mein APK hai: pehle safety scan, phir install." else "APK nahi diya: build karna padega."
            RepoKind.WEBSITE -> if (RepoKinds.demoLinks(d).isNotEmpty()) "Demo link browser mein kholo." else "Termux mein Node se chala sakte ho."
            RepoKind.AI_MODEL -> if (RepoKinds.notebooks(d).isNotEmpty()) "Colab/Kaggle notebook 1 tap mein." else "Free GPU (Colab/Kaggle) pe chalega, phone pe nahi."
            RepoKind.PYTHON -> if (RepoRun.heavy(d).isEmpty()) "Termux mein python se." else "Heavy libraries hain: Colab use karo."
            RepoKind.LIBRARY -> "Developers ka tool: kisi project mein use hota hai."
            RepoKind.OTHER -> "Seedha chalane layak kuch nahi mila."
        }
        return Sections(what, can, phone, v.level.label + ": " + (v.points.firstOrNull { it.startsWith("❌") || it.startsWith("⚠️") } ?: v.points.first()).drop(2).trim())
    }
}

object RepoChat {
    data class Chunk(val src: String, val text: String)
    fun chunks(d: RepoData): List<Chunk> {
        val out = ArrayList<Chunk>()
        val m = d.meta
        out += Chunk("repo info", "${m.full}: ${m.description}. Stars ${m.stars}, forks ${m.forks}, license ${m.license ?: "none"}, language ${m.language}, topics ${m.topics.joinToString(", ")}, last push ${m.pushedAt}. Files: ${d.tree.take(80).joinToString(", ") { it.path }}")
        RepoAiText.trimReadme(d.readme, 40_000).split(Regex("(?m)^(?=#{1,4}\\s)")).forEach { sec -> sec.chunked(900).forEach { if (it.isNotBlank()) out += Chunk(d.readmePath ?: "README", it.trim()) } }
        for ((p, c) in d.files) c.lines().chunked(50).forEach { lines -> val t = lines.joinToString("\n"); if (t.isNotBlank()) out += Chunk(p, t.take(1500)) }
        d.releases.take(3).forEach { r -> out += Chunk("releases", "Release ${r.tag} (${r.name}): " + r.assets.joinToString { "${it.name} ${it.size / 1024} KB" }) }
        return out
    }
    private fun tok(s: String) = Regex("[\\p{L}\\p{N}_]+").findAll(s.lowercase(Locale.ROOT)).map { it.value }.filter { it.length > 1 && it !in STOP }.toList()
    private val STOP = setOf("kya", "hai", "ka", "ki", "ke", "ko", "se", "me", "mein", "the", "is", "a", "an", "of", "to", "and", "or", "in", "ye", "yeh", "kaise", "kaisa", "karta", "karte", "karna", "batao", "bata", "how", "what", "does", "do", "it", "this", "repo", "ho", "hota", "kar", "kare", "isme", "iska", "iske", "isko", "hain")
    private val SYN: Map<String, List<String>> = mapOf("chalana" to listOf("run"), "chalaye" to listOf("run"), "chalayein" to listOf("run"), "chalau" to listOf("run"), "chalega" to listOf("run", "install"),
        "lagana" to listOf("install"), "free" to listOf("license"), "bada" to listOf("mb", "size", "smaller"), "size" to listOf("mb"), "phone" to listOf("android", "device", "mobile"),
        "kaam" to listOf("usage"), "use" to listOf("usage", "example"), "features" to listOf("feature")) 
    /** Top chunks for a question (BM25, a few Hinglish→English hints). */
    fun search(chunks: List<Chunk>, q: String, k: Int = 5): List<Chunk> {
        val qt = tok(q).flatMap { listOf(it) + (SYN[it] ?: emptyList()) }.distinct(); if (qt.isEmpty() || chunks.isEmpty()) return chunks.take(2)
        val tf = chunks.map { tok(it.text + " " + it.src).groupingBy { w -> w }.eachCount() }
        val avg = tf.map { it.values.sum() }.average().coerceAtLeast(1.0)
        val df = HashMap<String, Int>(); tf.forEach { m -> m.keys.forEach { df[it] = (df[it] ?: 0) + 1 } }
        val n = chunks.size
        val sc = tf.mapIndexed { i, m -> val len = m.values.sum(); i to qt.sumOf { t -> val f = m[t] ?: 0; if (f == 0) 0.0 else kotlin.math.ln(1 + (n - (df[t] ?: 0) + 0.5) / ((df[t] ?: 0) + 0.5)) * f * 2.4 / (f + 1.4 * (0.25 + 0.75 * len / avg)) } }
        val best = sc.filter { it.second > 0 }.sortedByDescending { it.second }.take(k).map { chunks[it.first] }
        return best.ifEmpty { chunks.take(2) }
    }
    const val SYSTEM = "Tum Friday ho. Nishant ek GitHub repo ke baare mein pooch raha hai. Sirf neeche diye snippets se Hinglish (Roman) mein chhota jawab do, aur file ka naam batao jahan se mila. " +
        "Agar snippets mein jawab nahi hai to saaf bolo: \"Repo mein ye nahi likha\" — andaza mat lagao."
    fun user(d: RepoData, q: String, hits: List<Chunk>) = "Repo: ${d.meta.full}\nSawal: $q\n\nSnippets:\n" + hits.joinToString("\n\n") { "[${it.src}]\n${it.text}" }
    fun offline(q: String, hits: List<Chunk>): String = "AI nahi mila, repo mein ye mila:\n\n" + hits.take(2).joinToString("\n\n") { "📄 ${it.src}:\n" + it.text.replace("**", "").replace("`", "").replace(Regex("(?m)^#+\\s*"), "").take(400) }
}

/** "JARVIS mein add karo": WhatsApp to Tab with the repo + the feature he wants (he taps Send). */
object RepoHandoff {
    fun text(d: RepoRef, feature: String, kind: RepoKind?) = ("Friday mein add karo 🚀\nRepo: ${d.url}" + (kind?.let { "\nType: ${it.label}" } ?: "") +
        "\nFeature chahiye: " + feature.trim().ifBlank { "(jo feature chahiye yahan likho)" } + "\n(Friday Repo AI se)").take(1500)
    fun url(d: RepoRef, feature: String, kind: RepoKind?) = "https://wa.me/${TabAsk.WA_NUMBER}?text=" + java.net.URLEncoder.encode(text(d, feature, kind), "UTF-8").replace("+", "%20")
}

/** GitHub's unauthenticated limit (60/h): 403/429 with X-RateLimit-Remaining 0 → plain Hinglish with the minutes left. */
object RepoLimit {
    fun isLimited(code: Int, headers: Map<String, String>): Boolean = code == 429 || (code == 403 && (headers["x-ratelimit-remaining"] == "0" || headers.isEmpty()))
    fun minutesLeft(headers: Map<String, String>, nowMs: Long): Int? = headers["x-ratelimit-reset"]?.toLongOrNull()?.let { ((it * 1000 - nowMs) / 60_000L + 1).toInt().coerceAtLeast(1) }
    fun message(headers: Map<String, String>, nowMs: Long, cached: Boolean): String {
        val m = minutesLeft(headers, nowMs)
        return "GitHub ki free limit (60 requests/ghanta) abhi khatam." + (if (m != null) " ~$m min baad try karo." else " Thodi der baad try karo.") + (if (cached) " Tab tak pichla saved data dikha raha hoon." else "")
    }
}
