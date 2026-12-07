package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * v1.40 "EDITH × CodeAssist" — Android apps built by voice (Nishant, Oct 31 9:03 AM: "mere pas ek app hai jiska name code assist hai
 * agar mai use connect kar du jarvis se to usme direct apps develop kiye ja sakte hai").
 *
 * Pure Kotlin (unit-tested in V140Test). What CodeAssist (com.tyron.code, open source, v3.34 read on Oct 31) needs, from its source:
 *  - "Open with" a .zip (ACTION_VIEW, application/zip) → imports the project folder inside it (ProjectManager.extractProjectArchive →
 *    importExternalProject), copied to <its files>/codeassist/projects/<slug of the folder name>; a second import gets "-2".
 *  - Standard Gradle projects are read statically (settings.gradle + app/build.gradle with com.android.application, namespace,
 *    compileSdk/minSdk/targetSdk, dependencies) and built on the phone with Eclipse ecj + aapt2 + D8 — no Gradle daemon.
 *  - Its whole app folder is a DocumentsProvider root ("com.tyron.code.documents", read/write) → after one folder permission JARVIS can
 *    write fixes straight into the imported project; no intent starts a build, so he taps Run.
 * EDITH therefore writes plain Java + XML with NO libraries (android.* / java.* / org.json only): it builds offline in CodeAssist.
 */
object Forge {
    const val CA_PKG = "com.tyron.code"
    const val CA_PLAY = "https://play.google.com/store/apps/details?id=com.tyron.code"
    const val CA_MARKET = "market://details?id=com.tyron.code"
    const val CA_DOCS = "com.tyron.code.documents"
    /** Document id of CodeAssist's projects folder (its provider uses absolute paths as ids). */
    const val CA_PROJECTS_DOC = "/storage/emulated/0/Android/data/com.tyron.code/files/codeassist/projects"
    const val MARKER = "jarvis_project.json"
    const val MAX_VERSIONS = 12
    const val PKG_BASE = "com.nishant"
    val ACCENTS = listOf("#7C3AED", "#10B981", "#F59E0B", "#0EA5E9", "#EF4444", "#14B8A6", "#EAB308", "#8B5CF6", "#DC2626", "#2563EB", "#DB2777", "#22C55E")

    // ------------------------------------------------------------------ model
    data class Version(val label: String, val at: Long, val files: Map<String, String>)

    data class Project(
        val id: String, val name: String, val pkg: String, val accent: String,
        val files: Map<String, String>,                // full project files (settings.gradle … app/src/main/…)
        val perms: List<String> = emptyList(),
        val template: String? = null,
        val asks: List<String> = emptyList(),          // what he asked, oldest first ("memory" of the app)
        val versions: List<Version> = emptyList(),     // older states, newest last (undo)
        val created: Long = 0L, val updated: Long = 0L,
        val sentAt: Long = 0L,                         // last time handed to CodeAssist
        val lastErrors: List<String> = emptyList(),
        val stack: AppStack = AppStack.JAVA_XML,       // v1.42: Java + XML / Kotlin + XML / Compose
    ) {
        val folder: String get() = folderName(name)
        val pkgPath: String get() = pkg.replace('.', '/')
        fun toJson(): String = JSONObject().put("id", id).put("name", name).put("pkg", pkg).put("accent", accent).put("template", template ?: "")
            .put("perms", JSONArray(perms)).put("asks", JSONArray(asks)).put("created", created).put("updated", updated).put("sentAt", sentAt)
            .put("lastErrors", JSONArray(lastErrors)).put("stack", stack.id)
            .put("files", JSONObject().apply { files.forEach { (k, v) -> put(k, v) } })
            .put("versions", JSONArray().apply { versions.forEach { v -> put(JSONObject().put("label", v.label).put("at", v.at).put("files", JSONObject().apply { v.files.forEach { (k, x) -> put(k, x) } })) } })
            .toString()
        companion object {
            private fun map(o: JSONObject?): Map<String, String> { val m = LinkedHashMap<String, String>(); o?.keys()?.forEach { k -> m[k] = o.optString(k) }; return m }
            private fun list(a: JSONArray?): List<String> = if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }
            fun parse(s: String): Project? = try {
                val o = JSONObject(s)
                val vs = o.optJSONArray("versions"); val versions = ArrayList<Version>()
                if (vs != null) for (i in 0 until vs.length()) { val v = vs.getJSONObject(i); versions.add(Version(v.optString("label"), v.optLong("at"), map(v.optJSONObject("files")))) }
                Project(o.getString("id"), o.optString("name"), o.optString("pkg"), o.optString("accent", "#7C3AED"), map(o.optJSONObject("files")),
                    list(o.optJSONArray("perms")), o.optString("template").ifBlank { null }, list(o.optJSONArray("asks")), versions,
                    o.optLong("created"), o.optLong("updated"), o.optLong("sentAt"), list(o.optJSONArray("lastErrors")),
                    if (o.has("stack")) AppStack.of(o.optString("stack")) else Stacks.detect(map(o.optJSONObject("files"))))
            } catch (_: Exception) { null }
        }
    }

    fun commit(p: Project, files: Map<String, String>, label: String, now: Long, ask: String? = null, perms: List<String>? = null): Project {
        val vs = (p.versions + Version(label, now, p.files)).takeLast(MAX_VERSIONS)
        return p.copy(files = files, versions = if (p.files.isEmpty()) p.versions else vs, updated = now, asks = if (ask.isNullOrBlank()) p.asks else (p.asks + ask).takeLast(20),
            perms = perms ?: p.perms)
    }

    fun undo(p: Project, now: Long): Project? {
        val last = p.versions.lastOrNull() ?: return null
        return p.copy(files = last.files, versions = p.versions.dropLast(1), updated = now, perms = permsFromManifest(last.files) ?: p.perms)
    }

    private fun permsFromManifest(files: Map<String, String>): List<String>? {
        val m = files["app/src/main/AndroidManifest.xml"] ?: return null
        return Regex("uses-permission\\s+android:name=\"([^\"]+)\"").findAll(m).map { it.groupValues[1] }.toList()
    }

    // ------------------------------------------------------------------ names
    private val JAVA_KEYWORDS = setOf("abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const", "continue", "default", "do", "double",
        "else", "enum", "extends", "final", "finally", "float", "for", "goto", "if", "implements", "import", "instanceof", "int", "interface", "long", "native", "new",
        "package", "private", "protected", "public", "return", "short", "static", "strictfp", "super", "switch", "synchronized", "this", "throw", "throws", "transient",
        "try", "void", "volatile", "while", "true", "false", "null", "var", "record", "yield")
    private val FILLER = setOf("edith", "jarvis", "friday", "ek", "aik", "ik", "a", "an", "the", "mera", "meri", "mere", "mujhe", "muje", "liye", "ke", "ka", "ki", "ko",
        "naya", "nayi", "new", "simple", "basic", "accha", "achha", "acha", "sundar", "badhiya", "mast", "please", "plz", "pls", "ji", "hey", "ok", "okay", "koi",
        "android", "mobile", "app", "aap", "application", "apk", "bana", "banao", "bnao", "bna", "do", "de", "dena", "chahiye", "chaiye", "make", "build", "create",
        "develop", "me", "for", "my", "karo", "kar", "hai", "ho", "jo", "jisme", "jismein", "jis", "with", "and", "aur", "wala", "wali", "wale", "codeassist",
        "code", "assist", "mein", "me", "mai", "main", "par", "pe", "se", "ye", "yeh", "is", "iss", "isme", "ismein", "banana", "banani", "banade", "banado", "bana",
        "ready", "taiyar", "likh", "likho", "code", "karke", "karna", "dark", "mode", "theme", "night", "light", "button", "buttons", "feature", "features", "screen",
        "screens", "jaisa", "jaisi", "type", "tarah", "sath", "saath", "bhi", "add", "ab", "abhi", "ekdum", "full", "proper", "asli")

    /** "ek expense tracker app bana jisme dark mode ho" → "Expense Tracker"; a ready template's own title wins. */
    fun nameFrom(request: String, template: String? = null, titles: Map<String, String> = emptyMap()): String {
        if (template != null) titles[template]?.let { return it }
        val t = norm(request)
        val before = Regex("^(.*?)\\b(?:app|aap|application|apk)\\b").find(t)?.groupValues?.get(1) ?: t
        fun keep(s: String) = s.split(' ').filter { it.isNotBlank() && it !in FILLER && it.all { c -> c.isLetterOrDigit() } && it.any { c -> c in 'a'..'z' } }
        val after = Regex("\\b(?:app|aap|application|apk)\\b(.*)$").find(t)?.groupValues?.get(1).orEmpty()
        val pick = keep(before).takeLast(3).ifEmpty { keep(after).take(3) }
        val name = pick.joinToString(" ") { w -> w.replaceFirstChar { it.titlecase(Locale.ROOT) } }
        return name.ifBlank { "My App" }.take(28)
    }

    fun folderName(name: String): String = name.split(Regex("[^A-Za-z0-9]+")).filter { it.isNotBlank() }.joinToString("") { w -> w.replaceFirstChar { it.uppercase() } }.ifBlank { "MyApp" }.let { if (it[0].isDigit()) "App$it" else it }.take(30)

    /** CodeAssist names an imported folder slug(folder) (ProjectManager.slug), "-2", "-3" … when taken. */
    fun caSlug(name: String): String = name.trim().lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "project" }

    fun pkgFor(name: String, taken: Collection<String> = emptyList()): String {
        var seg = name.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "").ifBlank { "myapp" }.take(24)
        if (seg[0].isDigit()) seg = "app$seg"
        if (seg in JAVA_KEYWORDS) seg += "app"
        var pkg = "$PKG_BASE.$seg"; var n = 2
        while (pkg in taken) { pkg = "$PKG_BASE.$seg$n"; n++ }
        return pkg
    }

    fun accentFor(name: String): String = ACCENTS[Math.floorMod(name.lowercase(Locale.ROOT).hashCode(), ACCENTS.size)]

    fun norm(s: String): String = s.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{M}\\p{N}+#]+"), " ").replace(Regex("\\s+"), " ").trim()

    fun xmlEsc(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("'", "\\'").replace("\"", "\\\"")

    // ------------------------------------------------------------------ templates
    data class Template(val id: String, val title: String, val emoji: String, val desc: String, val color: String,
                        val activities: List<String>, val permissions: List<String>, val tags: List<String>, val files: Map<String, String>,
                        val stack: AppStack = AppStack.JAVA_XML)

    fun templateFrom(metaJson: String, read: (String) -> String): Template {
        val o = JSONObject(metaJson)
        fun l(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
        return Template(o.getString("id"), o.getString("title"), o.optString("emoji"), o.optString("desc"), o.optString("color", "#7C3AED"),
            l("activities"), l("permissions"), l("tags"), l("files").associateWith { read(it) }, AppStack.of(o.optString("stack", "java")))
    }

    /** Which ready template a request names ("todo app jisme dark mode ho" → todo). Longest tag wins. */
    fun matchTemplate(request: String, templates: List<Template>): Template? {
        val t = " " + norm(request) + " "
        var best: Template? = null; var len = 0
        for (tp in templates) for (tag in tp.tags + tp.id + tp.title.lowercase(Locale.ROOT)) {
            val k = norm(tag); if (k.isBlank()) continue
            if (t.contains(" $k ") && k.length > len) { best = tp; len = k.length }
        }
        return best
    }

    /** Words left after the template's own name and filler = extra wishes that need Gemini ("todo app with categories"). */
    fun extraWishes(request: String, tp: Template): List<String> {
        val skip = (tp.tags + tp.id + tp.title).flatMap { norm(it).split(' ') }.toSet()
        return norm(request).split(' ').filter { it.length > 1 && it !in FILLER && it !in skip && it.any { c -> c.isLetter() } }
    }

    fun render(tp: Template, appName: String, pkg: String, accent: String = tp.color): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        out.putAll(scaffold(appName, pkg, accent, tp.stack))
        for ((rel, body0) in tp.files) {
            val body = body0.replace("__PKG__", pkg)
            out[fullPath(rel, pkg) ?: continue] = body
        }
        out["app/src/main/AndroidManifest.xml"] = manifest(activitiesIn(out, pkg).ifEmpty { tp.activities }, tp.permissions)
        return out
    }

    /** "java/MainActivity.java" → app/src/main/java/<pkg>/MainActivity.java; "res/layout/x.xml" → app/src/main/res/layout/x.xml. */
    fun fullPath(short: String, pkg: String): String? {
        val s = short.trim().trimStart('/').replace('\\', '/')
        return when {
            s.startsWith("app/src/main/") -> s
            s.startsWith("java/") || s.startsWith("kotlin/") -> { val n = s.substringAfterLast('/')
                when {
                    Regex("^[A-Z][A-Za-z0-9_]*\\.java$").matches(n) -> "app/src/main/java/${pkg.replace('.', '/')}/$n"
                    Regex("^[A-Za-z][A-Za-z0-9_]*\\.kt$").matches(n) -> Stacks.ktPath(pkg, n)   // v1.42: Kotlin lives in src/main/kotlin (CodeAssist's own templates)
                    else -> null
                } }
            s.startsWith("res/") -> "app/src/main/$s"
            s.startsWith("src/main/") -> "app/$s"
            else -> null
        }
    }

    fun shortPath(full: String): String? = when {
        full.startsWith("app/src/main/java/") && full.endsWith(".kt") -> "kotlin/" + full.substringAfterLast('/')
        full.startsWith("app/src/main/java/") -> "java/" + full.substringAfterLast('/')
        full.startsWith("app/src/main/kotlin/") -> "kotlin/" + full.substringAfterLast('/')
        full.startsWith("app/src/main/res/") -> full.removePrefix("app/src/main/")
        else -> null
    }

    fun scaffold(appName: String, pkg: String, accent: String, stack: AppStack = AppStack.JAVA_XML, kit: DesignKit.Choice = DesignKit.current): Map<String, String> {
        val folder = folderName(appName)
        val m = LinkedHashMap<String, String>()
        m["settings.gradle"] = """pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "$folder"
include ':app'
"""
        m["build.gradle"] = Stacks.rootGradle(stack)
        m["gradle.properties"] = "org.gradle.jvmargs=-Xmx2048m\nandroid.useAndroidX=${stack == AppStack.COMPOSE}\n"
        m["app/build.gradle"] = """plugins {
    id 'com.android.application'
}

android {
    namespace '$pkg'
    compileSdk 35

    defaultConfig {
        applicationId '$pkg'
        minSdk 23
        targetSdk 34
        versionCode 1
        versionName '1.0'
    }

    buildTypes {
        release {
            minifyEnabled false
        }
    }

    compileOptions {
        sourceCompatibility JavaVersion.VERSION_1_8
        targetCompatibility JavaVersion.VERSION_1_8
    }
}

dependencies {
    // No libraries on purpose: plain Android (android.*) builds offline in CodeAssist.
}
"""
        if (stack != AppStack.JAVA_XML) m["app/build.gradle"] = Stacks.appGradle(stack, pkg)
        // v1.44: XML stacks take their themes (AppTheme / AppTheme.Dark, light + dark auto) from the EDITH Design Kit (res/values/kit_theme.xml);
        // Compose keeps a framework window theme (status bar = the kit's gradient start) and gets EdithKit.kt.
        val kv = DesignKit.values(kit, accent)
        val composeTheme = if (stack == AppStack.COMPOSE) """    <style name="AppTheme" parent="android:Theme.Material.Light.NoActionBar">
        <item name="android:colorAccent">@color/forge_accent</item>
        <item name="android:colorPrimary">@color/forge_accent</item>
        <item name="android:statusBarColor">${kv["GRAD1"]}</item>
        <item name="android:windowBackground">${kv["BG_L"]}</item>
    </style>
    <style name="AppTheme.Dark" parent="android:Theme.Material.NoActionBar">
        <item name="android:colorAccent">@color/forge_accent</item>
        <item name="android:statusBarColor">${kv["GRAD1"]}</item>
        <item name="android:windowBackground">${kv["BG_D"]}</item>
    </style>
""" else ""
        m["app/src/main/res/values/forge_app.xml"] = """<?xml version="1.0" encoding="utf-8"?>
<!-- JARVIS keeps this file: app name and accent colour (themes: res/values/kit_theme.xml, the JARVIS Design Kit). -->
<resources>
    <string name="app_name">${xmlEsc(appName)}</string>
    <color name="forge_accent">$accent</color>
    <color name="forge_on_accent">#FFFFFF</color>
$composeTheme</resources>
"""
        m.putAll(DesignKit.files(stack, pkg, accent, kit))
        m["app/src/main/res/drawable/ic_launcher.xml"] = """<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path
        android:fillColor="$accent"
        android:pathData="M24,6h60a18,18 0,0 1,18 18v60a18,18 0,0 1,-18 18h-60a18,18 0,0 1,-18 -18v-60a18,18 0,0 1,18 -18z" />
    <path
        android:fillColor="#FFFFFF"
        android:pathData="M54,30a24,24 0,1 1,0 48a24,24 0,1 1,0 -48zM54,40a14,14 0,1 0,0 28a14,14 0,1 0,0 -28z" />
</vector>
"""
        return m
    }

    /** Permissions EDITH lets an app ask for (anything else from Gemini is dropped and reported). */
    val PERM_OK = setOf("INTERNET", "ACCESS_NETWORK_STATE", "VIBRATE", "RECORD_AUDIO", "CAMERA", "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION",
        "READ_CONTACTS", "CALL_PHONE", "SEND_SMS", "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_MEDIA_AUDIO", "POST_NOTIFICATIONS", "WAKE_LOCK",
        "FOREGROUND_SERVICE", "SET_ALARM", "READ_CALENDAR", "WRITE_CALENDAR", "BLUETOOTH_CONNECT", "FLASHLIGHT").map { "android.permission.$it" }.toSet()

    fun cleanPerm(p: String): String? {
        val s = p.trim().trim(',', '.', ' ', '"')
        val full = if (s.startsWith("android.permission.")) s else "android.permission." + s.uppercase(Locale.ROOT)
        return full.takeIf { it in PERM_OK }
    }

    fun manifest(activities: List<String>, perms: List<String>): String {
        val acts = (listOf("MainActivity") + activities.filter { it != "MainActivity" }).distinct()
        val sb = StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\">\n\n")
        perms.distinct().forEach { sb.append("    <uses-permission android:name=\"$it\" />\n") }
        sb.append("""
    <application
        android:allowBackup="true"
        android:icon="@drawable/ic_launcher"
        android:label="@string/app_name"
        android:roundIcon="@drawable/ic_launcher"
        android:theme="@style/AppTheme">
""")
        for (a in acts) {
            if (a == "MainActivity") sb.append("""        <activity
            android:name=".MainActivity"
            android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
""") else sb.append("        <activity android:name=\".$a\" android:exported=\"false\" />\n")
        }
        sb.append("    </application>\n</manifest>\n")
        return sb.toString()
    }

    private val ACTIVITY_BASES = setOf("Activity", "ListActivity", "TabActivity", "ExpandableListActivity", "PreferenceActivity", "android.app.Activity", "android.app.ListActivity",
        "ComponentActivity", "androidx.activity.ComponentActivity")

    /** Classes that are Activities (directly or through another project class, e.g. BaseActivity) — every one goes into the manifest. */
    fun activitiesIn(files: Map<String, String>, pkg: String): List<String> {
        val ext = HashMap<String, String>(); val abstract = HashSet<String>()
        for ((path, body) in files) {
            if (path.endsWith(".kt") && (path.startsWith("app/src/main/kotlin/") || path.startsWith("app/src/main/java/"))) {
                // v1.42 Kotlin: [open|abstract] class X(...) : Base(...)
                val src = Stacks.ktCode(stripComments(body))
                Regex("(?m)^\\s*((?:(?:public|internal|open|abstract|final|private|data)\\s+)*)class\\s+([A-Za-z_][A-Za-z0-9_]*)(?:\\s*<[^>\\{]*>)?(?:\\s*(?:constructor\\s*)?\\([^)]*\\))?\\s*:\\s*([A-Za-z_][A-Za-z0-9_.]*)\\s*\\(").findAll(src).forEach { m ->
                    ext[m.groupValues[2]] = m.groupValues[3].let { if (it.startsWith("android.") || it.startsWith("androidx.")) it else it.substringAfterLast('.') }
                    if (m.groupValues[1].contains("abstract")) abstract.add(m.groupValues[2])
                }
                continue
            }
            if (!path.endsWith(".java") || !path.startsWith("app/src/main/java/")) continue
            val src = stripComments(body)
            Regex("(?m)^\\s*(?:public\\s+)?((?:abstract\\s+|final\\s+)*)class\\s+([A-Za-z_][A-Za-z0-9_]*)(?:\\s*<[^>\\{]*>)?\\s+extends\\s+([A-Za-z_][A-Za-z0-9_.]*)").findAll(src).forEach { m ->
                ext[m.groupValues[2]] = m.groupValues[3].substringAfterLast('.').let { if (m.groupValues[3].startsWith("android.")) m.groupValues[3] else it }
                if (m.groupValues[1].contains("abstract")) abstract.add(m.groupValues[2])
            }
        }
        fun isAct(c: String, depth: Int = 0): Boolean { val s = ext[c] ?: return false; return s in ACTIVITY_BASES || s.substringAfterLast('.') in ACTIVITY_BASES || (depth < 6 && isAct(s, depth + 1)) }
        return ext.keys.filter { it !in abstract && isAct(it) }.sortedWith(compareBy({ it != "MainActivity" }, { it }))
    }

    // ------------------------------------------------------------------ validation (before handing to CodeAssist)
    data class Issue(val path: String, val msg: String, val error: Boolean = true) { override fun toString() = (if (error) "❌ " else "⚠️ ") + "$path: $msg" }

    private val BAD_IMPORT = Regex("(?m)^\\s*import\\s+(androidx\\.|android\\.support\\.|com\\.google\\.|kotlin\\.|kotlinx\\.|org\\.jetbrains\\.|com\\.squareup\\.|io\\.reactivex|dagger\\.|butterknife)[\\w.*]*;")
    private val JAVA_NEWER = listOf(
        Regex("(?m)^\\s*(?:final\\s+)?var\\s+[a-zA-Z_][\\w]*\\s*=") to "'var' Java 10 ka hai — type likho (int, String…)",
        Regex("\"\"\"") to "text block (\"\"\") Java 15 ka hai",
        Regex("(?m)^\\s*(?:public\\s+)?record\\s+[A-Z]\\w*\\s*\\(") to "record Java 16 ka hai",
        Regex("case\\s+[^:\\n]+->") to "switch '->' Java 14 ka hai",
        Regex("instanceof\\s+[A-Z][\\w.<>]*\\s+[a-z]\\w*\\s*[)&|]") to "instanceof pattern Java 16 ka hai",
    )
    private val RES_DIR = Regex("^app/src/main/res/(layout|values|drawable|menu|anim|xml|raw|color|mipmap-anydpi-v26|values-night|layout-land|font)(?:-[a-z0-9]+)?/[a-z0-9_]+\\.[a-z0-9]+$")

    fun validate(files: Map<String, String>, pkg: String, stack: AppStack = AppStack.JAVA_XML): List<Issue> {
        val out = ArrayList<Issue>()
        val pkgPath = pkg.replace('.', '/')
        val javaFiles = files.filterKeys { it.endsWith(".java") }
        val ktFiles = files.filterKeys { it.endsWith(".kt") }
        if (stack == AppStack.JAVA_XML && ktFiles.isNotEmpty()) out.add(Issue(ktFiles.keys.first(), "Kotlin file hai — ye project Java + XML hai (Kotlin chahiye to stack Kotlin chuno)"))
        if (stack == AppStack.JAVA_XML && "app/src/main/java/$pkgPath/MainActivity.java" !in files) out.add(Issue("java/MainActivity.java", "MainActivity nahi hai (launcher screen)"))
        if (stack.kotlin) out.addAll(Stacks.kotlinIssues(files, pkg, stack))
        if ("app/src/main/res/values/forge_app.xml" !in files) out.add(Issue("res/values/forge_app.xml", "theme/app_name file gayab"))
        for (k in listOf("settings.gradle", "app/build.gradle", "app/src/main/AndroidManifest.xml")) if (k !in files) out.add(Issue(k, "zaroori file gayab"))
        // XML well-formed
        val dbf = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val ids = HashSet<String>(); val resNames = HashMap<String, MutableSet<String>>()
        for ((path, body) in files) {
            if (!path.endsWith(".xml")) continue
            try {
                val doc = dbf.newDocumentBuilder().apply { setErrorHandler(null) }.parse(body.byteInputStream(Charsets.UTF_8))
                if (path.startsWith("app/src/main/res/values")) {
                    val n = doc.documentElement.childNodes
                    for (i in 0 until n.length) {
                        val e = n.item(i) as? org.w3c.dom.Element ?: continue
                        val name = e.getAttribute("name"); if (name.isBlank()) continue
                        val type = when (e.tagName) { "string-array", "integer-array", "array" -> "array"; "item" -> e.getAttribute("type").ifBlank { "item" }; "declare-styleable" -> "styleable"; else -> e.tagName }
                        val qual = path.substringAfter("res/").substringBefore('/')
                        val set = resNames.getOrPut("$qual/$type") { HashSet() }
                        if (!set.add(name)) out.add(Issue(path, "'$name' do baar define hai ($type)"))
                    }
                }
            } catch (e: Exception) {
                out.add(Issue(path, "XML toota hai: " + (e.message ?: "parse error").take(120)))
            }
            Regex("@\\+id/([A-Za-z0-9_]+)").findAll(body).forEach { ids.add(it.groupValues[1]) }
            if (path.startsWith("app/src/main/res/") && !RES_DIR.matches(path)) out.add(Issue(path, "resource ka naam/folder galat (sirf a-z 0-9 _)"))
        }
        // duplicate names across values files (merged by aapt2)
        fun has(type: String, name: String): Boolean = resNames["values/$type"]?.contains(name) == true || resNames.entries.any { it.key.endsWith("/$type") && name in it.value }
        val layouts = files.keys.filter { it.startsWith("app/src/main/res/layout") }.map { it.substringAfterLast('/').substringBefore('.') }.toSet()
        val drawables = files.keys.filter { it.startsWith("app/src/main/res/drawable") || it.startsWith("app/src/main/res/mipmap") }.map { it.substringAfterLast('/').substringBefore('.') }.toSet()
        val menus = files.keys.filter { it.startsWith("app/src/main/res/menu") }.map { it.substringAfterLast('/').substringBefore('.') }.toSet()
        val classes = javaFiles.keys.map { it.substringAfterLast('/').removeSuffix(".java") }.toSet() + Stacks.ktDeclared(files)
        for ((path, body) in javaFiles) {
            val cls = path.substringAfterLast('/').removeSuffix(".java")
            val src = stripComments(body)
            if (!path.startsWith("app/src/main/java/$pkgPath/")) out.add(Issue(path, "galat folder — package $pkg ke andar hona chahiye"))
            val declared = Regex("(?m)^\\s*package\\s+([\\w.]+)\\s*;").find(src)?.groupValues?.get(1)
            if (declared != pkg) out.add(Issue(path, "package line '${declared ?: "nahi"}' hai, '$pkg' honi chahiye"))
            if (!Regex("\\b(?:class|interface|enum)\\s+$cls\\b").containsMatchIn(src)) out.add(Issue(path, "file ka naam aur class '$cls' match nahi"))
            BAD_IMPORT.find(src)?.let { out.add(Issue(path, "library import '${it.value.trim().removePrefix("import ").removeSuffix(";")}' — CodeAssist mein bina download nahi chalega, sirf android.* use karo")) }
            for ((re, why) in JAVA_NEWER) if (re.containsMatchIn(src)) out.add(Issue(path, why))
            if (!balanced(src)) out.add(Issue(path, "{ } ya ( ) adhoore — file kat gayi lagti hai"))
            Regex("(?<![\\w.])R\\.layout\\.([A-Za-z0-9_]+)").findAll(src).forEach { if (it.groupValues[1] !in layouts) out.add(Issue(path, "R.layout.${it.groupValues[1]} ki layout file nahi hai")) }
            Regex("(?<![\\w.])R\\.id\\.([A-Za-z0-9_]+)").findAll(src).map { it.groupValues[1] }.toSet().forEach { if (it !in ids && !has("item", it)) out.add(Issue(path, "R.id.$it kisi layout mein nahi (@+id/$it)")) }
            Regex("(?<![\\w.])R\\.string\\.([A-Za-z0-9_]+)").findAll(src).map { it.groupValues[1] }.toSet().forEach { if (!has("string", it)) out.add(Issue(path, "R.string.$it define nahi")) }
            Regex("(?<![\\w.])R\\.color\\.([A-Za-z0-9_]+)").findAll(src).map { it.groupValues[1] }.toSet().forEach { if (!has("color", it)) out.add(Issue(path, "R.color.$it define nahi")) }
            Regex("(?<![\\w.])R\\.drawable\\.([A-Za-z0-9_]+)").findAll(src).map { it.groupValues[1] }.toSet().forEach { if (it !in drawables) out.add(Issue(path, "R.drawable.$it ki file nahi")) }
            Regex("(?<![\\w.])R\\.menu\\.([A-Za-z0-9_]+)").findAll(src).map { it.groupValues[1] }.toSet().forEach { if (it !in menus) out.add(Issue(path, "R.menu.$it ki file nahi")) }
            Regex("(?<![\\w.])R\\.style\\.([A-Za-z0-9_]+)").findAll(src).map { it.groupValues[1] }.toSet().forEach { st -> if (!has("style", st) && !has("style", st.replace('_', '.'))) out.add(Issue(path, "R.style.$st define nahi")) }
            Regex("\\bnew\\s+Intent\\s*\\(\\s*[\\w.]+\\s*,\\s*([A-Z][A-Za-z0-9_]*)\\.class").findAll(src).forEach { if (it.groupValues[1] !in classes) out.add(Issue(path, "${it.groupValues[1]} screen ki file nahi hai")) }
        }
        // v1.42 Kotlin sources: the same R / screen references
        for ((path, body) in ktFiles) {
            val src = Stacks.ktCode(stripComments(body))
            Regex("(?<![\\w.])R\\.layout\\.([A-Za-z0-9_]+)").findAll(src).forEach { if (it.groupValues[1] !in layouts) out.add(Issue(path, "R.layout.${it.groupValues[1]} ki layout file nahi hai")) }
            Regex("(?<![\\w.])R\\.id\\.([A-Za-z0-9_]+)").findAll(src).map { it.groupValues[1] }.toSet().forEach { if (it !in ids && !has("item", it)) out.add(Issue(path, "R.id.$it kisi layout mein nahi (@+id/$it)")) }
            for (type in listOf("string", "color", "dimen")) Regex("(?<![\\w.])R\\.$type\\.([A-Za-z0-9_]+)").findAll(src).map { it.groupValues[1] }.toSet().forEach { if (!has(type, it)) out.add(Issue(path, "R.$type.$it define nahi")) }
            Regex("(?<![\\w.])R\\.drawable\\.([A-Za-z0-9_]+)").findAll(src).map { it.groupValues[1] }.toSet().forEach { if (it !in drawables) out.add(Issue(path, "R.drawable.$it ki file nahi")) }
            Regex("(?<![\\w.])R\\.menu\\.([A-Za-z0-9_]+)").findAll(src).map { it.groupValues[1] }.toSet().forEach { if (it !in menus) out.add(Issue(path, "R.menu.$it ki file nahi")) }
            Regex("(?<![\\w.])R\\.style\\.([A-Za-z0-9_]+)").findAll(src).map { it.groupValues[1] }.toSet().forEach { st -> if (!has("style", st) && !has("style", st.replace('_', '.'))) out.add(Issue(path, "R.style.$st define nahi")) }
            Regex("\\bIntent\\s*\\(\\s*[\\w.@]+\\s*,\\s*([A-Z][A-Za-z0-9_]*)::class\\.java").findAll(src).forEach { if (it.groupValues[1] !in classes) out.add(Issue(path, "${it.groupValues[1]} screen ki file nahi hai")) }
        }
        // layout references
        for ((path, body) in files) {
            if (!path.startsWith("app/src/main/res/") || !path.endsWith(".xml")) continue
            Regex("@string/([A-Za-z0-9_]+)").findAll(body).forEach { if (!has("string", it.groupValues[1])) out.add(Issue(path, "@string/${it.groupValues[1]} define nahi")) }
            Regex("@color/([A-Za-z0-9_]+)").findAll(body).forEach { if (!has("color", it.groupValues[1])) out.add(Issue(path, "@color/${it.groupValues[1]} define nahi")) }
            Regex("@(?:drawable|mipmap)/([A-Za-z0-9_]+)").findAll(body).forEach { if (it.groupValues[1] !in drawables) out.add(Issue(path, "@drawable/${it.groupValues[1]} ki file nahi")) }
            Regex("@layout/([A-Za-z0-9_]+)").findAll(body).forEach { if (it.groupValues[1] !in layouts) out.add(Issue(path, "@layout/${it.groupValues[1]} ki file nahi")) }
            Regex("@dimen/([A-Za-z0-9_]+)").findAll(body).forEach { if (!has("dimen", it.groupValues[1])) out.add(Issue(path, "@dimen/${it.groupValues[1]} define nahi")) }
            Regex("@style/([A-Za-z0-9_.]+)").findAll(body).forEach { if (!has("style", it.groupValues[1])) out.add(Issue(path, "@style/${it.groupValues[1]} define nahi")) }
        }
        // manifest ↔ classes
        files["app/src/main/AndroidManifest.xml"]?.let { m ->
            Regex("android:name=\"\\.([A-Za-z0-9_]+)\"").findAll(m).forEach { if (it.groupValues[1] !in classes) out.add(Issue("AndroidManifest.xml", "${it.groupValues[1]} manifest mein hai par class nahi")) }
            if (Regex("<manifest[^>]*\\bpackage=").containsMatchIn(m)) out.add(Issue("AndroidManifest.xml", "manifest mein package= nahi (namespace build.gradle mein)"))
        }
        files["app/build.gradle"]?.let { g ->
            if (!g.contains("namespace '$pkg'")) out.add(Issue("app/build.gradle", "namespace $pkg nahi"))
            if (stack != AppStack.COMPOSE && Regex("(?m)^\\s*(implementation|api|compileOnly|kapt|annotationProcessor)\\s").containsMatchIn(g)) out.add(Issue("app/build.gradle", "dependency mili — Friday ke apps bina library", error = false))
        }
        for (k in files.keys) if (cleanFull(k) == null) out.add(Issue(k, "unsafe path"))
        return out.distinctBy { it.toString() }
    }

    fun errors(issues: List<Issue>) = issues.filter { it.error }

    fun stripComments(s: String): String {
        val sb = StringBuilder(s.length); var i = 0; val n = s.length
        while (i < n) {
            val c = s[i]
            if (c == '/' && i + 1 < n && s[i + 1] == '/') { while (i < n && s[i] != '\n') i++; continue }
            if (c == '/' && i + 1 < n && s[i + 1] == '*') { i += 2; while (i + 1 < n && !(s[i] == '*' && s[i + 1] == '/')) i++; i += 2; sb.append(' '); continue }
            if (c == '"' || c == '\'') {
                val q = c; sb.append(c); i++
                while (i < n && s[i] != q) { if (s[i] == '\\' && i + 1 < n) { sb.append(s[i]); i++ }; if (i < n) sb.append(s[i]); i++ }
                if (i < n) sb.append(s[i]); i++; continue
            }
            sb.append(c); i++
        }
        return sb.toString()
    }

    /** Braces / parens balanced outside strings & comments (a cut-off Gemini file fails this). */
    fun balanced(src0: String): Boolean {
        val src = stripComments(src0).replace(Regex("\"(?:\\\\.|[^\"\\\\])*\""), "\"\"").replace(Regex("'(?:\\\\.|[^'\\\\])'"), "' '")
        var b = 0; var p = 0
        for (c in src) { when (c) { '{' -> b++; '}' -> b--; '(' -> p++; ')' -> p-- }; if (b < 0 || p < 0) return false }
        return b == 0 && p == 0
    }

    /** Safe project path (no "..", known roots, text types only). */
    fun cleanFull(p: String): String? {
        if (p.isBlank() || p.startsWith("/") || p.split('/').any { it == ".." || it == "." || it.isEmpty() }) return null
        if (!Regex("^[A-Za-z0-9_\\-./]{1,200}$").matches(p)) return null
        val ext = p.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext !in setOf("java", "kt", "xml", "gradle", "properties", "md", "json", "txt", "pro")) return null
        return p
    }

    /** Fixes EDITH applies herself before validating: package lines, wrong R imports, duplicate app_name/theme names, manifest rebuilt. */
    fun normalize(files0: Map<String, String>, pkg: String, appName: String, accent: String, perms: List<String>, stack: AppStack = AppStack.JAVA_XML): Map<String, String> {
        val files = LinkedHashMap(files0)
        val base = scaffold(appName, pkg, accent, stack, DesignKit.choiceIn(files0) ?: DesignKit.current)
        // v1.44: an old project moving to Compose/XML kit — drop the other stack's kit files
        files.keys.filter { DesignKit.isKitPath(it) && it !in base }.forEach { files.remove(it) }
        for ((k, v) in base) if (k != "app/src/main/res/drawable/ic_launcher.xml" || k !in files) files[k] = v   // gradle + theme + Design Kit are EDITH's
        val pkgPath = pkg.replace('.', '/')
        for (k in files.keys.toList()) {
            var v = files.getValue(k)
            if (k.endsWith(".java") && k.startsWith("app/src/main/java/")) {
                val name = k.substringAfterLast('/')
                val target = "app/src/main/java/$pkgPath/$name"
                v = if (Regex("(?m)^\\s*package\\s+[\\w.]+\\s*;").containsMatchIn(v)) v.replaceFirst(Regex("(?m)^\\s*package\\s+[\\w.]+\\s*;"), "package $pkg;") else "package $pkg;\n\n$v"
                v = v.replace(Regex("(?m)^\\s*import\\s+[\\w.]+\\.R\\s*;\\s*\\n"), "")
                if (target != k) { files.remove(k); files[target] = v; continue }
            }
            if (k.endsWith(".kt") && (k.startsWith("app/src/main/java/") || k.startsWith("app/src/main/kotlin/"))) {
                // v1.42 Kotlin: package line (no ';'), no R import, always under src/main/kotlin/<pkg>/
                val target = Stacks.ktPath(pkg, k.substringAfterLast('/'))
                val pk = Regex("(?m)^[ \\t]*package\\s+[\\w.]+[ \\t]*;?[ \\t]*$")
                v = if (pk.containsMatchIn(v)) v.replaceFirst(pk, "package $pkg") else if (v.trimStart().startsWith("@file:")) v.replaceFirst(Regex("(@file:[^\\n]*\\n)"), "$1\npackage $pkg\n") else "package $pkg\n\n$v"
                v = v.replace(Regex("(?m)^\\s*import\\s+[\\w.]+\\.R\\s*;?\\s*\\n"), "")
                if (target != k) { files.remove(k); files[target] = v; continue }
            }
            if (k.startsWith("app/src/main/res/values") && k != "app/src/main/res/values/forge_app.xml" && k.endsWith(".xml") && !DesignKit.isKitPath(k)) {
                v = v.replace(Regex("\\s*<(?:color|dimen)\\s+name=\"kit_[^\"]*\"[^>]*>[^<]*</(?:color|dimen)>"), "")   // v1.44: the kit owns kit_* / Kit* / KitLight / KitDark
                    .replace(Regex("\\s*<style\\s+name=\"Kit(?:Light|Dark|\\.[^\"]*)?\"[^>]*>[\\s\\S]*?</style>"), "")
                    .replace(Regex("\\s*<style\\s+name=\"Kit(?:Light|Dark|\\.[^\"]*)?\"[^>]*/>"), "")
                    .replace(Regex("\\s*<attr\\s+name=\"kit[A-Z][^\"]*\"[^>]*/>"), "")
                v = v.replace(Regex("\\s*<string\\s+name=\"app_name\"[^>]*>[^<]*</string>"), "")
                    .replace(Regex("\\s*<color\\s+name=\"forge_(?:accent|on_accent)\"[^>]*>[^<]*</color>"), "")
                    .replace(Regex("\\s*<style\\s+name=\"AppTheme(?:\\.Dark)?\"[^>]*>[\\s\\S]*?</style>"), "")
                    .replace(Regex("\\s*<style\\s+name=\"AppTheme(?:\\.Dark)?\"[^>]*/>"), "")
            }
            files[k] = v
        }
        files["app/src/main/AndroidManifest.xml"] = manifest(activitiesIn(files, pkg), perms)
        return files
    }

    // ------------------------------------------------------------------ Gemini reply (EDITH's markers, Java-aware paths)
    data class Op(val kind: String, val path: String, val body: String = "", val search: String = "", val replace: String = "")
    data class Reply(val say: String, val plan: String, val name: String?, val perms: List<String>, val ops: List<Op>, val ask: String?, val cutOff: List<String>)

    fun parseReply(reply0: String, pkg: String): Reply {
        val reply = reply0.replace("\r\n", "\n")
        fun tag(t: String) = Regex("<<<\\s*$t\\s*>>>([^\\n]*(?:\\n(?!<<<)[^\\n]*)*)").find(reply)?.groupValues?.get(1)?.trim()
        val say = tag("SAY").orEmpty(); val plan = tag("PLAN").orEmpty()
        val ask = tag("ASK")
        val name = tag("NAME")?.lineSequence()?.firstOrNull()?.trim()?.trim('"')?.takeIf { it.isNotBlank() }?.take(28)
        val perms = tag("PERMS")?.split(',', '\n', ' ')?.mapNotNull { if (it.isBlank()) null else cleanPerm(it) }?.distinct() ?: emptyList()
        val ops = ArrayList<Op>(); val cut = ArrayList<String>()
        val block = Regex("<<<\\s*(FILE|PATCH|DELETE)\\s+([^>\\n]+?)\\s*>>>")
        val ms = block.findAll(reply).toList()
        for ((i, m) in ms.withIndex()) {
            val kind = m.groupValues[1]; val full = fullPath(m.groupValues[2].trim().trim('`', '"', '\''), pkg)?.let { cleanFull(it) } ?: continue
            if (kind == "DELETE") { ops.add(Op("DELETE", full)); continue }
            val start = m.range.last + 1
            val endTag = Regex("<<<\\s*END\\s*>>>").find(reply, start)
            val next = ms.getOrNull(i + 1)?.range?.first ?: reply.length
            val stop = if (endTag != null && endTag.range.first < next) endTag.range.first else next
            var body = reply.substring(start, stop).trimStart('\n')
            body = stripFences(body).trimEnd() + "\n"
            if (endTag == null || endTag.range.first > next) cut.add(full)
            if (kind == "FILE") ops.add(Op("FILE", full, body))
            else for (p in patchBlocks(body)) ops.add(Op("PATCH", full, search = p.first, replace = p.second))
        }
        return Reply(say, plan, name, perms, ops, ask, cut)
    }

    private fun stripFences(s: String): String {
        val t = s.trim('\n')
        val m = Regex("^```[a-zA-Z]*\\n([\\s\\S]*?)\\n?```\\s*$").find(t)
        return m?.groupValues?.get(1) ?: t
    }

    fun patchBlocks(body: String): List<Pair<String, String>> =
        Regex("<{4,}\\s*SEARCH\\s*\\n([\\s\\S]*?)\\n={4,}\\s*\\n([\\s\\S]*?)\\n?>{4,}\\s*REPLACE").findAll(body).map { it.groupValues[1] to it.groupValues[2] }.toList()

    data class Applied(val files: Map<String, String>, val changed: List<String>, val failed: List<String>)

    /** Apply FILE / PATCH / DELETE ops; a patch whose SEARCH text isn't found is reported (one repair round asks again). */
    fun apply(current: Map<String, String>, ops: List<Op>): Applied {
        val f = LinkedHashMap(current); val changed = ArrayList<String>(); val failed = ArrayList<String>()
        for (op in ops) when (op.kind) {
            "FILE" -> { f[op.path] = op.body; changed.add(op.path) }
            "DELETE" -> if (f.remove(op.path) != null) changed.add(op.path)
            "PATCH" -> {
                val cur = f[op.path]
                val res = if (cur == null) null else applyPatch(cur, op.search, op.replace)
                if (res == null) failed.add(op.path) else { f[op.path] = res; changed.add(op.path) }
            }
        }
        return Applied(f, changed.distinct(), failed.distinct())
    }

    /** SEARCH/REPLACE: exact first, then line-by-line ignoring indentation / trailing spaces. */
    fun applyPatch(text: String, search: String, replace: String): String? {
        if (search.isEmpty()) return null
        val i = text.indexOf(search)
        if (i >= 0) return text.substring(0, i) + replace + text.substring(i + search.length)
        val lines = text.split('\n'); val want = search.trim('\n').split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        if (want.isEmpty()) return null
        var li = 0
        while (li < lines.size) {
            var a = li; var w = 0; var end = -1
            while (a < lines.size && w < want.size) {
                val t = lines[a].trim()
                if (t.isEmpty()) { a++; continue }
                if (t != want[w]) break
                w++; a++
                if (w == want.size) end = a
            }
            if (end > 0) {
                val indent = lines[li].takeWhile { it == ' ' || it == '\t' }
                val rep = replace.trim('\n').split('\n').joinToString("\n") { l -> if (l.isBlank()) l else if (l.startsWith(indent) || indent.isEmpty()) l else indent + l.trimStart() }
                return (lines.subList(0, li) + rep + lines.subList(end, lines.size)).joinToString("\n")
            }
            li++
        }
        return null
    }

    // ------------------------------------------------------------------ prompts
    fun system(pkg: String, appName: String): String = """
You are Friday, an expert Android developer inside Nishant's JARVIS app. Nishant (India, codes only on his phone, Hinglish YouTuber "Phone to Code") asks for apps in Hinglish/Hindi/English (speech-to-text mistakes possible).
You write a COMPLETE native Android app that he builds on his phone in the CodeAssist IDE (Eclipse ecj compiler + aapt2 + D8, no Gradle, NO internet for libraries).

HARD RULES (the app must compile first time):
- Java 8 only. NO Kotlin. NO var, records, text blocks, switch '->', instanceof patterns. Anonymous classes or lambdas are fine.
- Only android.*, java.*, javax.* and org.json.*. NO AndroidX / AppCompat / Material / ConstraintLayout / RecyclerView / Glide / any library. Screens extend android.app.Activity. Lists: ListView/GridView + BaseAdapter or ArrayAdapter. Layouts: LinearLayout, FrameLayout, RelativeLayout, ScrollView, plain widgets (Button, TextView, EditText, ImageView, CheckBox, Switch, SeekBar, ProgressBar, Spinner, ListView, GridView, VideoView, WebView).
- Package is exactly: $pkg  (every Java file starts with "package $pkg;"). Do NOT import any R class (R is in the same package).
- minSdk 23: ask dangerous permissions at runtime with checkSelfPermission/requestPermissions; list every permission the app needs on the <<<PERMS>>> line.
- MainActivity is the launcher. More screens = more Activities (JARVIS registers every Activity in the manifest herself). Do NOT write AndroidManifest.xml or any gradle file.
- Already provided (do not redefine): string app_name ("$appName"), colors forge_accent and forge_on_accent, drawable ic_launcher, and the JARVIS DESIGN KIT (themes AppTheme/AppTheme.Dark, kit styles/colours/drawables, UiKit.java) — see the kit rules below.
- Dark mode: in every Activity call UiKit.theme(this) BEFORE super.onCreate (it follows the phone, or the saved "dark" choice in getSharedPreferences("app", MODE_PRIVATE)); give a 🌙 HeaderAction button that calls UiKit.toggleDark(this). In layouts use the kit colours (?attr/kitBg, ?attr/kitOnSurface, ?attr/kitMuted, ?attr/kitPrimary …).
- Every R.id.x you use must exist as @+id/x in a layout; every R.layout / R.string / R.color / R.drawable / @string / @color must exist in files you write. Resource file names: lowercase a-z 0-9 _.
- Root layouts: android:fitsSystemWindows="true" and style="@style/Kit.Screen". Text in the UI: short Hinglish. Save data with SharedPreferences (+ org.json for lists). Timers with Handler/CountDownTimer. Network only if asked (INTERNET permission, HttpURLConnection on a background Thread, runOnUiThread for UI).
- Real, complete, working code. No TODO, no placeholders, no "..." in code. Handle empty input without crashing.

FILES you may write (paths exactly like this):
java/<ClassName>.java      res/layout/<name>.xml      res/values/strings.xml (or other res/values/<name>.xml)      res/drawable/<name>.xml (vector/shape only)      res/menu/<name>.xml

OUTPUT FORMAT (strict, nothing outside the markers):
<<<NAME>>> short app name (1-3 words)
<<<PLAN>>> comma-separated list of files you will output
<<<PERMS>>> comma-separated permissions like RECORD_AUDIO, CAMERA (or none)
<<<SAY>>> 1-2 short casual Hinglish sentences (female voice, "maine bana diya") saying what the app does
<<<FILE java/MainActivity.java>>>
(complete file, no markdown fences)
<<<END>>>
For a small change to an EXISTING file you may send a patch instead:
<<<PATCH res/layout/activity_main.xml>>>
<<<<<<< SEARCH
(exact lines copied from the current file)
=======
(replacement lines)
>>>> REPLACE
<<<END>>>
To remove a file: <<<DELETE java/Old.java>>>
Only if the request is impossible to understand: <<<ASK>>> one short Hinglish question, and no files.
""".trim() + "\n\n" + DesignKit.promptRules(AppStack.JAVA_XML)

    fun planPrompt(request: String, stack: AppStack = AppStack.JAVA_XML): String = """
Nishant wants this Android app (built natively, ${Stacks.planWords(stack)}): "$request"
Reply with a short plan in Hinglish, nothing else, exactly in this shape:
NAME: <1-3 word app name in English>
SCREENS: <screen 1 – what it shows>; <screen 2 – …> (1-3 screens)
FEATURES: <feature>; <feature>; <feature> (3-7 concrete features, include data saving and dark mode button)
PERMISSIONS: <none or e.g. RECORD_AUDIO, CAMERA>
""".trim()

    data class Plan(val name: String, val screens: List<String>, val features: List<String>, val perms: List<String>) {
        fun text(): String = buildString {
            append("📱 $name\n")
            if (screens.isNotEmpty()) append("Screens: " + screens.joinToString(" · ") + "\n")
            features.forEach { append("• $it\n") }
            if (perms.isNotEmpty()) append("Permission: " + perms.joinToString(", ") { it.removePrefix("android.permission.") })
        }.trim()
        fun spoken(): String = "Plan: $name. " + (if (screens.size > 1) "${screens.size} screen, " else "") + features.take(4).joinToString(", ") + ". Banaun?"
    }

    fun parsePlan(s: String, fallbackName: String): Plan {
        fun line(k: String) = Regex("(?im)^\\s*\\**$k\\**\\s*[:：-]\\s*(.+)$").find(s)?.groupValues?.get(1)?.trim().orEmpty()
        val name = line("NAME").trim('"', '*', ' ').take(28).ifBlank { fallbackName }
        fun split(v: String) = v.split(';', '•', '\n').map { it.trim().trim('-', '*', ' ') }.filter { it.isNotBlank() }
        val perms = line("PERMISSIONS").split(',', ' ').mapNotNull { if (it.isBlank() || it.equals("none", true)) null else cleanPerm(it) }
        return Plan(name, split(line("SCREENS")).take(4), split(line("FEATURES")).take(8), perms)
    }

    fun buildPrompt(request: String, plan: Plan?, stack: AppStack = AppStack.JAVA_XML): String = buildString {
        append("Build this app: \"").append(request).append("\"\n")
        if (plan != null) append("Approved plan:\n").append(plan.text()).append("\n")
        append(when (stack) {
            AppStack.JAVA_XML -> "Write every file the app needs (usually java/MainActivity.java, res/layout/activity_main.xml, res/values/strings.xml, plus extra screens)."
            AppStack.KOTLIN_XML -> "Write every file the app needs in Kotlin + XML (usually kotlin/MainActivity.kt, res/layout/activity_main.xml, res/values/strings.xml, plus extra screens)."
            AppStack.COMPOSE -> "Write every file the app needs in Kotlin + Jetpack Compose (usually kotlin/MainActivity.kt with the theme + screens, optionally kotlin/<Screen>.kt and res/values/strings.xml)."
        })
    }

    /** Current files in short form for edits/fixes (gradle/manifest/theme are EDITH's and not shown). */
    fun filesForPrompt(p: Project, budget: Int = 90_000): String = buildString {
        for ((k, v) in p.files.entries.sortedBy { (if (it.key.endsWith(".java") || it.key.endsWith(".kt")) "0" else "1") + it.key }) {
            val s = shortPath(k) ?: continue
            if (s == "res/values/forge_app.xml" || s == "res/drawable/ic_launcher.xml") continue
            if (DesignKit.isKitPath(k)) { append("<<<FILE $s>>> (Friday Design Kit — exists, use it, never resend)\n"); continue }
            if (length + v.length > budget) { append("<<<FILE $s>>> (too long to show, keep it)\n"); continue }
            append("<<<FILE ").append(s).append(">>>\n").append(v.trimEnd()).append("\n<<<END>>>\n")
        }
    }

    fun editPrompt(p: Project, instruction: String): String = buildString {
        append("Existing app \"${p.name}\" (package ${p.pkg}, ${p.stack.label}). Earlier asks: ").append(p.asks.takeLast(5).joinToString(" | ")).append("\n")
        append("Permissions now: ").append(p.perms.joinToString(", ") { it.removePrefix("android.permission.") }.ifBlank { "none" }).append("\n")
        append("Current files:\n").append(filesForPrompt(p))
        append("\nChange request from Nishant: \"").append(instruction).append("\"\n")
        append("Make ONLY this change, keep everything else working. Prefer PATCH for small edits, full FILE for big ones. Repeat the full <<<PERMS>>> line.")
    }

    fun fixPrompt(p: Project, errs: List<BuildError>, raw: String): String = buildString {
        append("CodeAssist could not build app \"${p.name}\" (package ${p.pkg}). Build errors:\n")
        if (errs.isNotEmpty()) errs.take(25).forEach { append("- ").append(it.toString()).append("\n") } else append(raw.take(4000)).append("\n")
        append("Current files:\n").append(filesForPrompt(p))
        append("\nFix every error with the smallest change (PATCH preferred). Keep the rules (${Stacks.ruleLine(p.stack)}). Repeat the full <<<PERMS>>> line.")
    }

    fun repairPrompt(issues: List<Issue>): String = "Your files have problems Friday found before building:\n" +
        issues.take(20).joinToString("\n") { "- " + it.path.removePrefix("app/src/main/") + ": " + it.msg } +
        "\nSend corrected files (full FILE or PATCH) for exactly these problems. Keep everything else."

    fun explainPrompt(p: Project, question: String): String = buildString {
        append("Explain this Android app's code to Nishant in simple Hinglish (Roman script), like a friendly teacher, max 170 words, no markdown headings, no code blocks longer than 3 lines. ")
        if (p.stack.kotlin) append("The app is written in ${p.stack.label}" + (if (p.stack == AppStack.COMPOSE) " (explain @Composable, state with remember/mutableStateOf, setContent)" else " (explain Kotlin vs Java where it helps)") + ". ")
        append("Question: \"").append(question).append("\"\n")
        append(filesForPrompt(p, 60_000))
    }

    // ------------------------------------------------------------------ build errors (pasted / shared / read from CodeAssist's screen)
    data class BuildError(val file: String?, val line: Int?, val message: String) {
        override fun toString() = (if (file != null) "$file" + (if (line != null) ":$line" else "") + ": " else "") + message
    }

    private val ECJ = Regex("(?m)^\\s*\\d+\\.\\s*(ERROR|WARNING) in (\\S+?)\\s*\\(at line (\\d+)\\)\\s*\\n(?:[^\\n]*\\n){0,2}?\\s*\\^+\\s*\\n([^\\n]+)")
    private val FILE_LINE = Regex("([\\w./\\\\:-]*?([A-Za-z0-9_\\-]+\\.(?:java|kt|xml)))(?::|\\s*\\(\\s*line\\s*|\\s+line\\s+|\\[)(\\d+)(?::\\d+)?\\]?\\)?:?\\s*(?:error:?|e:|ERROR:?)?\\s*(.+)")
    private val PLAIN = Regex("(?i)^\\s*(?:error|e|fatal|failed)\\s*[:!-]\\s*(.+)$")

    fun parseErrors(log0: String): List<BuildError> {
        val log = log0.replace("\r\n", "\n").replace("file://", "")
        val out = ArrayList<BuildError>()
        for (m in ECJ.findAll(log)) if (m.groupValues[1] == "ERROR") out.add(BuildError(m.groupValues[2].substringAfterLast('/'), m.groupValues[3].toIntOrNull(), m.groupValues[4].trim()))
        if (out.isEmpty()) for (raw in log.lines()) {
            val ln = raw.trim(); if (ln.isEmpty()) continue
            if (Regex("(?i)\\bwarning\\b|^w:|deprecat").containsMatchIn(ln) && !Regex("(?i)error").containsMatchIn(ln)) continue
            val m = FILE_LINE.find(ln)
            if (m != null && Regex("(?i)error|cannot|not found|unresolved|expected|undefined|incompatible|missing|unknown|duplicate|must|invalid|failed|unreachable|already defined|does not|resolved").containsMatchIn(m.groupValues[4] + ln)) {
                out.add(BuildError(m.groupValues[2], m.groupValues[3].toIntOrNull(), m.groupValues[4].trim().removePrefix("error:").trim())); continue
            }
            val p = PLAIN.find(ln)
            if (p != null && p.groupValues[1].length > 6 && !p.groupValues[1].startsWith("Build failed", true)) out.add(BuildError(null, null, p.groupValues[1].trim()))
        }
        return out.distinctBy { it.toString() }.take(40)
    }

    // ------------------------------------------------------------------ auto fix loop (v1.40): watch CodeAssist after a handoff
    const val AUTO_ROUNDS = 3
    enum class Step { NONE, FIX, SUCCESS, GIVE_UP }
    /** Watch state: fixes done this session, signature of the last error handled (so the same panel isn't fixed twice). */
    data class Watch(val rounds: Int = 0, val lastSig: String = "", val over: Boolean = false)
    fun buildSucceeded(screen: String): Boolean = Regex("(?i)build (?:successful|succeeded|complete[d]?)|installing apk|app installed|installed successfully|install(?:ation)? (?:complete|successful)").containsMatchIn(screen)
    fun errorSig(screen: String): String {
        val e = parseErrors(screen)
        return if (e.isNotEmpty()) e.joinToString("|") { "${it.file}:${it.line}:${it.message.take(80)}" } else screen.lines().map { it.trim() }.filter { it.isNotEmpty() }.take(12).joinToString("|").take(400)
    }
    /** One look at CodeAssist's screen → what to do. FIX only for a NEW error; GIVE_UP after AUTO_ROUNDS fixes; SUCCESS ends the watch. */
    fun watchStep(w: Watch, screen: String?): Pair<Watch, Step> {
        if (w.over || screen.isNullOrBlank()) return w to Step.NONE
        if (buildSucceeded(screen) && !looksLikeBuildError(screen)) return w.copy(over = true) to Step.SUCCESS
        if (!looksLikeBuildError(screen)) return w to Step.NONE
        val sig = errorSig(screen)
        if (sig == w.lastSig) return w to Step.NONE
        if (w.rounds >= AUTO_ROUNDS) return w.copy(over = true, lastSig = sig) to Step.GIVE_UP
        return w.copy(rounds = w.rounds + 1, lastSig = sig) to Step.FIX
    }

    /** Does text read from a screen / shared look like a build error at all? */
    fun looksLikeBuildError(s: String): Boolean =
        parseErrors(s).isNotEmpty() || Regex("(?i)(build failed|compilation failed|cannot find symbol|cannot be resolved|unresolved reference|aapt2?|resource .* not found|\\.java:\\d+|\\.kt:\\d+|error in .*\\.java)").containsMatchIn(s)

    /** Map an error's bare file name to the project's path. */
    fun pathFor(p: Project, file: String?): String? = if (file == null) null else p.files.keys.firstOrNull { it.endsWith("/$file") || it == file }

    // ------------------------------------------------------------------ export / zip
    fun marker(p: Project): String = JSONObject().put("jarvis_project", p.id).put("name", p.name).put("package", p.pkg).put("made_by", "Friday (Friday)").put("updated", p.updated).toString(1)

    fun readme(p: Project): String = """# ${p.name}
Made by JARVIS inside JARVIS. Package: ${p.pkg}

Build on the phone with CodeAssist:
1. CodeAssist mein project khulega (JARVIS khud bhejta hai). Nahi khula? CodeAssist → Import → "Documents/JARVIS_Apps/${p.folder}.caproj" (ya ${p.folder}.zip).
2. Upar ▶ Run dabao → APK banega aur install hoga.
3. Error aaye? Error copy karke JARVIS ko bolo "error theek karo" (ya error text JARVIS ko share karo).

${Stacks.readmeLine(p.stack)}
"""

    /** Files as they go out: project + README + marker, secrets never. */
    fun exportFiles(p: Project, secret: String = ""): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        for ((k, v) in p.files) { if (isSecretPath(k)) continue; m[k] = if (secret.length >= 12) v.replace(secret, "YOUR_KEY") else v }
        m["README.md"] = readme(p); m[MARKER] = marker(p)
        return m
    }

    fun isSecretPath(p: String) = Regex("(?i)(keystore|\\.jks$|\\.keystore$|local\\.properties$|\\.env$|secrets?\\.|google-services\\.json)").containsMatchIn(p)

    fun zip(p: Project, secret: String = ""): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { z ->
            val root = p.folder
            z.putNextEntry(ZipEntry("$root/").apply { time = 1_700_000_000_000L }); z.closeEntry()
            for ((k, v) in exportFiles(p, secret).toSortedMap()) {
                z.putNextEntry(ZipEntry("$root/$k").apply { time = 1_700_000_000_000L }); z.write(v.toByteArray(Charsets.UTF_8)); z.closeEntry()
            }
        }
        return bos.toByteArray()
    }

    fun unzip(bytes: ByteArray): Map<String, String> = ZipInputStream(bytes.inputStream()).use { z ->
        val out = LinkedHashMap<String, String>()
        while (true) { val e = z.nextEntry ?: break; if (!e.isDirectory) out[e.name] = z.readBytes().toString(Charsets.UTF_8) }
        out
    }

    // ------------------------------------------------------------------ CodeAssist intents (pure specs; V140Android turns them into Intents)
    data class IntentSpec(val action: String, val pkg: String? = null, val data: String? = null, val type: String? = null, val grantRead: Boolean = false,
                          val extras: Map<String, String> = emptyMap(), val newTask: Boolean = true)

    fun openZipSpec(zipUri: String) = IntentSpec("android.intent.action.VIEW", CA_PKG, zipUri, "application/zip", grantRead = true)
    fun shareZipSpec(zipUri: String) = IntentSpec("android.intent.action.SEND", null, null, "application/zip", grantRead = true, extras = mapOf("android.intent.extra.STREAM" to zipUri))
    fun playStoreSpec(installedStore: Boolean = true) = IntentSpec("android.intent.action.VIEW", null, if (installedStore) CA_MARKET else CA_PLAY)
    fun projectsTreeDocUri(): String = "content://$CA_DOCS/document/" + encode(CA_PROJECTS_DOC)
    fun linkFolderSpec() = IntentSpec("android.intent.action.OPEN_DOCUMENT_TREE", extras = mapOf("android.provider.extra.INITIAL_URI" to projectsTreeDocUri()), newTask = false)

    /** URL-encode like Uri.encode (unreserved kept). */
    fun encode(s: String): String {
        val sb = StringBuilder()
        for (b in s.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt() and 0xff
            if ((c in 'a'.code..'z'.code) || (c in 'A'.code..'Z'.code) || (c in '0'.code..'9'.code) || c == '-'.code || c == '_'.code || c == '.'.code || c == '~'.code) sb.append(c.toChar())
            else sb.append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 15])
        }
        return sb.toString()
    }

    /** Which CodeAssist project folder holds this JARVIS project (its marker file), else the expected slug. */
    fun pickCaFolder(p: Project, folders: Map<String, String?>): String? {
        folders.entries.filter { it.value?.contains("\"jarvis_project\": \"${p.id}\"") == true || it.value?.contains("\"jarvis_project\":\"${p.id}\"") == true }.maxByOrNull { it.key.length }?.let { return it.key }
        return null
    }

    /** Steps shown/spoken when CodeAssist has to be driven by hand. */
    fun steps(p: Project?, installed: Boolean, linked: Boolean): List<String> {
        val folder = p?.folder ?: "<AppName>"
        return if (!installed) listOf("Play Store se CodeAssist install karo (free) — niche button", "Wapas aao aur \"CodeAssist mein bhejo\" dabao")
        else listOfNotNull(
            "Friday ne $folder.caproj bheja → CodeAssist khulega → \"Import\" dabao (pehli baar \"Open with CodeAssist\" chuno)",
            "Upar ▶ Run dabao → APK banega aur install hoga",
            "Error aaye → error copy karo, Friday ko bolo \"error theek karo\" (ya error Friday ko share karo)",
            if (linked) "Fix seedha CodeAssist ke project mein likha jayega — bas phir ▶ Run" else "Fix ke baad Friday naya .caproj deta hai → dobara Import → ▶ Run (folder link optional hai, Android 11+ pe shayad na chale)",
            "Na khule to: CodeAssist → Import → Documents/JARVIS_Apps/$folder.caproj chuno → Import")
    }
}

