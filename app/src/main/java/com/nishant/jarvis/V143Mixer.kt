package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * v1.43 "Bina API key ke coding" (Nishant, Oct 31 11:21 AM: "Bina api key ke coding ho sake kuch aise feature bhi dal dena app mai").
 *
 * 🧩 App Mixer: he ticks feature blocks (list, notes, form, timer, counter, login, settings, camera, image picker, share, web page, quiz,
 * calculator, flashlight, vibrate + notification, about, bottom tabs) and EDITH composes a complete multi-screen app from tested building
 * blocks — NO AI call, no key, no internet. Blocks live in assets/mixer/<stack>/<id>/ (block.json + code) and assets/mixer/xml/<id>/res
 * (layouts shared by Java + Kotlin); a host (home screen with a card per screen, optional bottom tabs, ◐ dark mode) per stack carries the
 * placeholders the mixer fills. Every block was built on the box with CodeAssist's own CLI alone and in combinations (V143 box proof).
 *
 * 📚 Code Library (CodeLib): 100+ offline snippets (Java / Kotlin / Compose / XML), each a complete file with `__PKG__`, a Hinglish line,
 * search + categories, copy, and "project mein daalo" (adds the file to an EDITH project with the right package + permissions).
 *
 * Pure Kotlin (V143Test).
 */
object Mixer {
    data class Block(val id: String, val emoji: String, val title: String, val cls: String, val desc: String, val words: List<String>, val kind: String) {
        val screen: Boolean get() = kind == "screen"
    }
    data class Part(val files: List<String>, val activities: List<String>, val permissions: List<String>, val call: String?, val gate: String?)
    data class Choice(val name: String, val stack: AppStack, val color: String, val ids: Set<String>)
    data class Result(val template: Forge.Template, val screens: List<Block>, val login: Boolean, val tabs: Boolean)

    val STACKS = listOf(AppStack.JAVA_XML, AppStack.KOTLIN_XML, AppStack.COMPOSE)
    val COLORS = listOf("#7C3AED", "#10B981", "#2563EB", "#F59E0B", "#EF4444", "#DB2777", "#14B8A6", "#0F172A")
    /** A ready combination he can start from. */
    val PRESETS = linkedMapOf(
        "📝 Notes + Timer" to listOf("notes", "timer", "settings"),
        "🎓 Study app" to listOf("notes", "timer", "quiz", "calc", "tabs"),
        "🛠️ Tools" to listOf("calc", "torch", "counter", "timer", "tabs"),
        "📸 Photo app" to listOf("camera", "picker", "share"),
        "🔐 Personal diary" to listOf("login", "notes", "list", "settings"))

    fun dir(stack: AppStack) = when (stack) { AppStack.KOTLIN_XML -> "kotlin"; AppStack.COMPOSE -> "compose"; else -> "java" }

    fun blocks(json: String): List<Block> {
        val a = JSONArray(json)
        return (0 until a.length()).map { i -> val o = a.getJSONObject(i)
            val w = o.optJSONArray("words"); Block(o.getString("id"), o.optString("emoji"), o.optString("title"), o.optString("cls"), o.optString("desc"),
                if (w == null) emptyList() else (0 until w.length()).map { w.getString(it) }, o.optString("kind", "screen")) }
    }

