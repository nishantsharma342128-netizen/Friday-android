package com.nishant.jarvis

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * v1.44 "EDITH apps ka UI ekdum premium" (Nishant, Oct 31 12:44 PM: "jo bhi app mai EDITH se banwaun uska UI bahut accha ho, abhi bahut
 * basic bana rahi hai").
 *
 * 🎨 EDITH Design Kit — injected into EVERY project EDITH makes (AI generation, the 19 ready apps, App Mixer, old projects on their next
 * save): Java/Kotlin + XML get pure-framework resources (assets/kit/xml/res: KitLight/KitDark themes with ?attr colours, auto dark mode via
 * values-night, styles Kit.Header/Card/ListRow/Button(.Soft/.Outline/.Text/.Icon/.Danger)/Key/Fab/Input/Chip/EmptyState/BottomBar/Tab,
 * shape/gradient/ripple/vector drawables) + UiKit.java / UiKit.kt (theme, polish = press + enter animations, snack, row, empty, card);
 * Compose gets EdithKit.kt (KitTheme with colour scheme/typography/shapes + GradientHeader, KitTopBar, AppCard, FeatureCard, ListRow,
 * PrimaryButton, SoftButton, OutlineButton, KitTextField, EmptyState, StatChip, KitFab, KitBottomBar, AnimatedItem, pressScale).
 * No new libraries: XML builds offline in CodeAssist; Compose uses only the Material 3 it already had.
 * Palettes (Ocean, Sunset, Mint, Purple, Mono Dark, Auto = the app's colour) × styles (Modern, Minimal, Glass, Playful); the choice rides
 * in the project as a marker line (edith-kit palette=… style=…) so every later save keeps it.
 *
 * Pure Kotlin (V144Test): the files come from assets/kit through [read] (app assets, or src/main/assets on the JVM).
 */
object DesignKit {
    data class Choice(val palette: String = "auto", val style: String = "modern")
    data class Pal(val id: String, val name: String, val primary: String, val primaryD: String, val grad1: String, val grad2: String,
                   val bgL: String, val bgD: String, val surfD: String, val onPrimary: String = "#FFFFFF", val onPrimaryD: String? = null)
    data class Sty(val id: String, val name: String, val radius: Int, val btnRadius: Int, val headerRadius: Int, val inputRadius: Int, val keyRadius: Int,
                   val elev: Int, val elevHeader: Int, val angle: Int, val outlined: Boolean, val glass: Boolean, val btnGradient: Boolean)

    val PALETTES: LinkedHashMap<String, Pal> = linkedMapOf(
        "auto" to Pal("auto", "🎨 App ka rang", "#7C3AED", "#A78BFA", "#8B5CF6", "#EC4899", "#F7F5FF", "#0F0B1A", "#1A1528"),
        "ocean" to Pal("ocean", "🌊 Ocean", "#2563EB", "#60A5FA", "#0EA5E9", "#6366F1", "#F3F6FB", "#0B1120", "#151C2C"),
        "sunset" to Pal("sunset", "🌅 Sunset", "#F43F5E", "#FB7185", "#FB923C", "#EC4899", "#FFF6F3", "#160E11", "#22171B"),
        "mint" to Pal("mint", "🌿 Mint", "#059669", "#34D399", "#10B981", "#0EA5E9", "#F1FAF6", "#08130F", "#12201A"),
        "purple" to Pal("purple", "💜 Purple", "#7C3AED", "#A78BFA", "#8B5CF6", "#EC4899", "#F6F4FE", "#0F0B1A", "#1A1528"),
        "mono" to Pal("mono", "🖤 Mono Dark", "#18181B", "#FAFAFA", "#18181B", "#52525B", "#F4F4F5", "#09090B", "#18181B", onPrimaryD = "#18181B"))
    val STYLES: LinkedHashMap<String, Sty> = linkedMapOf(
        "modern" to Sty("modern", "✨ Modern", 20, 100, 28, 16, 22, 4, 6, 315, outlined = false, glass = false, btnGradient = true),
        "minimal" to Sty("minimal", "◻️ Minimal", 12, 12, 0, 12, 12, 0, 0, 0, outlined = true, glass = false, btnGradient = false),
        "glass" to Sty("glass", "🫧 Glass", 24, 100, 32, 18, 24, 2, 0, 315, outlined = false, glass = true, btnGradient = true),
        "playful" to Sty("playful", "🎈 Playful", 28, 100, 36, 22, 28, 6, 8, 45, outlined = false, glass = false, btnGradient = true))

    /** The builder's current pick (App Builder / Mixer "🎨 UI style" + palette); new projects take it. */
    @Volatile var current: Choice = Choice()

    /** Asset reader (path under assets/). Default: the app's assets, or src/main/assets when running as a JVM test. */
    @Volatile var read: (String) -> String? = { path ->
        try { AppCtx.ctx?.assets?.open(path)?.bufferedReader()?.use { it.readText() } } catch (_: Exception) { null }
            ?: listOf("src/main/assets/$path", "app/src/main/assets/$path").map { File(it) }.firstOrNull { it.isFile }?.readText()
    }

    fun choice(palette: String?, style: String?) = Choice(palette?.takeIf { it in PALETTES } ?: "auto", style?.takeIf { it in STYLES } ?: "modern")

    // ------------------------------------------------------------------ colour math (same as the box harness kitgen.py)
    private fun rgb(h: String): IntArray { val s = h.trim().removePrefix("#").takeLast(6); return intArrayOf(s.substring(0, 2).toInt(16), s.substring(2, 4).toInt(16), s.substring(4, 6).toInt(16)) }
    private fun hex(r: Double, g: Double, b: Double): String = String.format(Locale.ROOT, "#%02X%02X%02X", Math.round(r).toInt().coerceIn(0, 255), Math.round(g).toInt().coerceIn(0, 255), Math.round(b).toInt().coerceIn(0, 255))
    fun mix(a: String, b: String, t: Double): String { val x = rgb(a); val y = rgb(b); return hex(x[0] + (y[0] - x[0]) * t, x[1] + (y[1] - x[1]) * t, x[2] + (y[2] - x[2]) * t) }
    fun alpha(h: String, a: Double): String = String.format(Locale.ROOT, "#%02X", Math.round(a * 255).toInt()) + h.trim().removePrefix("#").takeLast(6)
    fun lum(h: String): Double { val c = rgb(h); return (0.299 * c[0] + 0.587 * c[1] + 0.114 * c[2]) / 255.0 }
    /** Python colorsys HLS round trip: hue shift in degrees, saturation / lightness deltas. */
    fun shift(h: String, dh: Double, ds: Double = 0.0, dl: Double = 0.0): String {
        val c = rgb(h); val r = c[0] / 255.0; val g = c[1] / 255.0; val b = c[2] / 255.0
        val mx = maxOf(r, g, b); val mn = minOf(r, g, b); var l = (mn + mx) / 2.0
        var hh: Double; var s: Double
        if (mn == mx) { hh = 0.0; s = 0.0 } else {
            s = if (l <= 0.5) (mx - mn) / (mx + mn) else (mx - mn) / (2.0 - mx - mn)
            val rc = (mx - r) / (mx - mn); val gc = (mx - g) / (mx - mn); val bc = (mx - b) / (mx - mn)
            hh = when { r == mx -> bc - gc; g == mx -> 2.0 + rc - bc; else -> 4.0 + gc - rc }
            hh = ((hh / 6.0) % 1.0 + 1.0) % 1.0
        }
        hh = ((hh + dh / 360.0) % 1.0 + 1.0) % 1.0; l = (l + dl).coerceIn(0.0, 1.0); s = (s + ds).coerceIn(0.0, 1.0)
        if (s == 0.0) return hex(l * 255, l * 255, l * 255)
        val m2 = if (l <= 0.5) l * (1.0 + s) else l + s - l * s; val m1 = 2.0 * l - m2
        fun v(hue0: Double): Double { val hue = ((hue0 % 1.0) + 1.0) % 1.0
            return when { hue < 1.0 / 6 -> m1 + (m2 - m1) * hue * 6.0; hue < 0.5 -> m2; hue < 2.0 / 3 -> m1 + (m2 - m1) * (2.0 / 3 - hue) * 6.0; else -> m1 } }
        return hex(v(hh + 1.0 / 3) * 255, v(hh) * 255, v(hh - 1.0 / 3) * 255)
    }

    fun palette(id: String, accent: String): Pal {
        PALETTES[id]?.takeIf { id != "auto" }?.let { return it }
        val a = accent.takeIf { Regex("#[0-9A-Fa-f]{6}").matches(it.trim()) }?.trim()?.uppercase(Locale.ROOT) ?: "#7C3AED"
        return Pal("auto", "🎨 App ka rang", a, if (lum(a) < 0.55) shift(a, 0.0, 0.0, 0.12) else a, shift(a, -10.0, 0.0, 0.05), shift(a, 24.0, 0.0, -0.03),
            mix("#FFFFFF", a, 0.035), mix("#0B0F19", a, 0.05), mix("#151B28", a, 0.06))
    }

    fun values(c: Choice, accent: String): Map<String, String> {
        val p = palette(c.palette, accent); val st = STYLES[c.style] ?: STYLES.getValue("modern")
        val onPrimaryD = p.onPrimaryD ?: if (lum(p.primaryD) < 0.6) "#FFFFFF" else "#0F172A"
        val g1 = if (st.btnGradient) p.grad1 else p.primary; val g2 = if (st.btnGradient) p.grad2 else p.primary
        val glass = st.glass
        val v = LinkedHashMap<String, String>()
        v["STYLE_NAME"] = st.name; v["PALETTE_NAME"] = p.name; v["PALETTE_ID"] = if (c.palette in PALETTES) c.palette else "auto"; v["STYLE_ID"] = st.id
        v["PRIMARY"] = p.primary; v["PRIMARY_D"] = p.primaryD; v["ON_PRIMARY"] = p.onPrimary; v["ON_PRIMARY_D"] = onPrimaryD
        v["GRAD1"] = g1; v["GRAD2"] = g2; v["BG_L"] = p.bgL; v["BG_D"] = p.bgD
        v["SURF_L"] = if (glass) "#D9FFFFFF" else "#FFFFFF"; v["SURF_D"] = if (glass) alpha(p.surfD, 0.85) else p.surfD
        v["SURF2_L"] = if (p.primary != "#18181B") mix("#FFFFFF", p.primary, 0.045) else "#F4F4F5"; v["SURF2_D"] = mix(p.surfD, "#FFFFFF", 0.05)
        v["OUTLINE_L"] = if (glass) "#80FFFFFF" else mix("#E5E7EB", p.primary, 0.06); v["OUTLINE_D"] = mix(p.surfD, "#FFFFFF", 0.12)
        v["SOFT_L"] = alpha(p.primary, 0.12); v["SOFT_D"] = alpha(p.primaryD, 0.18)
        v["SHADOW_L"] = if (st.outlined) "#00000000" else "#120F172A"; v["SHADOW_D"] = if (st.outlined) "#00000000" else "#40000000"
        v["STATUS_L"] = g1; v["STATUS_D"] = g1
        v["RADIUS"] = "${st.radius}"; v["BTN_RADIUS"] = "${st.btnRadius}"; v["HEADER_RADIUS"] = "${st.headerRadius}"; v["INPUT_RADIUS"] = "${st.inputRadius}"
        v["KEY_RADIUS"] = "${st.keyRadius}"; v["ELEV"] = "${st.elev}"; v["ELEV_HEADER"] = "${st.elevHeader}"; v["GRAD_ANGLE"] = "${st.angle}"
        v["FONT"] = "sans-serif"; v["FONT_BOLD"] = if (st.id == "playful") "sans-serif-black" else "sans-serif"
        v["OUTLINED"] = "${st.outlined}"; v["GLASS"] = "$glass"; v["FONT_FAMILY"] = if (st.id != "minimal") "FontFamily.SansSerif" else "FontFamily.Default"
        v["BTN_FILL"] = if (st.btnGradient) "<gradient android:angle=\"${st.angle}\" android:endColor=\"@color/kit_grad_end\" android:startColor=\"@color/kit_grad_start\" />" else "<solid android:color=\"?attr/kitPrimary\" />"
        if (glass) {
            v["WIN_L"] = "    <gradient android:angle=\"315\" android:startColor=\"${mix("#FFFFFF", p.grad1, 0.18)}\" android:centerColor=\"${p.bgL}\" android:endColor=\"${mix("#FFFFFF", p.grad2, 0.20)}\" />\n"
            v["WIN_D"] = "    <gradient android:angle=\"315\" android:startColor=\"${mix(p.bgD, p.grad1, 0.18)}\" android:endColor=\"${mix(p.bgD, p.grad2, 0.14)}\" />\n"
        } else { v["WIN_L"] = "    <solid android:color=\"${p.bgL}\" />\n"; v["WIN_D"] = "    <solid android:color=\"${p.bgD}\" />\n" }
        for (k in listOf("PRIMARY", "PRIMARY_D", "ON_PRIMARY", "ON_PRIMARY_D", "GRAD1", "GRAD2", "BG_L", "BG_D", "SURF_L", "SURF_D", "SURF2_L", "SURF2_D", "OUTLINE_L", "OUTLINE_D", "SOFT_L", "SOFT_D")) {
            val h = v.getValue(k).removePrefix("#"); v["C_$k"] = "0x" + (if (h.length == 6) "FF$h" else h).uppercase(Locale.ROOT)
        }
        return v
    }

    fun fill(text: String, v: Map<String, String>): String {
        var t = text
        for (k in v.keys.sortedByDescending { it.length }) t = t.replace("__${k}__", v.getValue(k))
        return t
    }

    /** Full project paths of the kit for this stack (forge_app.xml is the scaffold's, not the kit's). */
    fun files(stack: AppStack, pkg: String, accent: String, c: Choice = current): Map<String, String> {
        val v = values(c, accent); val out = LinkedHashMap<String, String>()
        if (stack == AppStack.COMPOSE) {
            read("kit/compose/EdithKit.kt")?.let { out[Stacks.ktPath(pkg, "EdithKit.kt")] = fill(it, v).replace("__PKG__", pkg) }
            return out
        }
        val list = read("kit/files.json")?.let { j -> JSONArray(j).let { a -> (0 until a.length()).map { a.getString(it) } } } ?: emptyList()
        for (rel in list) read("kit/xml/$rel")?.let { out["app/src/main/$rel"] = fill(it, v) }
        if (stack == AppStack.KOTLIN_XML) read("kit/kotlin/UiKit.kt")?.let { out[Stacks.ktPath(pkg, "UiKit.kt")] = it.replace("__PKG__", pkg) }
        else read("kit/java/UiKit.java")?.let { out["app/src/main/java/${pkg.replace('.', '/')}/UiKit.java"] = it.replace("__PKG__", pkg) }
        return out
    }

    private val MARK = Regex("edith-kit palette=([a-z]+) style=([a-z]+)")
    /** The kit choice a project already carries (null = an old project without the kit). */
    fun choiceIn(files: Map<String, String>): Choice? {
        for ((k, v) in files) if (k.endsWith("/kit_theme.xml") || k.endsWith("/EdithKit.kt")) MARK.find(v)?.let { return choice(it.groupValues[1], it.groupValues[2]) }
        return null
    }
    fun hasKit(files: Map<String, String>) = choiceIn(files) != null

    /** Files EDITH owns and rewrites (never stripped / never shown to the AI as editable). */
    fun isKitPath(path: String): Boolean {
        val n = path.substringAfterLast('/')
        return (path.contains("/res/") && (n.startsWith("kit_") && n.endsWith(".xml"))) || n == "UiKit.java" || n == "UiKit.kt" || n == "EdithKit.kt"
    }

    fun label(c: Choice): String = (PALETTES[c.palette]?.name ?: "🎨") + " · " + (STYLES[c.style]?.name ?: "✨ Modern")

    // ------------------------------------------------------------------ AI prompts: the kit is MANDATORY
    fun promptRules(stack: AppStack): String = when (stack) {
        AppStack.COMPOSE -> """
JARVIS DESIGN KIT (mandatory — Nishant wants every app to look like a polished Play Store app, NOT basic):
- EdithKit.kt is already in the project (same package, JARVIS writes it — never write or redefine it, never declare KitTheme/Kit/AppCard/ListRow/PrimaryButton etc. yourself). Use it:
  KitTheme(dark) { … } instead of MaterialTheme(...) — start value kitDark(LocalContext.current), save "dark" in SharedPreferences("app") when the ◐/🌙 HeaderAction is tapped.
  GradientHeader(title, subtitle, emoji, actions = { HeaderAction("🌙") { … } }) { optional StatChip(value, label, onHeader = true) row } on the main screen; KitTopBar(title, onBack) on inner screens.
  AppCard(modifier, onClick, onLongClick) { … } for every content block; FeatureCard(emoji, title, subtitle) { } for home grids (LazyVerticalGrid 2 columns, spacedBy 12.dp).
  ListRow(title, subtitle, emoji, onClick, onLongClick, trailing) inside LazyColumn(contentPadding = KitContentPadding, verticalArrangement = Arrangement.spacedBy(10.dp)), each wrapped in AnimatedItem(index) { }.
  PrimaryButton(text, onClick) (gradient pill), SoftButton / OutlineButton for secondary, KitTextField(value, onValueChange, label) for inputs, KitFab(onClick) for "new", EmptyState(emoji, title, text) when a list is empty, SectionTitle("…"), KitBottomBar(listOf("🏠" to "Home", …), selected, onSelect) for tabs.
- Colours only from MaterialTheme.colorScheme.* or Kit.* (Kit.Danger/Success/Warning, Kit.headerBrush) — no Color(0xFF…) literals in screens (Color.White on the gradient header is fine). Typography: MaterialTheme.typography.displayLarge/headlineMedium/titleLarge/titleMedium/bodyLarge/bodyMedium/labelMedium.
- Scaffold(containerColor = MaterialTheme.colorScheme.background) with NO TopAppBar (the GradientHeader/KitTopBar is the top bar). Spacing 16.dp sides, 10–16.dp gaps. Emoji as icons (no material-icons).
Example:
@Composable
fun HomeScreen(items: List<Habit>, dark: Boolean, onDark: () -> Unit, onOpen: (Habit) -> Unit, onAdd: () -> Unit) {
    Scaffold(containerColor = MaterialTheme.colorScheme.background, floatingActionButton = { KitFab(onClick = onAdd) }) { inner ->
        Column(Modifier.fillMaxSize().padding(bottom = inner.calculateBottomPadding())) {
            GradientHeader("Habits", "Aaj ka streak 🔥", actions = { HeaderAction(if (dark) "☀️" else "🌙", onDark) }) {
                Spacer(Modifier.height(16.dp)); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { StatChip("${'$'}{items.size}", "habits", onHeader = true) }
            }
            if (items.isEmpty()) EmptyState("🌱", "Koi habit nahi", "Neeche + dabao aur pehli habit banao")
            else LazyColumn(contentPadding = KitContentPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(items) { i, h -> AnimatedItem(i) { ListRow(h.name, "${'$'}{h.days} din streak", "🔥", onClick = { onOpen(h) }) } }
            }
        }
    }
}
""".trim()
        else -> {
            val ui = if (stack == AppStack.KOTLIN_XML) "UiKit.kt" else "UiKit.java"
            val code = if (stack == AppStack.KOTLIN_XML) "override fun onCreate(savedInstanceState: Bundle?) { UiKit.theme(this); super.onCreate(savedInstanceState); setContentView(R.layout.activity_main); …; UiKit.polish(this) }"
                else "protected void onCreate(Bundle b) { UiKit.theme(this); super.onCreate(b); setContentView(R.layout.activity_main); …; UiKit.polish(this); }"
            """
JARVIS DESIGN KIT (mandatory — Nishant wants every app to look like a polished Play Store app, NOT basic):
- Already in the project (JARVIS writes them, never write/redefine them): res/values/kit_*.xml + res/drawable/kit_*.xml + $ui. Themes AppTheme/AppTheme.Dark come from the kit.
- Every Activity: $code. Theme/◐ button: UiKit.toggleDark(this). Messages: UiKit.snack(this, "Saved ✅") instead of Toast. List rows first shown: UiKit.enter(view, 30L * position). Changing numbers: UiKit.pop(view). Build rows in code with UiKit.row(ctx, emoji, title, subtitle, true) and empty states with UiKit.empty(ctx, emoji, title, text) if you like.
- Layouts use ONLY kit styles + colours: root style="@style/Kit.Screen"; main screen starts with a gradient header <LinearLayout style="@style/Kit.Header"> (Kit.HeaderTitle + Kit.HeaderSubtitle, a <Button style="@style/Kit.HeaderAction" android:text="🌙"/> for dark mode; stats/ProgressBar style Kit.HeaderProgress inside); inner screens start with <LinearLayout style="@style/Kit.TopBar"> (Button Kit.HeaderAction "←" that finish()es + TextView Kit.TopBarTitle).
  Content in cards: <LinearLayout style="@style/Kit.Card"> (or Kit.Card.Clickable) with 16dp side margins; a card may overlap the header by android:layout_marginTop="-24dp" + android:elevation="6dp".
  Lists: <ListView style="@style/Kit.List" android:paddingLeft="16dp" android:paddingRight="16dp"/>; row layout root style="@style/Kit.ListRow" with <TextView style="@style/Kit.Avatar" android:text="📝"/>, Kit.Subtitle title, Kit.Caption subtitle, <ImageView style="@style/Kit.Chevron"/>.
  Empty state: <TextView style="@style/Kit.EmptyEmoji" android:text="🌱"/> + Kit.EmptyTitle + Kit.EmptyText. FAB: <TextView style="@style/Kit.Fab" android:text="＋" android:layout_gravity="bottom|end"/> inside a FrameLayout.
  Buttons: plain <Button> is already a gradient pill (main action); Kit.Button.Soft / Kit.Button.Outline (secondary), Kit.Button.Text, Kit.Button.Danger, Kit.Button.Icon (round emoji), Kit.Key (keypads). Inputs: <TextView style="@style/Kit.InputLabel"/> above a plain <EditText/> (already rounded). Text: Kit.Display (big numbers), Kit.Title, Kit.Subtitle, Kit.Body, Kit.Caption, Kit.Section; chips Kit.Chip; progress Kit.Progress.
  Colours: ?attr/kitBg kitSurface kitSurface2 kitOnSurface kitMuted kitOutline kitPrimary kitPrimarySoft, @color/kit_grad_start kit_grad_end kit_success kit_danger. NO hex colours, NO android:background on Buttons, NO ?android:attr/colorBackground. Spacing 8/16/24dp. Emoji as icons.
Example (res/layout/activity_main.xml):
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android" style="@style/Kit.Screen" android:layout_width="match_parent" android:layout_height="match_parent" android:orientation="vertical">
    <LinearLayout style="@style/Kit.Header" android:layout_width="match_parent" android:layout_height="wrap_content" android:paddingBottom="44dp">
        <LinearLayout android:layout_width="match_parent" android:layout_height="wrap_content" android:gravity="center_vertical" android:orientation="horizontal">
            <TextView style="@style/Kit.HeaderTitle" android:layout_width="0dp" android:layout_weight="1" android:layout_height="wrap_content" android:text="@string/app_name"/>
            <Button android:id="@+id/theme" style="@style/Kit.HeaderAction" android:text="🌙"/>
        </LinearLayout>
        <TextView android:id="@+id/stats" style="@style/Kit.HeaderSubtitle" android:layout_width="wrap_content" android:layout_height="wrap_content"/>
    </LinearLayout>
    <LinearLayout style="@style/Kit.Card" android:layout_width="match_parent" android:layout_height="wrap_content" android:layout_marginLeft="16dp" android:layout_marginRight="16dp" android:layout_marginTop="-28dp" android:elevation="6dp" android:orientation="horizontal" android:gravity="center_vertical" android:padding="10dp">
        <EditText android:id="@+id/input" android:layout_width="0dp" android:layout_weight="1" android:layout_height="wrap_content" android:hint="Kya likhna hai?"/>
        <Button android:id="@+id/add" android:layout_width="wrap_content" android:layout_height="wrap_content" android:layout_marginLeft="10dp" android:text="＋ Add"/>
    </LinearLayout>
    <ListView android:id="@+id/list" style="@style/Kit.List" android:layout_width="match_parent" android:layout_height="0dp" android:layout_weight="1" android:paddingLeft="16dp" android:paddingRight="16dp" android:paddingTop="12dp"/>
</LinearLayout>
""".trim()
        }
    }
}


/** v1.44 UI quality check: static rules → issues (warnings) that trigger one restyle round in the generation pipeline. */
object UiLint {
    data class Finding(val file: String, val rule: String, val msg: String, val error: Boolean = false)

    private val HEX = Regex("""android:(?:textColor|background|backgroundTint|tint|textColorHint)="#[0-9A-Fa-f]{3,8}"""")
    private val COMPOSE_KIT = Regex("""\b(GradientHeader|KitTopBar|AppCard|FeatureCard|ListRow|PrimaryButton|SoftButton|OutlineButton|KitTextField|EmptyState|StatChip|KitFab|KitBottomBar)\s*\(""")
    private val COMPOSE_REDEF = Regex("""(?m)^\s*(?:private\s+|internal\s+)?(?:fun\s+(?:KitTheme|GradientHeader|HeaderAction|KitTopBar|AppCard|FeatureCard|ListRow|PrimaryButton|SoftButton|OutlineButton|KitTextField|EmptyState|StatChip|SectionTitle|KitFab|KitBottomBar|AnimatedItem|kitDark)\s*\(|object\s+Kit\b|val\s+(?:KitTypography|KitShapes|KitContentPadding)\b)""")

    fun check(files: Map<String, String>, stack: AppStack): List<Finding> {
        val out = mutableListOf<Finding>()
        if (stack == AppStack.COMPOSE) {
            val code = files.filter { (k, _) -> k.endsWith(".kt") && !DesignKit.isKitPath(k) }
            var usesKit = false; var usesTheme = false
            for ((k, v) in code) {
                val n = k.substringAfterLast('/')
                if (COMPOSE_REDEF.containsMatchIn(v)) out += Finding(n, "kit_redefined", "$n redefines a Design Kit name (KitTheme/AppCard/ListRow/…) — delete it, EdithKit.kt already has it", error = true)
                if (COMPOSE_KIT.containsMatchIn(v)) usesKit = true
                if (v.contains("KitTheme(") || v.contains("KitTheme {")) usesTheme = true
                if (Regex("""\bMaterialTheme\s*\(\s*colorScheme""").containsMatchIn(v)) out += Finding(n, "raw_theme", "$n: use KitTheme(dark) { } instead of MaterialTheme(colorScheme = …)")
                val lits = Regex("""Color\(0x[0-9A-Fa-f]{8}\)""").findAll(v).count()
                if (lits > 1) out += Finding(n, "hex_colors", "$n: $lits hard-coded Color(0x…) — use MaterialTheme.colorScheme.* / Kit.*")
                if (Regex("""\b(?:CenterAligned|Medium|Large)?TopAppBar\s*\(""").containsMatchIn(v)) out += Finding(n, "plain_topbar", "$n: replace TopAppBar with GradientHeader (main) / KitTopBar (inner screens)")
            }
            if (code.isNotEmpty() && !usesTheme) out += Finding("MainActivity.kt", "no_kit_theme", "wrap setContent in KitTheme(dark = …) { }")
            if (code.isNotEmpty() && !usesKit) out += Finding("MainActivity.kt", "no_kit_components", "screens use no kit components — use GradientHeader, AppCard, ListRow, PrimaryButton, KitTextField, EmptyState")
            return out
        }
        val layouts = files.filter { (k, _) -> k.contains("/res/layout") && k.endsWith(".xml") }
        var header = false
        for ((k, v) in layouts) {
            val n = k.substringAfterLast('/')
            if (v.contains("Kit.Header") || v.contains("Kit.TopBar") || v.contains("kit_header_bg") || v.contains("kit_topbar_bg")) header = true
            val root = Regex("""<([A-Za-z.]+)\b([^>]*)>""").findAll(v).firstOrNull { !it.groupValues[1].startsWith("?") && it.groupValues[1] != "merge" }
            val isRow = n.startsWith("item_") || n.startsWith("row_") || n.contains("_item") || n.contains("_row") || n.contains("cell")
            if (root != null && !isRow && !root.groupValues[2].contains("style=") && !root.groupValues[2].contains("android:background"))
                out += Finding(n, "bare_root", "$n: root has no background — style=\"@style/Kit.Screen\"")
            val hex = HEX.findAll(v).count()
            if (hex > 0) out += Finding(n, "hex_colors", "$n: $hex hard-coded hex colours — use ?attr/kitX / @color/kit_* (dark mode breaks otherwise)")
            if (v.contains("?android:attr/colorBackground")) out += Finding(n, "old_bg", "$n: ?android:attr/colorBackground → style=\"@style/Kit.Screen\" / ?attr/kitBg")
            val btnBg = Regex("""<Button\b[^>]*android:(?:background|backgroundTint)="(?!@drawable/kit_)[^"]*"""").findAll(v).count()
            if (btnBg > 0) out += Finding(n, "button_bg", "$n: $btnBg Button(s) override the kit pill background — remove android:background/backgroundTint or use a Kit.Button.* style")
            Regex("""<ListView\b[^>]*>""").findAll(v).forEach { if (!it.value.contains("Kit.List")) out += Finding(n, "plain_list", "$n: ListView without style=\"@style/Kit.List\" (cards need gaps, no dividers)") }
            if (!isRow && !v.contains("Kit.Card") && !v.contains("kit_card") && !v.contains("Kit.ListRow") && Regex("""<(?:TextView|EditText|Button)\b""").findAll(v).count() >= 4)
                out += Finding(n, "no_cards", "$n: content not grouped in cards — wrap groups in style=\"@style/Kit.Card\"")
        }
        if (layouts.isNotEmpty() && !header) out += Finding("activity_main.xml", "no_header", "no gradient header/top bar — start the main screen with style=\"@style/Kit.Header\" (inner screens Kit.TopBar)")
        val code = files.filter { (k, _) -> (k.endsWith(".java") || k.endsWith(".kt")) && !DesignKit.isKitPath(k) }
        for ((k, v) in code) {
            val n = k.substringAfterLast('/')
            if (v.contains("setContentView(") && !v.contains("UiKit.theme(")) out += Finding(n, "no_kit_theme", "$n: call UiKit.theme(this) before super.onCreate (dark mode + kit theme)")
            if (v.contains("setContentView(") && !v.contains("UiKit.polish(")) out += Finding(n, "no_polish", "$n: call UiKit.polish(this) after setContentView (press + enter animations)")
            if (Regex("""Color\.(?:parseColor|rgb|argb)\(""").findAll(v).count() > 2) out += Finding(n, "code_colors", "$n: colours hard-coded in code — use kit colours/styles")
        }
        return out
    }

    /** 0–100: 100 = uses the kit everywhere. */
    fun score(fs: List<Finding>): Int = (100 - fs.map { f -> if (f.error) 25 else if (f.rule in setOf("no_header", "bare_root", "no_kit_theme", "no_kit_components")) 15 else 8 }.sum()).coerceIn(0, 100)

    /** Design findings appended to the review call (no extra AI call). Empty when the UI is already fine. */
    fun reviewAddon(fs: List<Finding>, stack: AppStack): String = if (fs.isEmpty() || score(fs) >= 85) "" else buildString {
        append("\n\nALSO — DESIGN (Friday's UI check, score ").append(score(fs)).append("/100): restyle with the Friday Design Kit while you are at it (keep every id, class, behaviour):\n")
        fs.take(10).forEach { append("- ").append(it.msg).append('\n') }
        append(DesignKit.promptRules(stack).lines().take(14).joinToString("\n")).append('\n')
    }

    fun restylePrompt(fs: List<Finding>, stack: AppStack): String = buildString {
        append("Friday's UI check: the app works but looks too basic / does not use the Friday Design Kit. Restyle ONLY the UI (keep every id, class, behaviour, saved data key):\n")
        fs.take(14).forEach { append("- ").append(it.msg).append('\n') }
        append("Send the changed files (complete files or patches) in the same format. Follow the Friday DESIGN KIT rules exactly.\n")
        append(DesignKit.promptRules(stack).substringBefore("\nExample"))
    }
}


/** v1.44 deterministic restyle ("✨ UI sudhaaro" without AI, and the last pass after AI generation): moves any layout/code onto the kit. */
object UiFix {
    data class Result(val files: Map<String, String>, val notes: List<String>)

    private fun lumOf(hex: String): Double { val h = hex.removePrefix("#"); val s = if (h.length == 3) h.map { "$it$it" }.joinToString("") else h.takeLast(6); return DesignKit.lum("#$s") }
    private fun satOf(hex: String): Double { val h = hex.removePrefix("#"); val s = if (h.length == 3) h.map { "$it$it" }.joinToString("") else h.takeLast(6)
        val r = s.substring(0, 2).toInt(16); val g = s.substring(2, 4).toInt(16); val b = s.substring(4, 6).toInt(16); val mx = maxOf(r, g, b); val mn = minOf(r, g, b); return if (mx == 0) 0.0 else (mx - mn).toDouble() / mx }

    private fun attr(tag: String, name: String): String? = Regex("""android:$name="([^"]*)"""").find(tag)?.groupValues?.get(1)
    private fun dropAttr(tag: String, name: String): String = tag.replace(Regex("""\s*android:$name="[^"]*""""), "")
    private fun addAttr(tag: String, a: String): String = Regex("""^<([A-Za-z.]+)""").replace(tag) { "<${it.groupValues[1]}\n        $a" }

    fun layout(name: String, xml0: String, launcher: Boolean, notes: MutableList<String>): String {
        var xml = xml0
        val before = xml
        xml = xml.replace("?android:attr/textColorPrimary", "?attr/kitOnSurface").replace("?android:attr/textColorSecondary", "?attr/kitMuted")
        // every element start tag
        var firstElement = true
        val isRow = name.startsWith("item_") || name.startsWith("row_") || name.contains("_item") || name.contains("_row") || name.contains("cell")
        xml = Regex("""<([A-Za-z][A-Za-z0-9._]*)\b[^<>]*?/?>""").replace(xml) { m ->
            var t = m.value; val tagName = m.groupValues[1]
            if (tagName == "merge" || tagName == "include" || tagName == "requestFocus") { firstElement = false; return@replace t }
            val isRoot = firstElement; firstElement = false
            val hasStyle = t.contains("style=")
            if (tagName == "Button" || tagName.endsWith(".Button")) {
                val bg = attr(t, "background")
                if (bg != null && !bg.startsWith("@drawable/kit_")) {
                    t = dropAttr(t, "background"); t = dropAttr(t, "textColor")
                    if (bg == "@android:color/transparent" || bg == "@null" || bg.startsWith("?android:attr/selectableItemBackground")) { if (!hasStyle) t = addAttr(t, "style=\"@style/Kit.Button.Text\"") }
                }
                if (attr(t, "backgroundTint") != null) { t = dropAttr(t, "backgroundTint"); t = dropAttr(t, "textColor") }
                if (t.contains("style=\"?android:attr/borderlessButtonStyle\"")) t = t.replace("style=\"?android:attr/borderlessButtonStyle\"", "style=\"@style/Kit.Button.Text\"")
                val tc = attr(t, "textColor"); if (tc != null && (tc.startsWith("#") || tc == "@color/forge_on_accent")) t = dropAttr(t, "textColor")
            } else {
                val bg = attr(t, "background")
                if (isRoot && !isRow) {
                    if (bg == null || bg == "?android:attr/colorBackground" || bg == "?android:colorBackground" || (bg.startsWith("#") && lumOf(bg) > 0.85) || bg == "@android:color/white" || bg == "@android:color/black" || (bg.startsWith("#") && lumOf(bg) < 0.12)) {
                        t = dropAttr(t, "background"); if (!hasStyle) t = addAttr(t, "style=\"@style/Kit.Screen\"")
                    }
                } else if (bg != null && (bg.startsWith("#") || bg == "@color/forge_accent" || bg == "?android:attr/colorBackground" || bg == "@android:color/white")) {
                    val strong = bg == "@color/forge_accent" || (bg.startsWith("#") && satOf(bg) > 0.35 && lumOf(bg) < 0.8)
                    val repl = when {
                        bg == "?android:attr/colorBackground" -> "?attr/kitBg"
                        strong && (tagName.endsWith("Layout")) -> "@drawable/kit_topbar_bg"
                        strong -> "@drawable/kit_chip"
                        tagName.endsWith("Layout") && lumOf(bg) > 0.6 -> "@drawable/kit_card"
                        lumOf(bg) > 0.6 -> "?attr/kitSurface"
                        else -> "?attr/kitSurface2"
                    }
                    t = t.replace("android:background=\"$bg\"", "android:background=\"$repl\"")
                    if (repl == "@drawable/kit_card" && attr(t, "padding") == null && attr(t, "paddingLeft") == null) t = addAttr(t, "android:padding=\"16dp\"")
                }
                val tc = attr(t, "textColor")
                if (tc != null && tc.startsWith("#")) {
                    val l = lumOf(tc); val repl = when { l > 0.92 -> if (t.contains("kit_topbar_bg") || t.contains("kit_header")) tc else "?attr/kitOnSurface"; satOf(tc) > 0.35 -> "?attr/kitPrimary"; l > 0.35 -> "?attr/kitMuted"; else -> "?attr/kitOnSurface" }
                    t = t.replace("android:textColor=\"$tc\"", "android:textColor=\"$repl\"")
                }
                if (tagName == "ListView" && !hasStyle) { t = addAttr(t, "style=\"@style/Kit.List\""); t = dropAttr(t, "divider"); t = dropAttr(t, "dividerHeight")
                    if (attr(t, "paddingLeft") == null && attr(t, "padding") == null) t = addAttr(t, "android:paddingLeft=\"16dp\"\n        android:paddingRight=\"16dp\"") }
                if (tagName == "EditText") { val eb = attr(t, "background"); if (eb != null && !eb.startsWith("@drawable/kit_") && eb != "@null") t = dropAttr(t, "background") }
                if (isRoot && isRow && !hasStyle && attr(t, "background") == null && tagName.endsWith("Layout") && t.contains("horizontal")) t = addAttr(t, "style=\"@style/Kit.ListRow\"")
            }
            t
        }
        // gradient header for a launcher screen without one: the first big title TextView becomes Kit.HeaderTitle inside Kit.Header
        if (launcher && !xml.contains("Kit.Header") && !xml.contains("Kit.TopBar") && !xml.contains("kit_topbar_bg") && !xml.contains("kit_header_bg")) {
            val root = Regex("""<([A-Za-z][A-Za-z0-9._]*)\b[^<>]*?>""").find(xml)
            if (root != null && root.groupValues[1] == "LinearLayout" && !root.value.contains("horizontal")) {
                val pad = attr(root.value, "padding")?.removeSuffix("dp")?.toIntOrNull() ?: 0
                val title = Regex("""<TextView\b[^<>]*?/>""").findAll(xml).firstOrNull { tv ->
                    val size = attr(tv.value, "textSize")?.removeSuffix("sp")?.toFloatOrNull() ?: 0f
                    size >= 20f || tv.value.contains("@string/app_name")
                }
                if (title != null) {
                    var tv = title.value
                    for (a in listOf("textColor", "textSize", "textStyle", "fontFamily", "gravity")) tv = dropAttr(tv, a)
                    tv = tv.replace(Regex("""\s*style="[^"]*""""), "")
                    tv = addAttr(tv, "style=\"@style/Kit.HeaderTitle\"")
                    val m = if (pad > 0) "\n        android:layout_marginLeft=\"-${pad}dp\"\n        android:layout_marginRight=\"-${pad}dp\"\n        android:layout_marginTop=\"-${pad}dp\"\n        android:layout_marginBottom=\"16dp\"" else ""
                    val header = "<LinearLayout\n        style=\"@style/Kit.Header\"\n        android:layout_width=\"match_parent\"\n        android:layout_height=\"wrap_content\"$m>\n\n        $tv\n    </LinearLayout>"
                    xml = xml.substring(0, title.range.first) + header + xml.substring(title.range.last + 1)
                    notes += "$name: gradient header added"
                }
            }
        }
        if (xml != before) notes += "$name: kit styles/colours"
        return xml
    }

    fun code(name: String, src0: String, kotlin: Boolean, notes: MutableList<String>): String {
        var src = src0
        if (!src.contains("setContentView(")) return src
        val semi = if (kotlin) "" else ";"
        src = src.replace(Regex("""setTheme\([^\n;]*AppTheme[^\n;]*\)[ \t]*;?"""), "UiKit.theme(this)$semi")
        if (!src.contains("UiKit.theme(")) Regex("""(?m)^([ \t]*)super\.onCreate\(""").find(src)?.let { m ->
            src = src.substring(0, m.range.first) + m.groupValues[1] + "UiKit.theme(this)" + semi + "\n" + m.groupValues[1] + "super.onCreate(" + src.substring(m.range.last + 1) }
        if (!src.contains("UiKit.polish(")) src = src.replace(Regex("""(?m)^(\s*)(setContentView\([^\n]*\)\s*;?)[ \t]*$""")) { "${it.groupValues[1]}${it.groupValues[2]}\n${it.groupValues[1]}UiKit.polish(this)$semi" }
        if (src != src0) notes += "$name: UiKit.theme + polish"
        return src
    }

    fun compose(name: String, src0: String, notes: MutableList<String>): String {
        var src = src0
        src = src.replace(Regex("""MaterialTheme\(\s*colorScheme\s*=\s*if\s*\(\s*([A-Za-z_][A-Za-z0-9_.]*)\s*\)\s*darkColorScheme\([^()]*\)\s*else\s*lightColorScheme\([^()]*\)\s*\)""")) { "KitTheme(dark = ${it.groupValues[1]})" }
        src = src.replace(Regex("""MaterialTheme\(\s*colorScheme\s*=\s*[A-Za-z_][A-Za-z0-9_]*\s*\)"""), "KitTheme()")
        // plain `MaterialTheme { … }` wrapper (the most common free-model output) → the kit theme (dark follows the phone)
        src = src.replace(Regex("""(?<![.\w])MaterialTheme\s*\{"""), "KitTheme {")
        if (src != src0) notes += "$name: KitTheme"
        return src
    }

    /** Restyles every layout and screen of a project onto the kit (files = full project paths). */
    fun apply(files: Map<String, String>, stack: AppStack): Result {
        val notes = mutableListOf<String>(); val out = LinkedHashMap(files)
        val launcherLayout = files.entries.firstOrNull { it.key.endsWith("/MainActivity.java") || it.key.endsWith("/MainActivity.kt") }?.value
            ?.let { Regex("""R\.layout\.([a-z0-9_]+)""").find(it)?.groupValues?.get(1) }
        for ((k, v) in files) {
            if (DesignKit.isKitPath(k)) continue
            val n = k.substringAfterLast('/')
            out[k] = when {
                stack != AppStack.COMPOSE && k.contains("/res/layout") && k.endsWith(".xml") -> layout(n, v, n.removeSuffix(".xml") == (launcherLayout ?: "activity_main"), notes)
                stack == AppStack.COMPOSE && k.endsWith(".kt") -> compose(n, v, notes)
                k.endsWith(".java") -> code(n, v, false, notes)
                k.endsWith(".kt") -> code(n, v, true, notes)
                else -> v
            }
        }
        return Result(out, notes.distinct())
    }
}


/** v1.44 "✨ UI sudhaaro" for an existing EDITH project. */
object UiUpgrade {
    data class Out(val files: Map<String, String>, val how: String, val notes: List<String>)

    /** Untouched ready app / mixer app (no edits after creation) → the new kit version of the same app (same name, package, colour).
     *  Anything he changed → his own files restyled deterministically (kit theme + styles + header), so nothing of his is lost. */
    fun plan(p: Forge.Project, fresh: Map<String, String>?, kit: DesignKit.Choice = DesignKit.current): Out {
        val untouched = p.versions.isEmpty() && p.asks.size <= 1
        val base0 = if (fresh != null && untouched) fresh else p.files
        val base = base0.filterKeys { !DesignKit.isKitPath(it) }   // the kit is re-written with today's palette / style
        val fx = UiFix.apply(base, p.stack)
        val files = Forge.normalize(fx.files, p.pkg, p.name, p.accent, p.perms, p.stack).let { n ->
            // normalize keeps the project's old kit choice when it had one — take the picked one
            if (DesignKit.choiceIn(n) == kit) n else LinkedHashMap(n).apply { putAll(Forge.scaffold(p.name, p.pkg, p.accent, p.stack, kit).filterKeys { DesignKit.isKitPath(it) }) }
        }
        val how = if (fresh != null && untouched) "fresh" else "restyle"
        return Out(files, how, (if (how == "fresh") listOf("ready app ka naya premium design") else emptyList()) + fx.notes)
    }

    fun summary(o: Out, before: Int, after: Int, kit: DesignKit.Choice): String =
        "✨ UI sudhaar diya (" + DesignKit.label(kit) + "): " + (if (o.how == "fresh") "naya premium design" else "${o.notes.size} jagah kit styles, header, cards") +
            " · design score $before → $after. ↩ Undo se purana wapas."
}


/** Android side of ✨ UI sudhaaro: rebuilds a ready / mixer app from today's assets with the project's name, package and colour. */
object UiUpgradeAndroid {
    fun fresh(ctx: android.content.Context, p: Forge.Project): Map<String, String>? {
        val t = p.template ?: return null
        if (t.startsWith("mixer:")) {
            val ids = t.removePrefix("mixer:").split(',').filter { it.isNotBlank() }.toSet()
            val all = MixerAssets.blocks(ctx)
            return Mixer.project(Mixer.Choice(p.name, p.stack, p.accent, ids), all, { MixerAssets.read(ctx, it) }, p.id, p.pkg, 0L).files
        }
        val tp = ForgeStore.templatesFor(ctx, p.stack).firstOrNull { it.id == t } ?: (ForgeStore.templates(ctx) + ForgeStore.stackTemplates(ctx)).firstOrNull { it.id == t } ?: return null
        return Forge.render(tp, p.name, p.pkg, p.accent)
    }
}
