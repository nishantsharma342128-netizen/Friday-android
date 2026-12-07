package com.nishant.jarvis

import java.util.Locale

/**
 * v1.42 "EDITH App Builder — language choice" (Nishant, Oct 31 11:07 AM: "Android apps ek language mai nahi bante aise kar isme option bhi
 * dal de ki kotlin java xml Jetpack compose in sabhi ka").
 *
 * Pure Kotlin (V142Test). Stacks, verified on the box with CodeAssist's own CLI v3.34.0 (`codeassist create --template android-app /
 * compose-app` mirrored, packages opened by its own importer, then `codeassist assemble`):
 *  - JAVA_XML  — unchanged v1.40/41 projects (ecj, languageLevel JAVA_8, no libraries, offline).
 *  - KOTLIN_XML — .kt under app/src/main/kotlin/<pkg>/, module dependency "kotlin-stdlib" (CodeAssist ships the jar and re-provisions it
 *    on open: IdeServices.provisionKotlinStdlib; a .caproj never carries it — ProjectPackaging.isExcluded), JAVA_8, offline.
 *    Mixed Java + Kotlin in one module builds both ways (Kotlin → Java and Java → Kotlin calls, box-verified).
 *  - COMPOSE — CodeAssist's own compose-app template: activity-compose 1.13.0, compose ui/foundation 1.11.2, material3 1.4.0,
 *    ui-tooling-preview 1.11.2, `compose = true`, compileSdk/targetSdk 36, JAVA_17. First build downloads ~30 MB from Google Maven /
 *    Maven Central (needs internet once); material-icons is NOT in that set.
 */
enum class AppStack(val id: String, val label: String, val badge: String, val emoji: String) {
    JAVA_XML("java", "Java + XML", "Java", "☕"),
    KOTLIN_XML("kotlin", "Kotlin + XML", "Kotlin", "🟣"),
    COMPOSE("compose", "Kotlin + Jetpack Compose", "Compose", "🎨");

    val kotlin: Boolean get() = this != JAVA_XML
    val chip: String get() = "$emoji $badge"

    companion object {
        fun of(id: String?): AppStack = values().firstOrNull { it.id == id?.trim()?.lowercase(Locale.ROOT) } ?: JAVA_XML
    }
}

object Stacks {
    const val AUTO = "auto"
    /** Picker order (Java stays the default). */
    val CHOICES = listOf("java", "kotlin", "compose", AUTO)
    val COMPOSE_DEPS = listOf("kotlin-stdlib", "androidx.activity:activity-compose:1.13.0", "androidx.compose.ui:ui:1.11.2",
        "androidx.compose.foundation:foundation:1.11.2", "androidx.compose.material3:material3:1.4.0", "androidx.compose.ui:ui-tooling-preview:1.11.2")

    fun choiceLabel(c: String): String = when (c) { AUTO -> "✨ Auto (Friday chunegi)"; else -> AppStack.of(c).let { "${it.emoji} ${it.label}" } }
    fun choiceShort(c: String): String = when (c) { AUTO -> "✨ Auto"; else -> AppStack.of(c).chip }
    fun cleanChoice(c: String?): String = if (c in CHOICES) c!! else "java"

    // ------------------------------------------------------------------ words ("kotlin mein banao", "compose mein banao")
    private const val LB = "(?<![\\p{L}\\p{M}\\p{N}])"
    private const val RB = "(?![\\p{L}\\p{M}\\p{N}])"
    private val W_COMPOSE = Regex("$LB(?:jetpack\\s*compose|jet\\s*pack\\s*compose|compose|composable|कंपोज़|कम्पोज़|कंपोज|कम्पोज)$RB")
    private val W_KOTLIN = Regex("$LB(?:kotlin|kotlen|kotlinn|kottlin|katlin|कोटलिन|कॉटलिन)$RB")
    private val W_JAVA = Regex("$LB(?:java|jawa|जावा)$RB")
    private val W_AUTO = Regex("\\b(?:koi bhi language|kisi bhi language|language (?:tum|tu|aap|khud) (?:chuno|chun lo|decide karo)|auto language|best language)\\b")
    private val STRIP = Regex("(?:\\b(?:in|using|with)\\s+)?\\b(?:jetpack\\s*compose|jet\\s*pack\\s*compose|compose|kotlin|kotlen|katlin|java|jawa|xml|कोटलिन|जावा|कंपोज़|कम्पोज़)\\b(?:\\s*(?:\\+|and|aur|or)\\s*(?:xml|kotlin|java|compose)\\b)*(?:\\s+(?:language|lang|bhasha|code))?(?:\\s+(?:mein|me|mai|main|में|se|pe|par))?", RegexOption.IGNORE_CASE)

    /** The stack a request names, or null (then the picker decides). "kotlin compose" → COMPOSE; "java xml" → JAVA; "kotlin xml" → KOTLIN. */
    fun spoken(text: String): String? {
        val text = IshaAlias.toEdith(text)   // v1.65.1: "Friday" = the coder persona
        val t = Forge.norm(text)
        return when {
            W_COMPOSE.containsMatchIn(t) -> "compose"
            W_KOTLIN.containsMatchIn(t) -> "kotlin"
            W_JAVA.containsMatchIn(t) -> "java"
            W_AUTO.containsMatchIn(t) -> AUTO
            else -> null
        }
    }

    private val COMMAND = Regex("^(?:(?:ab|aage se|agle|agla|naye|nayi|new|sab|saare|apps?|app ko|isko|ise)\\s+)*(?:(?:apps?|app ki|ki|language|lang|stack|bhasha|coding)\\s+)*(?:(?:in|using)\\s+)?" +
        "(jetpack\\s*compose|compose|kotlin|java|auto|कोटलिन|जावा|कंपोज़)(?:\\s*(?:\\+|aur|and)?\\s*xml)?(?:\\s+(?:language|lang|bhasha|code))?(?:\\s+(?:mein|me|mai|main|में|se|pe|par))?" +
        "(?:\\s+(?:banao|bana do|banana|banaye|banana hai|karo|kar do|set karo|set kar do|chuno|chun lo|rakho|rakh do|use karo|likho|likh do|chahiye|chaiye))?(?:\\s+(?:please|plz|na))?$")