    fun part(json: String): Part {
        val o = JSONObject(json)
        fun l(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
        return Part(l("files"), l("activities"), l("permissions"), o.optString("call").ifBlank { null }, o.optString("gate").ifBlank { null })
    }

    /** "bina AI ke notes aur timer wala app banao" → true. */
    private val WANT = Regex("(?i)(bina|without|baghair|binaa|no)\\s+(ai|a\\.i\\.|api|key|net|internet|gemini|groq)\\b|app\\s*mixer|mixer\\s+(se|mein|me|kholo|wala)|बिना\\s*(एआई|ए\\.आई|की|api|एपीआई|key)")
    fun wants(text: String): Boolean = WANT.containsMatchIn(text)

    /** Which blocks his words name ("notes aur timer wala app" → notes, timer). Longest word wins per block; order = blocks.json. */
    fun parse(text: String, all: List<Block>): Set<String> {
        val t = " " + Forge.norm(text) + " "
        val out = LinkedHashSet<String>()
        for (b in all) for (w in b.words + b.id) { val k = Forge.norm(w); if (k.isNotBlank() && t.contains(" $k ")) { out.add(b.id); break } }
        // "login" means a lock screen; "settings" alone is a screen; "notification" also covers vibrate (same block)
        return out
    }

    fun defaultName(ids: Collection<String>, all: List<Block>): String {
        val s = all.filter { it.id in ids && it.screen }.take(2).map { it.title.substringBefore(' ') }
        return if (s.isEmpty()) "Meri App" else s.joinToString(" ") + " App"
    }

    /** Composes the app as a ready template (short paths + `__PKG__`), exactly like the box harness /tmp/v143/mixcheck.py. */
    fun compose(c: Choice, all: List<Block>, read: (String) -> String?): Result {
        val d = dir(c.stack)
        fun file(id: String, rel: String): String = read("mixer/$d/$id/$rel") ?: read("mixer/xml/$id/$rel") ?: error("mixer: missing $d/$id/$rel")
        val chosen = all.filter { it.id in c.ids }
        val files = LinkedHashMap<String, String>()
        val acts = mutableListOf("MainActivity"); val perms = LinkedHashSet<String>()
        val items = mutableListOf<String>(); val routes = mutableListOf<String>(); var gate = ""
        val screens = mutableListOf<Block>()
        for (b in chosen) {
            if (b.kind == "nav") continue
            val p = part(read("mixer/$d/${b.id}/block.json") ?: error("mixer: no block ${b.id} for $d"))
            for (rel in p.files) files[rel] = file(b.id, rel)
            acts += p.activities; perms += p.permissions
            if (b.kind == "gate") { gate = p.gate.orEmpty(); continue }
            screens += b
            when (c.stack) {
                AppStack.JAVA_XML -> { items += "        {\"${b.id}\", \"${b.emoji}\", \"${b.title}\"},"; routes += "        if (\"${b.id}\".equals(id)) return ${b.cls}Activity.class;" }
                AppStack.KOTLIN_XML -> { items += "            MxItem(\"${b.id}\", \"${b.emoji}\", \"${b.title}\"),"; routes += "        \"${b.id}\" -> ${b.cls}Activity::class.java" }
                AppStack.COMPOSE -> { items += "            MxItem(\"${b.id}\", \"${b.emoji}\", \"${b.title}\"),"; routes += "                \"${b.id}\" -> " + (p.call ?: (b.cls + "Screen()")) }
            }
        }
        val tabs = chosen.any { it.kind == "nav" }; val login = gate.isNotBlank()
        val host = part(read("mixer/$d/host/block.json") ?: error("mixer: no host for $d"))
        for (rel in host.files) files[rel] = file("host", rel).replace("/*@ITEMS*/", items.joinToString("\n")).replace("/*@ROUTES*/", routes.joinToString("\n"))
            .replace("/*@GATE*/", gate).replace("__TABS__", tabs.toString()).replace("__LOGIN__", login.toString())
        val ordered = LinkedHashMap<String, String>(); host.files.forEach { ordered[it] = files.getValue(it) }; files.forEach { (k, v) -> if (k !in ordered) ordered[k] = v }
        val desc = "App Mixer: " + chosen.joinToString(", ") { it.emoji + " " + it.title }
        val tp = Forge.Template("mixer", c.name, "🧩", desc, c.color, acts.distinct(), perms.toList(), emptyList(), ordered, c.stack)
        return Result(tp, screens, login, tabs)
    }

    /** The whole project (scaffold + files + manifest) for a package — what JARVIS saves and exports as .caproj. */
    fun project(c: Choice, all: List<Block>, read: (String) -> String?, id: String, pkg: String, now: Long): Forge.Project {
        val r = compose(c, all, read)
        val files = Forge.render(r.template, c.name, pkg, c.color)
        val ask = "🧩 App Mixer (bina AI): " + all.filter { it.id in c.ids }.joinToString(", ") { it.title } + " · " + c.stack.label
        return Forge.Project(id, c.name, pkg, c.color, files, r.template.permissions, "mixer:" + c.ids.joinToString(","), listOf(ask), emptyList(), now, now, stack = c.stack)
    }

    fun summary(r: Result, files: Int): String = "🧩 ${r.template.title} ban gaya — bina AI, bina key. ${r.screens.size} screens: " +
        r.screens.joinToString(", ") { it.emoji + " " + it.title } + (if (r.login) " · 🔐 PIN lock" else "") + (if (r.tabs) " · 🧭 bottom tabs" else "") +
        " · $files files · ${r.template.stack.label}."
}

object CodeLib {
    data class Snippet(val id: String, val title: String, val lang: String, val cat: String, val hi: String, val use: String, val tags: List<String>, val file: String, val perms: List<String>)
    val LANGS = listOf("java", "kotlin", "compose", "xml")
    fun langLabel(l: String) = when (l) { "java" -> "☕ Java"; "kotlin" -> "🟣 Kotlin"; "compose" -> "🎨 Compose"; "xml" -> "📄 XML"; else -> l }