/**
 * Voice / typed / Telegram grammar for the app builder. Pure. Returns null when it isn't an Android-app ask, so the old parsers keep
 * websites ("website / web app / landing page" stay EDITH web), JARVIS's own settings ("app dark kar"), "WhatsApp kholo", app lock, etc.
 */
object ForgeParser {
    enum class Kind { BUILD, EDIT, FIX, LIST, EXPLAIN, UNDO, SEND, TEMPLATES, CONNECT, TAB, STACK }
    data class Ask(val kind: Kind, val text: String, val idea: String = "")

    /** [active] = an app project was worked on in the last hour or the builder screen is open; [caFront] = CodeAssist is on screen. */
    data class Ctx(val active: Boolean = false, val screenOpen: Boolean = false, val caFront: Boolean = false, val hasProjects: Boolean = false)

    private const val APPW = "(?:app|aap|apps|application|android app|mobile app|apk|ऐप|एप|एप्प|ऐप्प|एप्लीकेशन)"
    private const val BUILDW = "(?:bana|banao|bana do|banado|bana de|banade|bana dena|bana kar do|bana ke do|banake do|bnao|bna|bna do|bna de|bnado|banana hai|banani hai|" +
        "bana sakti ho|bana sakte ho|chahiye|chaiye|chiye|chahie|create karo|create kar do|create kar|develop karo|develop kar do|develop kar|ready karo|ready kar do|taiyar karo|" +
        "likh do|code karo|code kar do|बना|बनाओ|बना दो|बनादो|बना दे|चाहिए|बनाना है)"
    private val WEB = Regex("\\b(?:website|web site|webside|websit|web app|webapp|web page|webpage|landing page|portfolio|html|site|blog|link in bio|वेबसाइट)\\b")
    private val NOT_APP = Regex("\\b(?:logo|icon|poster|thumbnail|banner|image|photo|wallpaper|video|reel|shorts|song|gaana|gana|3d|lock|kholo|khol|open|band karo|install karo|uninstall|update karo|delete karo|hatao)\\b")
    private val EN_BUILD = Regex("^(?:please\\s+)?(?:make|build|create|develop|code)\\s+(?:me\\s+)?(?:a|an|my|the)?\\s*.{0,60}?\\b(?:android app|mobile app|app|application|apk)\\b.*$")
    private val LEAD = Regex("^(?:(?:hey|hi|ok|okay|oye|arey|are|jarvis|edith|edeeth|idith|friday|एडिथ|जार्विस)\\s+)+")