    /** A bare language command ("kotlin mein banao", "compose mein banao", "language java karo") → the picker id, else null. */
    fun command(text: String): String? {
        val text = IshaAlias.toEdith(text)   // v1.65.1: "Friday" = the coder persona
        val t = Regex("^(?:(?:hey|hi|ok|okay|jarvis|edith|friday)\\s+)+").replace(Forge.norm(text), "").trim()
        val m = COMMAND.matchEntire(t) ?: return null
        if (t.split(' ').size < 2 && !t.startsWith("compose") && !t.startsWith("kotlin")) return null
        return when {
            m.groupValues[1].contains("compose") || m.groupValues[1].contains("कंपोज़") -> "compose"
            m.groupValues[1].contains("kotlin") || m.groupValues[1].contains("कोटलिन") -> "kotlin"
            m.groupValues[1].contains("java") || m.groupValues[1].contains("जावा") -> "java"
            else -> AUTO
        }
    }

    /** The request without its language words (so "kotlin mein calculator app banao" still matches the calculator template / names it "Calculator"). */
    fun strip(text: String): String = STRIP.replace(text, " ").replace(Regex("\\s+"), " ").trim()

    private val MODERN = Regex("\\b(?:modern|material ?you|material ?3|material design|premium|stylish|fancy|beautiful|sundar|khubsurat|smooth|animation|animations|animated|animate|gradient|glass|glassmorphism|neumorph\\w*|cards?|card wala|dashboard|swipe|bottom ?sheet|ui badhiya|achha ui|acha ui|mast ui|cool ui|aesthetic|clean ui|minimal ui)\\b")
    private val SIMPLE = Regex("\\b(?:simple|basic|chhota|chota|easy|seedha|sirf|bas|offline|bina internet|beginner)\\b")

    /** Auto: modern-UI wishes → Compose; simple / offline → Java + XML (fastest, no download). */
    fun auto(request: String, plan: Forge.Plan? = null): AppStack {
        val t = Forge.norm(request + " " + (plan?.features?.joinToString(" ") ?: ""))
        if (MODERN.containsMatchIn(t) && !Regex("\\b(?:offline|bina internet)\\b").containsMatchIn(t)) return AppStack.COMPOSE
        if (SIMPLE.containsMatchIn(t)) return AppStack.JAVA_XML
        return AppStack.JAVA_XML
    }

    fun resolve(choice: String?, request: String, plan: Forge.Plan? = null): AppStack {
        val c = spoken(request) ?: cleanChoice(choice)
        return if (c == AUTO) auto(request, plan) else AppStack.of(c)
    }

    /** What a project's files are written in (a .kt with @Composable / setContent → Compose; any .kt → Kotlin; else Java). */
    fun detect(files: Map<String, String>): AppStack {
        val kt = files.filterKeys { it.endsWith(".kt") }
        if (kt.isEmpty()) return AppStack.JAVA_XML
        return if (kt.values.any { it.contains("@Composable") || Regex("\\bsetContent\\s*\\{").containsMatchIn(it) }) AppStack.COMPOSE else AppStack.KOTLIN_XML
    }

    fun ktPath(pkg: String, file: String): String = "app/src/main/kotlin/${pkg.replace('.', '/')}/$file"

    // ------------------------------------------------------------------ CodeAssist model (module.toml) per stack
    fun languageLevel(stack: AppStack): String = if (stack == AppStack.COMPOSE) "JAVA_17" else "JAVA_8"

    fun moduleToml(stack: AppStack, pkg: String): String {
        val compile = if (stack == AppStack.COMPOSE) 36 else 35
        val target = if (stack == AppStack.COMPOSE) 36 else 34
        val deps = when (stack) { AppStack.JAVA_XML -> emptyList(); AppStack.KOTLIN_XML -> listOf("kotlin-stdlib"); AppStack.COMPOSE -> COMPOSE_DEPS }
        val release = if (stack == AppStack.COMPOSE) "{ name = \"release\", debuggable = false, minifyEnabled = false, shrinkResources = false, proguardFiles = [\"proguard-android-optimize.txt\", \"proguard-rules.pro\"] }"
            else "{ name = \"release\", debuggable = false, minifyEnabled = false, shrinkResources = false }"
        val sb = StringBuilder()
        sb.append("version = 2\n\n[module]\ntype = \"android-app\"\nname = \"app\"\nlanguageLevel = \"${languageLevel(stack)}\"\noutput = \"build/classes\"\n\n")
        sb.append("[sourceSets.androidTest]\nscope = \"TEST_IMPLEMENTATION\"\njava = [\"src/androidTest/java\", \"src/androidTest/kotlin\"]\nresources = [\"src/androidTest/resources\"]\n\n")
        for (v in listOf("debug", "main", "release")) {
            sb.append("[sourceSets.$v]\nscope = \"IMPLEMENTATION\"\naidl = [\"src/$v/aidl\"]\nassets = [\"src/$v/assets\"]\njava = [\"src/$v/java\", \"src/$v/kotlin\"]\n")
            sb.append("jniLibs = [\"src/$v/jniLibs\"]\nres = [\"src/$v/res\"]\nresources = [\"src/$v/resources\"]\n\n")
        }
        sb.append("[sourceSets.test]\nscope = \"TEST_IMPLEMENTATION\"\njava = [\"src/test/java\", \"src/test/kotlin\"]\nresources = [\"src/test/resources\"]\n\n")
        if (deps.isNotEmpty()) sb.append("[dependencies]\nimplementation = [").append(deps.joinToString(", ") { "\"$it\"" }).append("]\n\n")
        sb.append("[android]\nnamespace = \"$pkg\"\ncompileSdk = $compile\nminSdk = 23\ntargetSdk = $target\nmanifest = \"src/main/AndroidManifest.xml\"\nversionCode = 1\nversionName = \"1.0\"\n")
        sb.append("isApplication = true\nmanifestPlaceholders = []\nbuildConfigFields = []\n")
        sb.append("buildTypes = [{ name = \"debug\", debuggable = true, minifyEnabled = false, shrinkResources = false }, $release]\n")
        if (stack == AppStack.COMPOSE) sb.append("compose = true\n")
        return sb.toString()
    }