    fun parse(json: String): List<Snippet> {
        val a = JSONArray(json)
        return (0 until a.length()).map { i -> val o = a.getJSONObject(i)
            fun l(k: String) = o.optJSONArray(k)?.let { x -> (0 until x.length()).map { x.getString(it) } } ?: emptyList()
            Snippet(o.getString("id"), o.optString("title"), o.optString("lang"), o.optString("cat"), o.optString("hi"), o.optString("use"), l("tags"), o.getString("file"), l("perms")) }
    }

    fun cats(all: List<Snippet>): List<String> = all.map { it.cat }.distinct().sorted()

    /** Simple ranked search: title > tags > category > Hinglish line > id; every query word must hit somewhere. */
    fun search(all: List<Snippet>, query: String, lang: String? = null, cat: String? = null): List<Snippet> {
        val words = Forge.norm(query).split(' ').filter { it.isNotBlank() }
        return all.asSequence().filter { (lang == null || it.lang == lang) && (cat == null || it.cat == cat) }.mapNotNull { s ->
            if (words.isEmpty()) return@mapNotNull s to 0
            val title = Forge.norm(s.title); val tags = Forge.norm(s.tags.joinToString(" ")); val rest = Forge.norm(s.cat + " " + s.hi + " " + s.use + " " + s.id.replace('_', ' ') + " " + s.lang)
            var score = 0
            for (w in words) {
                val hit = when { title.split(' ').contains(w) -> 10; title.contains(w) -> 7; tags.split(' ').contains(w) -> 6; tags.contains(w) -> 4; rest.contains(w) -> 2; else -> 0 }
                if (hit == 0) return@mapNotNull null
                score += hit
            }
            s to score
        }.sortedByDescending { it.second }.map { it.first }.toList()
    }

    /** Can this snippet go into that project? null = yes, else the reason (Hinglish). */
    fun fits(s: Snippet, stack: AppStack): String? = when {
        s.lang == "compose" && stack != AppStack.COMPOSE -> "Compose snippet sirf Compose project mein chalega (Compose libraries chahiye)"
        s.lang == "kotlin" && stack == AppStack.JAVA_XML -> "Kotlin snippet Kotlin / Compose project mein daalo (ye Java project hai)"
        else -> null
    }

    /** Adds the snippet as a file (package replaced, permissions merged, manifest rewritten). Returns the new project or the reason. */
    fun addTo(p: Forge.Project, s: Snippet, code: String, now: Long): Pair<Forge.Project?, String> {
        fits(s, p.stack)?.let { return null to it }
        val path = Forge.fullPath(s.file, p.pkg) ?: return null to "File ka path samajh nahi aaya: ${s.file}"
        val files = LinkedHashMap(p.files)
        val existed = files.containsKey(path)
        files[path] = code.replace("__PKG__", p.pkg)
        val perms = (p.perms + s.perms).distinct()
        files["app/src/main/AndroidManifest.xml"] = Forge.manifest(Forge.activitiesIn(files, p.pkg).ifEmpty { listOf("MainActivity") }, perms)
        val np = Forge.commit(p, files, "📚 ${s.title}", now, perms = perms)
        val name = path.substringAfterLast('/')
        return np to "📚 \"${s.title}\" ${if (existed) "update" else "add"} ho gaya: $name" + (if (s.perms.isNotEmpty()) " (+ permission: " + s.perms.joinToString { it.substringAfterLast('.') } + ")" else "") +
            (if (s.use.isNotBlank()) ". Use: ${s.use}" else "")
    }
}

/** v1.43 keyless online AI: Pollinations (checked live from the box Oct 31 2026: anonymous tier, no key). Experimental. */
object KeylessAi {
    const val ID = "pollinations"
    const val NAME = "Pollinations (bina key)"
    const val URL = "https://text.pollinations.ai/openai"
    const val MODEL = "openai"
    const val NOTE = "⚠️ Experimental: bina key free hai, par kabhi bhi band / slow ho sakta hai. Private ya zaroori cheez mat bhejo."
    fun body(system: String, user: String, maxTokens: Int = 2000): String = JSONObject().put("model", MODEL)
        .put("messages", JSONArray().put(JSONObject().put("role", "system").put("content", system)).put(JSONObject().put("role", "user").put("content", user)))
        .put("max_tokens", maxTokens).put("private", true).toString()
    fun parse(json: String): String? = try {
        JSONObject(json).optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content")?.trim()?.ifBlank { null }
    } catch (_: Exception) { null }
}

fun String.lowerRoot() = lowercase(Locale.ROOT)