    fun clean(t: String): String = LEAD.replace(Forge.norm(t), "").trim()

    fun parse(raw: String, ctx: Ctx = Ctx()): Ask? {
        val t = clean(raw)
        if (t.isEmpty()) return null
        val hasApp = Regex("(?<![\\p{L}])$APPW(?![\\p{L}])").containsMatchIn(t)
        // v1.41 "ye app Tab se banwao" → WhatsApp to Tab with the idea + plan
        if (TabAsk.matches(raw, ctx.active || ctx.screenOpen)) return Ask(Kind.TAB, raw, ideaOf(t))
        // v1.42 "kotlin mein banao" / "compose mein banao" / "language java karo" (no app noun) → the App Builder's language picker
        Stacks.command(raw)?.let { c -> if (ctx.active || ctx.screenOpen || Regex("\\b(?:language|stack|bhasha)\\b").containsMatchIn(t)) return Ask(Kind.STACK, raw, c) }
        val ca = Regex("\\b(?:code ?assist|codeassist|कोड असिस्ट)\\b").containsMatchIn(t)
        // CodeAssist connection / projects list / templates
        if (ca && Regex("\\b(?:connect|jodo|jod do|link|setup|set up|kaise|how)\\b").containsMatchIn(t)) return Ask(Kind.CONNECT, raw)
        if (Regex("^(?:mere|meri|mera|my|jarvis ke|edith ke|banaye hue|banai hui|saare|sab)?\\s*(?:android |bane hue |banaye hue )?(?:apps|app projects|app project|projects)\\s*(?:list)?\\s*(?:dikhao|dikha do|kholo|khol do|batao|show|open)$").matches(t) ||
            Regex("^(?:app builder|app maker|apps builder|edith app builder)\\s*(?:kholo|khol do|open|open karo|dikhao)?$").matches(t) ||
            (ca && Regex("\\bprojects?\\b").containsMatchIn(t) && Regex("\\b(?:dikhao|kholo|list|batao)\\b").containsMatchIn(t))) return Ask(Kind.LIST, raw)
        if (Regex("\\b(?:ready|readymade|ready made|built in|offline)\\s+(?:apps|app templates|templates)\\b|\\bapp templates?\\b|\\bkaun ?se apps? bana (?:sakti|sakte|sakta) ho\\b").containsMatchIn(t)) return Ask(Kind.TEMPLATES, raw)
        // build errors → fix (needs app context, CodeAssist on screen, or the words build / codeassist)
        val errorWords = Regex("\\b(?:error|errors|eror|errer|err|एरर|build fail|build failed|failed|fail ho)\\b").containsMatchIn(t)
        val fixWords = Regex("\\b(?:theek|thik|thick|fix|solve|sahi|hatao|door|resolve|ठीक)\\b").containsMatchIn(t) || Regex("\\b(?:aa gaya|aa gya|aa raha|aaya|aya|aagaya|de raha|show ho raha)\\b").containsMatchIn(t)
        if (errorWords && (fixWords || Regex("\\bbuild\\b").containsMatchIn(t)) && !WEB.containsMatchIn(t) && !Regex("\\b(?:website|python|code studio|html|javascript|js)\\b").containsMatchIn(t)) {
            if (ctx.active || ctx.caFront || ca || Regex("\\b(?:build|apk|android)\\b").containsMatchIn(t) || (hasApp && ctx.hasProjects)) return Ask(Kind.FIX, raw)
        }
        if (Regex("^(?:isko|ise|isse|ye|yeh)\\s+(?:fix|theek|thik)\\s+(?:karo|kar do|kar)$").matches(t) && (ctx.active || ctx.caFront)) return Ask(Kind.FIX, raw)
        // send again / open in CodeAssist
        if ((ctx.active || ca) && Regex("\\b(?:codeassist|code assist)\\s+(?:mein|me|mai|pe|par)\\s+(?:bhejo|bhej do|bhej|kholo|khol do|daalo|dalo|open karo|import karo)\\b|^(?:dobara|phir se|fir se)\\s+(?:bhejo|bhej do)$").containsMatchIn(t)) return Ask(Kind.SEND, raw)
        // explain / undo on the current app
        if (ctx.active && Regex("\\b(?:samjhao|samjha do|samjhaao|samjha|explain|samajh nahi aaya|kaise kaam karta|kya karta hai)\\b").containsMatchIn(t) && Regex("\\b(?:code|app|isko|ye|mainactivity|java|layout|file|function|button)\\b").containsMatchIn(t)) return Ask(Kind.EXPLAIN, raw)
        if (ctx.active && Regex("^(?:undo|undo karo|undo kar do|pichla version|pehle jaisa karo|pehle jaisa kar do|wapas pehle jaisa(?: karo| kar do)?|change wapas lo|last change hatao)$").matches(t)) return Ask(Kind.UNDO, raw)
        // new app
        if (!WEB.containsMatchIn(t) && hasApp && !Regex("\\bapp\\s+lock\\b|\\bwhatsapp\\b").containsMatchIn(t)) {
            val hinglish = Regex("(?<![\\p{L}])$APPW(?![\\p{L}]).{0,120}?(?<![\\p{L}])$BUILDW(?![\\p{L}])").containsMatchIn(t) || Regex("(?<![\\p{L}])$BUILDW(?![\\p{L}]).{0,30}?(?<![\\p{L}])$APPW(?![\\p{L}])").containsMatchIn(t) && Regex("^(?:ek|mujhe|mere liye)").containsMatchIn(t)
            val english = EN_BUILD.matches(t)
            val isEdit = Regex("^(?:is|iss|isi|es|ise|isme|ismein|mere|meri|mera|current|existing|usi|us)\\s+(?:app\\s+)?(?:mein|me|mai|main|ke andar)\\b").containsMatchIn(t) || Regex("^(?:is|iss|isi|us)\\s+app\\b").containsMatchIn(t)
            if ((hinglish || english) && !isEdit) {
                val notApp = NOT_APP.find(t)
                // "app ka logo bana" / "app kholo" aren't new apps; "photo editor app bana" / "video player app bana" are
                val noun = Regex("(?<![\\p{L}])$APPW(?![\\p{L}])").find(t)!!
                if (notApp == null || notApp.range.first < noun.range.first) return Ask(Kind.BUILD, raw, ideaOf(t))
            }
        }
        // edits to the current app
        val editVerb = Regex("\\b(?:add karo|add kar do|add kardo|add kar|daalo|dalo|daal do|dal do|laga do|lagao|hata do|hatao|remove karo|badlo|badal do|change karo|change kar do|kar do|karo|bana do|banao|chahiye|replace karo|rakho|rakh do|add)\\b|\\b(?:add|remove|change|make)\\b").containsMatchIn(t)
        val editTarget = Regex("^(?:is|iss|isi|es|ise|isme|ismein|usme|usmein|mere|meri)\\s+(?:app|calculator|todo|notes|quiz|timer|counter)?\\s*(?:mein|me|mai|main|ke andar)?\\b|\\bapp\\s+(?:mein|me|mai|main)\\b|^(?:isme|ismein|usme)\\b").containsMatchIn(t)
        if (editVerb && editTarget && (ctx.active || ctx.hasProjects) && !Regex("\\b(?:jarvis|wallpaper|theme of jarvis)\\b").containsMatchIn(Forge.norm(raw).replace(Regex("^jarvis\\s+"), ""))) return Ask(Kind.EDIT, raw)
        if (ctx.screenOpen && editVerb && t.split(' ').size >= 2) return Ask(Kind.EDIT, raw)
        return null
    }

    /** "ek todo app banao jisme dark mode ho" → "todo app jisme dark mode ho". */
    fun ideaOf(t: String): String = t.replace(Regex("^(?:mujhe|muje|mere liye|please|plz)\\s+"), "").replace(Regex("^(?:ek|aik|a|an)\\s+"), "")
        .replace(Regex("\\s+(?:bana do|banado|bana de|banade|bana dena|banao|bana|bnao|bna do|bna de|bna|chahiye|chaiye|create karo|create kar do|develop karo|develop kar do|ready karo|taiyar karo|likh do)(?=\\s|$)"), " ")
        .replace(Regex("^(?:please\\s+)?(?:make|build|create|develop|code)\\s+(?:me\\s+)?(?:a|an|my)?\\s*"), "").replace(Regex("\\s+"), " ").trim()
}