    // ------------------------------------------------------------------ Gradle files (zip / Android Studio fallback; .caproj never carries them)
    fun rootGradle(stack: AppStack): String = when (stack) {
        AppStack.JAVA_XML -> "// Made by Friday (Friday). Opens in CodeAssist and in Android Studio.\nplugins {\n    id 'com.android.application' version '8.5.2' apply false\n}\n"
        AppStack.KOTLIN_XML -> "// Made by Friday (Friday) — Kotlin + XML. Opens in CodeAssist (.caproj) and in Android Studio.\nplugins {\n    id 'com.android.application' version '8.5.2' apply false\n    id 'org.jetbrains.kotlin.android' version '2.1.20' apply false\n}\n"
        AppStack.COMPOSE -> "// Made by Friday (Friday) — Kotlin + Jetpack Compose. Opens in CodeAssist (.caproj) and in Android Studio.\nplugins {\n    id 'com.android.application' version '8.9.1' apply false\n    id 'org.jetbrains.kotlin.android' version '2.1.20' apply false\n    id 'org.jetbrains.kotlin.plugin.compose' version '2.1.20' apply false\n}\n"
    }

    fun appGradle(stack: AppStack, pkg: String): String {
        if (stack == AppStack.JAVA_XML) return ""
        val compose = stack == AppStack.COMPOSE
        return """plugins {
    id 'com.android.application'
    id 'org.jetbrains.kotlin.android'
${if (compose) "    id 'org.jetbrains.kotlin.plugin.compose'\n" else ""}}

android {
    namespace '$pkg'
    compileSdk ${if (compose) 36 else 35}

    defaultConfig {
        applicationId '$pkg'
        minSdk 23
        targetSdk ${if (compose) 36 else 34}
        versionCode 1
        versionName '1.0'
    }

    buildTypes {
        release {
            minifyEnabled false
        }
    }

    compileOptions {
        sourceCompatibility JavaVersion.VERSION_${if (compose) "17" else "1_8"}
        targetCompatibility JavaVersion.VERSION_${if (compose) "17" else "1_8"}
    }
    kotlinOptions {
        jvmTarget = '${if (compose) "17" else "1.8"}'
    }
${if (compose) "    buildFeatures {\n        compose true\n    }\n" else ""}}

dependencies {
""" + (if (compose) COMPOSE_DEPS.drop(1).joinToString("") { "    implementation '$it'\n" } else "    // Kotlin + plain Android (android.*): builds offline in CodeAssist.\n") + "}\n"
    }

    // ------------------------------------------------------------------ prompts
    fun planWords(stack: AppStack): String = when (stack) {
        AppStack.JAVA_XML -> "Java + XML, no libraries"
        AppStack.KOTLIN_XML -> "Kotlin + XML layouts, android.* only, no libraries"
        AppStack.COMPOSE -> "Kotlin + Jetpack Compose Material3"
    }

    fun ruleLine(stack: AppStack): String = when (stack) {
        AppStack.JAVA_XML -> "Java 8, android.* only"
        AppStack.KOTLIN_XML -> "Kotlin + XML, android.* + Kotlin stdlib only, no androidx/kotlinx, no kapt"
        AppStack.COMPOSE -> "Kotlin + Jetpack Compose Material3 only, ComponentActivity + setContent, no material-icons, no kapt"
    }

    fun system(stack: AppStack, pkg: String, appName: String): String = when (stack) {
        AppStack.JAVA_XML -> Forge.system(pkg, appName)
        AppStack.KOTLIN_XML -> kotlinSystem(pkg, appName)
        AppStack.COMPOSE -> composeSystem(pkg, appName)
    }

    private fun common(pkg: String): String = """
- Package is exactly: $pkg  (every Kotlin file starts with "package $pkg"). Do NOT import any R class (R is in the same package).
- minSdk 23: ask dangerous permissions at runtime with checkSelfPermission/requestPermissions; list every permission the app needs on the <<<PERMS>>> line.
- MainActivity is the launcher. Do NOT write AndroidManifest.xml, build.gradle or module.toml (JARVIS writes them and registers every Activity).
- Already provided (do not redefine): string app_name, colors forge_accent and forge_on_accent, drawable ic_launcher, and the JARVIS DESIGN KIT (see the kit rules below). Resource file names: lowercase a-z 0-9 _.
- NO kapt, NO annotation processors (no Room @Entity/@Dao/@Database, no Hilt/Dagger @Inject, no @Parcelize, no kotlinx.serialization @Serializable), NO viewBinding/dataBinding, NO kotlin-android-extensions (kotlinx.android.synthetic is gone).
- Save data with SharedPreferences (+ org.json for lists). Network only if asked (INTERNET permission, HttpURLConnection on a background Thread, runOnUiThread for UI).
- Real, complete, working code. No TODO, no placeholders, no "..." in code. Handle empty input without crashing. Short Hinglish UI text.
""".trim()

    private fun output(kotlinPath: String): String = """
FILES you may write (paths exactly like this):
kotlin/<Name>.kt      res/values/strings.xml (or other res/values/<name>.xml)      res/drawable/<name>.xml (vector/shape only)$kotlinPath

OUTPUT FORMAT (strict, nothing outside the markers):
<<<NAME>>> short app name (1-3 words)
<<<PLAN>>> comma-separated list of files you will output
<<<PERMS>>> comma-separated permissions like RECORD_AUDIO, CAMERA (or none)
<<<SAY>>> 1-2 short casual Hinglish sentences (female voice, "maine bana diya") saying what the app does
<<<FILE kotlin/MainActivity.kt>>>
(complete file, no markdown fences)
<<<END>>>
For a small change to an EXISTING file you may send a patch instead:
<<<PATCH kotlin/MainActivity.kt>>>
<<<<<<< SEARCH
(exact lines copied from the current file)
=======
(replacement lines)
>>>> REPLACE
<<<END>>>
To remove a file: <<<DELETE kotlin/Old.kt>>>
Only if the request is impossible to understand: <<<ASK>>> one short Hinglish question, and no files.
""".trim()

    fun kotlinSystem(pkg: String, appName: String): String = """
You are Friday, an expert Android developer inside Nishant's JARVIS app. Nishant (India, codes only on his phone, Hinglish YouTuber "Phone to Code") asks for apps in Hinglish/Hindi/English (speech-to-text mistakes possible).
You write a COMPLETE native Android app in KOTLIN with XML layouts that he builds on his phone in the CodeAssist IDE (its own Kotlin compiler + aapt2 + D8, no Gradle, NO internet for libraries).

HARD RULES (the app must compile first time):
- Kotlin + XML layouts. Only android.*, java.*, org.json.* and the Kotlin standard library. NO AndroidX / AppCompat / Material Components / ConstraintLayout / RecyclerView / kotlinx.coroutines / any library. Screens extend android.app.Activity (class MainActivity : Activity()).
- Views: findViewById<Button>(R.id.btnAdd) — the type in <> must be the real widget in the layout. Lists: ListView + BaseAdapter or ArrayAdapter. Layouts: LinearLayout, FrameLayout, RelativeLayout, ScrollView, plain widgets.
- Kotlin, not Java: no 'new', no 'static' (use companion object / top-level), no (Type) casts (use 'as'), no checked exceptions needed. No lateinit on Int/Long/Boolean/Double. Prefer val; nullable types where Android returns null.
- Dark mode: in every Activity call UiKit.theme(this) BEFORE super.onCreate (follows the phone or the saved "dark" choice in getSharedPreferences("app", MODE_PRIVATE)); a 🌙 HeaderAction button calls UiKit.toggleDark(this). In layouts use kit colours (?attr/kitBg, ?attr/kitOnSurface, ?attr/kitMuted, ?attr/kitPrimary).
- Every R.id.x you use must exist as @+id/x in a layout; every R.layout / R.string / R.color / R.drawable / @string / @color must exist in files you write. Root layouts: android:fitsSystemWindows="true".
- Import EVERY Android class you use (android.widget.Toast, android.view.View, android.content.Intent …). Timers with Handler(Looper.getMainLooper()) / CountDownTimer.
${common(pkg)}

${output("      res/layout/<name>.xml      res/menu/<name>.xml")}
""".trim()

    fun composeSystem(pkg: String, appName: String): String = """
You are Friday, an expert Android developer inside Nishant's JARVIS app. Nishant (India, codes only on his phone, Hinglish YouTuber "Phone to Code") asks for apps in Hinglish/Hindi/English (speech-to-text mistakes possible).
You write a COMPLETE native Android app in KOTLIN with JETPACK COMPOSE (Material 3) that he builds on his phone in the CodeAssist IDE (its own Kotlin compiler with the Compose plugin, no Gradle).

HARD RULES (the app must compile first time):
- Libraries available are EXACTLY: androidx.activity:activity-compose 1.13.0, androidx.compose.ui / foundation 1.11.2, androidx.compose.material3 1.4.0, ui-tooling-preview (plus kotlinx.coroutines that come with them). Nothing else: NO material-icons (androidx.compose.material.icons does NOT exist here — use emoji or Text on buttons), NO androidx.compose.material.* (Material 2), NO navigation-compose, NO viewmodel-compose, NO AppCompat, NO Coil/Glide, NO Room.
- MainActivity: class MainActivity : ComponentActivity() { override fun onCreate(...) { super.onCreate(savedInstanceState); setContent { KitTheme(dark) { App() } } } }. No setContentView, no XML layouts.
- UI only in @Composable functions. State: var x by remember { mutableStateOf(...) } (import androidx.compose.runtime.getValue and setValue), lists with mutableStateListOf. Several screens = a state variable + when(screen) { } in one Activity (no navigation library); BackHandler from androidx.activity.compose for back.
- Theme: KitTheme(dark) { … } from the JARVIS DESIGN KIT (EdithKit.kt, already in the project) — start value kitDark(LocalContext.current); 'dark' saved in SharedPreferences("app") key "dark", toggled by a 🌙 HeaderAction. Use MaterialTheme.colorScheme colours, Scaffold(containerColor = MaterialTheme.colorScheme.background) for screens.
- TopAppBar / CenterAlignedTopAppBar need @OptIn(ExperimentalMaterial3Api::class). Explicit imports for everything (androidx.compose.foundation.layout.Column, androidx.compose.material3.Text, androidx.compose.ui.Modifier, androidx.compose.ui.unit.dp …), no wildcard imports.
- Lists: LazyColumn { items(list) { … } } (import androidx.compose.foundation.lazy.items). Text input: OutlinedTextField(value, onValueChange, label = { Text("…") }). Timers: LaunchedEffect + kotlinx.coroutines.delay. Context: LocalContext.current.
- Kotlin rules: no 'new', no 'static', no Java casts; no lateinit on primitives.
${common(pkg)}

${output("")}
""".trim()

    fun extraRules(stack: AppStack): String = when (stack) {
        AppStack.JAVA_XML -> ForgePro.EXTRA_RULES
        AppStack.KOTLIN_XML -> """
COMPILER TRAPS (Kotlin compiler against android.jar — check every one):
- Import every Android class you use; never import R or kotlinx.android.synthetic.
- findViewById<T>(R.id.x): T must match the widget in the XML (TextView id is not a Button).
- android:onClick="foo" in XML needs `fun foo(v: View)` in that Activity.
- Nullability: getStringExtra / getString(key, null) return String? — use ?: "" ; intent extras keys identical across files.
- No method/field may be used before it exists in some file you write; keep names identical across files.
- In strings.xml escape apostrophes as \' and use &amp; for &.
""".trim()
        AppStack.COMPOSE -> """
COMPILER TRAPS (Kotlin + Compose compiler — check every one):
- Every composable call is inside a @Composable function; remember/mutableStateOf only inside composables (or use mutableStateListOf at top level carefully).
- 'by remember' needs imports androidx.compose.runtime.getValue + androidx.compose.runtime.setValue.
- Modifier.weight only inside Row/Column scope; items(...) needs import androidx.compose.foundation.lazy.items.
- Color is androidx.compose.ui.graphics.Color (never android.graphics.Color in composables); dp/sp from androidx.compose.ui.unit.
- Material 3 names: OutlinedTextField, HorizontalDivider, Checkbox (not CheckBox), Switch, Slider, Card, Scaffold, TopAppBar (+ @OptIn(ExperimentalMaterial3Api::class)).
- NO Icons.* (no material-icons library). NO androidx.compose.material.* imports.
""".trim()
    }

    // ------------------------------------------------------------------ Kotlin checks (part of Forge.validate for Kotlin / Compose)
    private val KT_BAD_COMMON = listOf(
        Regex("(?m)^\\s*import\\s+kotlinx\\.android\\.synthetic[\\w.*]*") to "kotlinx.android.synthetic ab Kotlin mein nahi hai — findViewById<T>(R.id.x) use karo",
        Regex("(?m)^\\s*import\\s+(?:android\\.support\\.|com\\.google\\.|com\\.squareup\\.|io\\.reactivex|dagger\\.|butterknife|org\\.jetbrains\\.anko|io\\.coil|coil\\.|com\\.bumptech)[\\w.*]*") to "library import — CodeAssist mein ye library nahi hai",
        Regex("(?m)^\\s*import\\s+androidx\\.(?:room|hilt|databinding|navigation|appcompat|recyclerview|constraintlayout|cardview|fragment|work|datastore|lifecycle\\.viewmodel\\.compose)[\\w.*]*") to "androidx library jo project mein nahi hai",
        Regex("@(?:Parcelize|Entity|Dao|Database|HiltAndroidApp|AndroidEntryPoint|Inject|Module|InstallIn|Serializable|BindingAdapter|Keep)\\b") to "annotation processor / kapt wali annotation — CodeAssist mein kapt nahi chalta",
        Regex("\\bkapt\\b") to "kapt nahi chalta",
        Regex("\\b(?:DataBindingUtil|\\w+Binding\\.inflate)\\b") to "viewBinding/dataBinding nahi chalta — findViewById use karo",
        Regex("(?<![\\w.])new\\s+[A-Z]\\w*\\s*[(<\\[]") to "'new' Java ka hai — Kotlin mein seedha Button(this) likho",
        Regex("\\((?:TextView|Button|EditText|ImageView|ListView|View|CheckBox|Switch|SeekBar|LinearLayout)\\)\\s*findViewById") to "Java jaisa cast — findViewById<TextView>(R.id.x) likho",
        Regex("(?m)^\\s*(?:public|private|protected)?\\s*static\\s+") to "'static' Kotlin mein nahi — companion object ya top-level use karo",
        Regex("\\blateinit\\s+var\\s+\\w+\\s*:\\s*(?:Int|Long|Double|Float|Boolean|Char|Short|Byte)\\b") to "lateinit Int/Boolean pe nahi lagta — var x = 0 likho",
        Regex("(?m)^\\s*(?:public\\s+)?(?:final\\s+)?(?:class\\s+\\w+\\s+extends|void\\s+\\w+\\s*\\(|String\\[\\]\\s+\\w+)") to "ye Java syntax hai, Kotlin file mein",
    )
    private val KT_BAD_XML = listOf(
        Regex("(?m)^\\s*import\\s+(?:androidx\\.|kotlinx\\.)[\\w.*]*") to "Kotlin + XML mein androidx / kotlinx nahi (sirf android.* + Kotlin stdlib) — Compose chahiye to stack Compose chuno",
        Regex("@Composable|\\bsetContent\\s*\\{") to "Compose code Kotlin + XML project mein — stack Compose chuno ya XML layout use karo",
    )
    private val KT_BAD_COMPOSE = listOf(
        Regex("(?m)^\\s*import\\s+androidx\\.compose\\.material\\.icons[\\w.*]*|\\bIcons\\.(?:Default|Filled|Outlined|Rounded|Sharp|TwoTone|AutoMirrored)\\b") to "material-icons library nahi hai — emoji / Text use karo",
        Regex("(?m)^\\s*import\\s+androidx\\.compose\\.material\\.(?!icons)[\\w.*]*") to "Material 2 (androidx.compose.material) nahi — androidx.compose.material3 use karo",
        Regex("(?m)^\\s*import\\s+androidx\\.(?!compose\\.(?:ui|foundation|material3|material|runtime|animation)\\b|activity\\b|lifecycle\\b|core\\b|annotation\\b|savedstate\\b)[\\w.*]*") to "ye androidx library Compose template mein nahi hai",
        Regex("\\bAppCompatActivity\\b|\\bFragmentActivity\\b") to "AppCompat nahi — ComponentActivity use karo",
    )

    fun kotlinIssues(files: Map<String, String>, pkg: String, stack: AppStack): List<Forge.Issue> {
        val out = ArrayList<Forge.Issue>()
        val pkgPath = pkg.replace('.', '/')
        val kt = files.filterKeys { it.endsWith(".kt") }
        val main = kt.entries.firstOrNull { it.key.endsWith("/MainActivity.kt") }
        val mainJava = files.keys.any { it.endsWith("/MainActivity.java") }
        if (stack == AppStack.COMPOSE && main == null) out.add(Forge.Issue("kotlin/MainActivity.kt", "MainActivity.kt nahi hai (Compose launcher)"))
        if (stack == AppStack.KOTLIN_XML && main == null && !mainJava) out.add(Forge.Issue("kotlin/MainActivity.kt", "MainActivity nahi hai (launcher screen)"))
        if (stack == AppStack.KOTLIN_XML && kt.isEmpty()) out.add(Forge.Issue("kotlin/MainActivity.kt", "Kotlin project mein koi .kt file nahi"))
        for ((path, body) in kt) {
            val src = Forge.stripComments(body)
            val name = path.substringAfterLast('/').removeSuffix(".kt")
            if (!path.startsWith("app/src/main/kotlin/$pkgPath/") && !path.startsWith("app/src/main/java/$pkgPath/")) out.add(Forge.Issue(path, "galat folder — package $pkg ke andar hona chahiye"))
            val declared = Regex("(?m)^\\s*package\\s+([\\w.]+)").find(src)?.groupValues?.get(1)
            if (declared != pkg) out.add(Forge.Issue(path, "package line '${declared ?: "nahi"}' hai, '$pkg' honi chahiye"))
            if (Regex("(?m)^\\s*import\\s+[\\w.]+\\.R\\s*$").containsMatchIn(src)) out.add(Forge.Issue(path, "R import mat karo (R isi package mein hai)"))
            val codeOnly = ktCode(src)
            for ((re, why) in KT_BAD_COMMON) if (re.containsMatchIn(if (why.contains("import") || why.contains("library") || why.contains("synthetic")) src else codeOnly)) out.add(Forge.Issue(path, why))
            for ((re, why) in if (stack == AppStack.COMPOSE) KT_BAD_COMPOSE else KT_BAD_XML) if (re.containsMatchIn(if (why.startsWith("Compose code")) codeOnly else src)) out.add(Forge.Issue(path, why))
            if (!balancedKt(body)) out.add(Forge.Issue(path, "{ } ya ( ) adhoore — file kat gayi lagti hai"))
            if (name.endsWith("Activity") && !Regex("\\b(?:class|object)\\s+$name\\b").containsMatchIn(codeOnly)) out.add(Forge.Issue(path, "file ka naam aur class '$name' match nahi"))
            if (stack == AppStack.KOTLIN_XML && name.endsWith("Activity") && Regex("\\bclass\\s+$name\\b").containsMatchIn(codeOnly) &&
                Regex("\\bclass\\s+$name\\b[^\\{]*:\\s*(?:android\\.app\\.)?(?:ComponentActivity|AppCompatActivity)\\b").containsMatchIn(codeOnly)) out.add(Forge.Issue(path, "Kotlin + XML mein Activity android.app.Activity se banti hai"))
        }
        if (stack == AppStack.COMPOSE && main != null) {
            val c = ktCode(Forge.stripComments(main.value))
            if (!Regex("\\bclass\\s+MainActivity\\b[^\\{]*:\\s*(?:androidx\\.activity\\.)?ComponentActivity\\s*\\(").containsMatchIn(c)) out.add(Forge.Issue(main.key, "MainActivity : ComponentActivity() honi chahiye"))
            if (!Regex("\\bsetContent\\s*\\{").containsMatchIn(c)) out.add(Forge.Issue(main.key, "setContent { } nahi hai — Compose UI kahan dikhega?"))
            if (Regex("\\bsetContentView\\s*\\(").containsMatchIn(c)) out.add(Forge.Issue(main.key, "Compose app mein setContentView nahi — setContent { } use karo"))
            if (kt.filterKeys { !DesignKit.isKitPath(it) }.values.none { it.contains("@Composable") }) out.add(Forge.Issue(main.key, "koi @Composable function nahi"))
        }
        if (stack == AppStack.COMPOSE) for ((path, body) in files) if (path.contains("/res/layout") && path.endsWith(".xml") && body.isNotBlank())
            out.add(Forge.Issue(path, "Compose app mein XML layout ki zaroorat nahi (warning)", error = false))
        return out
    }

    /** Kotlin source without string / char literals (string templates ${'$'}{…} with nested quotes handled) and comments. */
    fun ktCode(src0: String): String {
        val s = src0; val sb = StringBuilder(s.length); var i = 0; val n = s.length
        while (i < n) {
            val c = s[i]
            if (c == '/' && i + 1 < n && s[i + 1] == '/') { while (i < n && s[i] != '\n') i++; continue }
            if (c == '/' && i + 1 < n && s[i + 1] == '*') { i += 2; while (i + 1 < n && !(s[i] == '*' && s[i + 1] == '/')) i++; i += 2; sb.append(' '); continue }
            if (c == '"') { i = skipString(s, i); sb.append("\"\""); continue }
            if (c == '\'') { var j = i + 1; if (j < n && s[j] == '\\') j += 2 else j++; while (j < n && s[j] != '\'' && j - i < 8) j++; sb.append("' '"); i = j + 1; continue }
            sb.append(c); i++
        }
        return sb.toString()
    }

    /** Index after the string literal starting at [start] ("…" or raw """…"""), following ${'$'}{ … } templates with their own nested strings. */
    private fun skipString(s: String, start: Int): Int {
        val n = s.length
        val raw = start + 2 < n && s[start + 1] == '"' && s[start + 2] == '"'
        var i = if (raw) start + 3 else start + 1
        while (i < n) {
            val c = s[i]
            if (!raw && c == '\\') { i += 2; continue }
            if (!raw && c == '\n') return i
            if (c == '$' && i + 1 < n && s[i + 1] == '{') {
                var depth = 1; i += 2
                while (i < n && depth > 0) {
                    when (s[i]) { '{' -> depth++; '}' -> depth--; '"' -> { i = skipString(s, i); continue } }
                    i++
                }
                continue
            }
            if (raw && c == '"' && i + 2 < n && s[i + 1] == '"' && s[i + 2] == '"') { var j = i + 3; while (j < n && s[j] == '"') j++; return j }
            if (!raw && c == '"') return i + 1
            i++
        }
        return n
    }

    fun balancedKt(src: String): Boolean {
        val c = ktCode(src); var b = 0; var p = 0
        for (ch in c) { when (ch) { '{' -> b++; '}' -> b--; '(' -> p++; ')' -> p-- }; if (b < 0 || p < 0) return false }
        return b == 0 && p == 0
    }

    /** Classes / objects / interfaces declared in Kotlin files (for imports + "unknown class" checks). */
    fun ktDeclared(files: Map<String, String>): Set<String> = files.filterKeys { it.endsWith(".kt") }.values
        .flatMap { v -> Regex("\\b(?:class|object|interface)\\s+([A-Z][A-Za-z0-9_]*)").findAll(ktCode(v)).map { it.groupValues[1] }.toList() }.toSet()

    // ------------------------------------------------------------------ deterministic Kotlin fixes (imports, @OptIn)
    val COMPOSE_KNOWN: Map<String, String> = LinkedHashMap<String, String>().apply {
        for (n in listOf("Text", "Button", "TextButton", "OutlinedButton", "ElevatedButton", "FilledTonalButton", "IconButton", "FloatingActionButton", "ExtendedFloatingActionButton",
            "Card", "ElevatedCard", "OutlinedCard", "CardDefaults", "ButtonDefaults", "Checkbox", "Switch", "Slider", "RadioButton", "OutlinedTextField", "TextField", "Scaffold",
            "TopAppBar", "CenterAlignedTopAppBar", "TopAppBarDefaults", "MaterialTheme", "Surface", "HorizontalDivider", "VerticalDivider", "AlertDialog", "CircularProgressIndicator",
            "LinearProgressIndicator", "SnackbarHost", "SnackbarHostState", "NavigationBar", "NavigationBarItem", "Tab", "TabRow", "DropdownMenu", "DropdownMenuItem", "AssistChip",
            "FilterChip", "Badge", "ListItem", "ExperimentalMaterial3Api", "darkColorScheme", "lightColorScheme", "Icon", "SwitchDefaults", "OutlinedTextFieldDefaults", "SegmentedButton"))
            put(n, "androidx.compose.material3.$n")
        for (n in listOf("Column", "Row", "Box", "Spacer", "Arrangement", "PaddingValues", "fillMaxSize", "fillMaxWidth", "fillMaxHeight", "padding", "height", "width", "size",
            "wrapContentSize", "aspectRatio", "statusBarsPadding", "navigationBarsPadding", "systemBarsPadding", "imePadding", "offset", "heightIn", "widthIn", "defaultMinSize", "FlowRow"))
            put(n, "androidx.compose.foundation.layout.$n")
        for (n in listOf("background", "clickable", "border", "isSystemInDarkTheme", "verticalScroll", "horizontalScroll", "rememberScrollState", "Image", "BorderStroke", "Canvas"))
            put(n, "androidx.compose.foundation.$n")
        put("RoundedCornerShape", "androidx.compose.foundation.shape.RoundedCornerShape"); put("CircleShape", "androidx.compose.foundation.shape.CircleShape")
        put("KeyboardOptions", "androidx.compose.foundation.text.KeyboardOptions"); put("KeyboardActions", "androidx.compose.foundation.text.KeyboardActions")
        for (n in listOf("LazyColumn", "LazyRow", "items", "itemsIndexed", "rememberLazyListState")) put(n, "androidx.compose.foundation.lazy.$n")
        put("LazyVerticalGrid", "androidx.compose.foundation.lazy.grid.LazyVerticalGrid"); put("GridCells", "androidx.compose.foundation.lazy.grid.GridCells")
        for (n in listOf("Composable", "remember", "mutableStateOf", "mutableIntStateOf", "mutableLongStateOf", "mutableFloatStateOf", "mutableStateListOf", "mutableStateMapOf",
            "derivedStateOf", "LaunchedEffect", "DisposableEffect", "SideEffect", "rememberCoroutineScope", "MutableState", "rememberUpdatedState"))
            put(n, "androidx.compose.runtime.$n")
        put("rememberSaveable", "androidx.compose.runtime.saveable.rememberSaveable")
        put("Modifier", "androidx.compose.ui.Modifier"); put("Alignment", "androidx.compose.ui.Alignment")
        put("Color", "androidx.compose.ui.graphics.Color"); put("Brush", "androidx.compose.ui.graphics.Brush")
        for (n in listOf("clip", "shadow", "alpha", "rotate", "scale")) put(n, "androidx.compose.ui.draw.$n")
        put("dp", "androidx.compose.ui.unit.dp"); put("sp", "androidx.compose.ui.unit.sp"); put("Dp", "androidx.compose.ui.unit.Dp")
        put("FontWeight", "androidx.compose.ui.text.font.FontWeight"); put("FontFamily", "androidx.compose.ui.text.font.FontFamily")
        put("TextAlign", "androidx.compose.ui.text.style.TextAlign"); put("TextOverflow", "androidx.compose.ui.text.style.TextOverflow"); put("TextStyle", "androidx.compose.ui.text.TextStyle")
        put("KeyboardType", "androidx.compose.ui.text.input.KeyboardType"); put("ImeAction", "androidx.compose.ui.text.input.ImeAction")
        put("PasswordVisualTransformation", "androidx.compose.ui.text.input.PasswordVisualTransformation")
        put("LocalContext", "androidx.compose.ui.platform.LocalContext"); put("Preview", "androidx.compose.ui.tooling.preview.Preview")
        put("stringResource", "androidx.compose.ui.res.stringResource"); put("painterResource", "androidx.compose.ui.res.painterResource")
        put("ComponentActivity", "androidx.activity.ComponentActivity"); put("setContent", "androidx.activity.compose.setContent")
        put("enableEdgeToEdge", "androidx.activity.enableEdgeToEdge"); put("BackHandler", "androidx.activity.compose.BackHandler")
        put("delay", "kotlinx.coroutines.delay"); put("launch", "kotlinx.coroutines.launch")
    }
    /** android.* names that clash with Compose names — not auto-imported in Compose files. */
    private val CLASH = setOf("Button", "Switch", "Color", "Canvas", "Image", "Toast2", "Spinner", "TextView", "CheckBox", "RadioButton", "SeekBar", "ImageView", "ListView", "EditText",
        "LinearLayout", "FrameLayout", "ScrollView", "ProgressBar", "Menu", "MenuItem")
    private val KOTLIN_BUILTIN = setOf("List", "ArrayList", "Map", "HashMap", "Set", "HashSet", "LinkedHashMap", "Iterator", "Comparator", "Collection")
    private val EXPERIMENTAL_M3 = Regex("\\b(?:TopAppBar|CenterAlignedTopAppBar|MediumTopAppBar|LargeTopAppBar|TopAppBarDefaults|ExposedDropdownMenuBox|ModalBottomSheet|SearchBar|DatePickerDialog|rememberDatePickerState|SegmentedButton|SingleChoiceSegmentedButtonRow)\\b")

    fun ktImports(src: String): List<String> = Regex("(?m)^\\s*import\\s+([\\w.]+(?:\\.\\*)?)(?:\\s+as\\s+\\w+)?\\s*;?\\s*$").findAll(src).map { it.groupValues[1] }.toList()

    /** Add the imports a free model forgot (Android classes; for Compose the Compose / runtime / unit names) + file-level @OptIn for experimental Material3. */
    fun fixKotlin(src: String, local: Set<String>, stack: AppStack): Pair<String, List<String>> {
        val c = ktCode(Forge.stripComments(src))
        val imps = ktImports(src)
        val wild = imps.filter { it.endsWith(".*") }.map { it.removeSuffix(".*") }
        val simple = imps.filter { !it.endsWith(".*") }.map { it.substringAfterLast('.') }.toSet()
        val need = LinkedHashSet<String>()
        fun want(n: String, fq: String) { if (n !in local && n !in simple && !wild.contains(fq.substringBeforeLast('.'))) need.add(fq) }
        val compose = stack == AppStack.COMPOSE
        for ((n, fq) in Rules.KNOWN) {
            if (n in KOTLIN_BUILTIN) continue   // kotlin.collections.List / Map / … are already in scope; java.util ones would shadow them
            if (compose && (n in CLASH || n in COMPOSE_KNOWN)) continue
            if (Regex("(?<![\\w.])$n(?=\\s*[.(<]|\\s*[)>,=?\\{]|\\s*$)|:\\s*$n\\b|\\bas\\??\\s+$n\\b|\\bis\\s+$n\\b|<$n[>?]", RegexOption.MULTILINE).containsMatchIn(c)) want(n, fq)
        }
        if (compose) for ((n, fq) in COMPOSE_KNOWN) {
            val used = if (n[0].isUpperCase()) Regex("(?<![\\w.])$n\\b(?!\\s*=)|@$n\\b").containsMatchIn(c)
                else when (n) {
                    "dp", "sp" -> Regex("\\.$n\\b").containsMatchIn(c)
                    "padding", "height", "width", "size", "fillMaxSize", "fillMaxWidth", "fillMaxHeight", "background", "clickable", "border", "clip", "shadow", "alpha", "rotate", "scale",
                    "verticalScroll", "horizontalScroll", "wrapContentSize", "aspectRatio", "offset", "heightIn", "widthIn", "defaultMinSize", "statusBarsPadding", "navigationBarsPadding",
                    "systemBarsPadding", "imePadding" -> Regex("\\.$n\\s*\\(").containsMatchIn(c)
                    "launch" -> Regex("\\.launch\\s*\\{|(?<![\\w.])launch\\s*\\{").containsMatchIn(c)
                    else -> Regex("(?<![\\w.])$n\\s*[(\\{]").containsMatchIn(c)
                }
            if (used) want(n, fq)
        }
        if (compose || stack == AppStack.KOTLIN_XML) {
            if (Regex("\\bby\\s+(?:remember|rememberSaveable|mutableStateOf|mutable\\w+StateOf|derivedStateOf)\\b").containsMatchIn(c)) {
                want("getValue", "androidx.compose.runtime.getValue"); want("setValue", "androidx.compose.runtime.setValue")
            }
        }
        var out = src; val notes = ArrayList<String>()
        if (stack == AppStack.KOTLIN_XML) need.removeAll { it.startsWith("androidx.") }
        if (need.isNotEmpty()) {
            val lines = need.joinToString("") { "import $it\n" }
            val m = Regex("(?m)^\\s*package\\s+[\\w.]+\\s*;?[^\\n]*\\n").find(out)
            out = if (m != null) out.substring(0, m.range.last + 1) + "\n" + lines + out.substring(m.range.last + 1) else lines + out
            notes.add("import " + need.joinToString(", ") { it.substringAfterLast('.') })
        }
        if (compose && EXPERIMENTAL_M3.containsMatchIn(c) && !src.contains("ExperimentalMaterial3Api::class")) {
            out = "@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)\n\n" + out
            notes.add("@OptIn(ExperimentalMaterial3Api)")
        }
        return out to notes
    }

    // ------------------------------------------------------------------ CodeAssist / errors
    fun readmeLine(stack: AppStack): String = when (stack) {
        AppStack.JAVA_XML -> "Plain Android (Java 8, android.* only, no libraries) — builds offline. Also opens in Android Studio."
        AppStack.KOTLIN_XML -> "Kotlin + XML (android.* + Kotlin stdlib, no libraries) — builds offline in CodeAssist (it ships kotlin-stdlib). Also opens in Android Studio."
        AppStack.COMPOSE -> "Kotlin + Jetpack Compose (Material3, same libraries as CodeAssist's own Compose template). The FIRST build needs internet once (~30 MB download), then offline."
    }

    /** One-line hint shown after a handoff. */
    fun handoffNote(stack: AppStack): String = when (stack) {
        AppStack.COMPOSE -> " (Compose: pehli baar Run pe internet ON rakhna — CodeAssist ~30 MB libraries ek baar download karega.)"
        else -> ""
    }
}
