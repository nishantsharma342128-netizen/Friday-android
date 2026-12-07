package com.nishant.jarvis

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/** v1.43 app side: assets + the two screens (🧩 App Mixer, 📚 Code Library). Logic lives in V143Mixer.kt (pure). */
object MixerAssets {
    @Volatile private var blocksCache: List<Mixer.Block>? = null
    @Volatile private var snipCache: List<CodeLib.Snippet>? = null
    fun read(ctx: Context, path: String): String? = try { ctx.assets.open(path).use { it.readBytes().toString(Charsets.UTF_8) } } catch (_: Exception) { null }
    fun blocks(ctx: Context): List<Mixer.Block> = blocksCache ?: Mixer.blocks(read(ctx, "mixer/blocks.json") ?: "[]").also { blocksCache = it }
    fun snippets(ctx: Context): List<CodeLib.Snippet> = snipCache ?: CodeLib.parse(read(ctx, "snippets/index.json") ?: "[]").also { snipCache = it }
    fun code(ctx: Context, s: CodeLib.Snippet): String = read(ctx, "snippets/" + s.file) ?: ""

    /** Builds, saves and (if allowed) hands the mixed app to CodeAssist. Returns the chat line. */
    fun make(ctx: Context, c: Mixer.Choice, deliver: Boolean = true): Pair<Forge.Project, String> {
        val all = blocks(ctx)
        val pkg = Forge.pkgFor(Forge.folderName(c.name) + if (c.stack == AppStack.JAVA_XML) "" else c.stack.badge, ForgeStore.list(ctx).map { it.pkg })
        val now = System.currentTimeMillis()
        val p = Mixer.project(c, all, { read(ctx, it) }, ForgeStore.newId(), pkg, now)
        ForgeStore.save(ctx, p)
        val r = Mixer.compose(c, all) { read(ctx, it) }
        var msg = Mixer.summary(r, p.files.size)
        if (c.stack == AppStack.COMPOSE) msg += " 🌐 Compose: CodeAssist mein pehla Run net ON rakh ke."
        if (deliver && !AppMixerActivity.noDeliver) {
            val (_, m) = ForgeCa.deliver(ctx, p, open = ForgeStore.autoOpen)
            ForgeStore.save(ctx, p.copy(sentAt = System.currentTimeMillis()))
            msg += "\n" + m
        }
        ForgeStore.addChat(ctx, "Friday", msg)
        return p to msg
    }

    /** Voice / text: "bina AI ke notes aur timer wala app banao" → the mixer screen with those blocks ticked, built at once when blocks were named. */
    fun intentFor(ctx: Context, text: String): Intent = Intent(ctx, AppMixerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        .putExtra(AppMixerActivity.EXTRA_TEXT, text).putExtra(AppMixerActivity.EXTRA_AUTO, Mixer.parse(text, blocks(ctx)).any { id -> blocks(ctx).any { it.id == id && it.screen } })
}

class AppMixerActivity : Activity() {
    companion object {
        const val EXTRA_TEXT = "mixer_text"; const val EXTRA_AUTO = "mixer_auto"
        /** Tests: do not open CodeAssist. */
        @Volatile var noDeliver = false
    }

    private lateinit var body: LinearLayout
    private lateinit var footer: LinearLayout
    private var name = ""
    private var nameEdited = false
    private var stack = AppStack.JAVA_XML
    private var color = Mixer.COLORS[0]
    private val picked = LinkedHashSet<String>()
    private var result: String? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        AppCtx.ctx = applicationContext
        val (root, bd, ft) = UiKit.screen(this)
        body = bd; footer = ft
        setContentView(root)
        val choice = ForgeStore.stackChoice(this)
        stack = if (choice == Stacks.AUTO) AppStack.JAVA_XML else AppStack.of(choice)
        intent?.getStringExtra(EXTRA_TEXT)?.let { t ->
            picked.addAll(Mixer.parse(t, MixerAssets.blocks(this)))
            Stacks.spoken(t)?.let { s -> if (s != Stacks.AUTO) stack = AppStack.of(s) }
        }
        if (picked.isEmpty()) picked.addAll(listOf("notes", "timer", "settings"))
        name = Mixer.defaultName(picked, MixerAssets.blocks(this))
        render()
        if (intent?.getBooleanExtra(EXTRA_AUTO, false) == true) build()
    }

    private fun build() {
        val blocks = MixerAssets.blocks(this)
        if (picked.none { id -> blocks.any { it.id == id && it.screen } }) { Toast.makeText(this, "Kam se kam ek screen chuno", Toast.LENGTH_SHORT).show(); return }
        val nm = name.trim().ifBlank { Mixer.defaultName(picked, blocks) }
        result = try { MixerAssets.make(this, Mixer.Choice(nm, stack, color, picked.toSet())).second } catch (e: Exception) { "❌ Mixer: ${e.message}" }
        try { Assistant.say(result!!.substringBefore(" · ").take(200), log = false) } catch (_: Throwable) {}
        render()
    }

    fun render() {
        body.removeAllViews(); footer.removeAllViews()
        body.addView(UiKit.appBar(this, "🧩 App Mixer", { finish() }, UiKit.chip(this, "Bina AI · bina key", UiKit.ChipKind.OK)))
        body.addView(UiKit.helper(this, "Features tick karo → Friday tested blocks jod ke poora multi-screen app banata hai. Koi AI call nahi, koi key nahi, net nahi. Har block CodeAssist se build-check kiya hai."))
        result?.let { r -> val box = UiKit.box(this, ok = !r.startsWith("❌")); box.addView(UiKit.text(this, r, 14.5f, UiKit.TEXT).apply { tag = "mx_result" }); body.addView(box, UiKit.lp(this, 8)) }
        body.addView(UiKit.section(this, "1 · App ka naam"))
        val ed = UiKit.field(this, "App ka naam", name).apply { tag = "mx_name" }
        ed.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { name = s?.toString() ?: ""; nameEdited = true }
        })
        body.addView(ed)
        body.addView(UiKit.section(this, "2 · Language / UI"))
        body.addView(UiKit.chips(this, Mixer.STACKS.map { st ->
            UiKit.chip(this, st.emoji + " " + st.label, if (st == stack) UiKit.ChipKind.WARN else UiKit.ChipKind.NORMAL).apply { tag = "mx_stack_" + st.id; setOnClickListener { stack = st; render() } } }))
        if (stack == AppStack.COMPOSE) body.addView(UiKit.text(this, "🌐 Compose: CodeAssist mein pehli build pe internet chahiye (~30 MB ek baar).", 12.5f, UiKit.DIM))
        body.addView(UiKit.section(this, "3 · Theme color"))
        val sw = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (c in Mixer.COLORS) {
            val v = TextView(this).apply {
                text = if (c == color) "✓" else ""; gravity = Gravity.CENTER; setTextColor(0xFFFFFFFF.toInt()); textSize = 18f; tag = "mx_color_$c"
                background = UiKit.bg(this@AppMixerActivity, android.graphics.Color.parseColor(c), 22, if (c == color) 0xFFFFFFFF.toInt() else 0x33FFFFFF, if (c == color) 3f else 1f)
                setOnClickListener { color = c; render() }
            }
            sw.addView(v, LinearLayout.LayoutParams(UiKit.dp(this, 40), UiKit.dp(this, 40)).apply { marginEnd = UiKit.dp(this@AppMixerActivity, 8) })
        }
        body.addView(HorizontalScrollView(this).apply { addView(sw) })
        body.addView(UiKit.section(this, "4 · Features (${picked.size} chune)"))
        body.addView(UiKit.chips(this, Mixer.PRESETS.map { (label, ids) ->
            UiKit.chip(this, label).apply { setOnClickListener { picked.clear(); picked.addAll(ids); if (!nameEdited) name = Mixer.defaultName(picked, MixerAssets.blocks(this@AppMixerActivity)); render() } } } +
            listOf(UiKit.chip(this, "✅ Sab").apply { tag = "mx_all"; setOnClickListener { picked.clear(); MixerAssets.blocks(this@AppMixerActivity).forEach { picked.add(it.id) }; render() } },
                UiKit.chip(this, "🧹 Saaf").apply { setOnClickListener { picked.clear(); render() } })))
        for (blk in MixerAssets.blocks(this)) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, UiKit.dp(this@AppMixerActivity, 4), 0, UiKit.dp(this@AppMixerActivity, 4)) }
            val cb = CheckBox(this).apply { isChecked = blk.id in picked; tag = "mx_block_" + blk.id
                setOnCheckedChangeListener { _, on -> if (on) picked.add(blk.id) else picked.remove(blk.id); if (!nameEdited) name = Mixer.defaultName(picked, MixerAssets.blocks(this@AppMixerActivity)) } }
            row.addView(cb)
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            col.addView(UiKit.text(this, blk.emoji + "  " + blk.title + (if (blk.kind == "gate") "  (app khulte hi PIN)" else if (blk.kind == "nav") "  (navigation)" else ""), 15.5f, UiKit.TEXT, bold = true))
            col.addView(UiKit.text(this, blk.desc, 12.5f, UiKit.DIM))
            row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            row.setOnClickListener { cb.isChecked = !cb.isChecked }
            body.addView(row)
        }
        body.addView(UiKit.text(this, "Bol ke bhi: \"bina AI ke notes aur timer wala app banao\", \"bina key ke kotlin mein quiz aur calculator app\".", 12.5f, UiKit.DIM), UiKit.lp(this, 8))
        footer.addView(UiKit.primary(this, "🧩 App banao (bina AI)") { build() }.apply { tag = "mx_build" })
    }
}

class CodeLibraryActivity : Activity() {
    private lateinit var body: LinearLayout
    private lateinit var footer: LinearLayout
    private var query = ""
    private var lang: String? = null
    private var cat: String? = null
    private val open = HashSet<String>()
    private var list: LinearLayout? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        AppCtx.ctx = applicationContext
        val (root, bd, ft) = UiKit.screen(this)
        body = bd; footer = ft
        setContentView(root)
        intent?.getStringExtra("q")?.let { query = it }
        render()
    }

    fun setQuery(q: String) { query = q; render() }

    fun render() {
        body.removeAllViews(); footer.removeAllViews()
        val all = MixerAssets.snippets(this)
        body.addView(UiKit.appBar(this, "📚 Code Library", { finish() }, UiKit.chip(this, "${all.size} snippets · offline", UiKit.ChipKind.OK)))
        body.addView(UiKit.helper(this, "Ready code, bina AI. Search karo → 📋 Copy, ya ➕ apne Friday project mein daalo (package khud sahi hota hai)."))
        val ed = UiKit.field(this, "Search: shake, camera, json, timer, dialog…", query).apply { tag = "lib_search" }
        ed.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { query = s?.toString() ?: ""; renderList() }
        })
        body.addView(ed)
        body.addView(UiKit.chips(this, (listOf<String?>(null) + CodeLib.LANGS).map { l ->
            UiKit.chip(this, if (l == null) "Sab" else CodeLib.langLabel(l), if (l == lang) UiKit.ChipKind.WARN else UiKit.ChipKind.NORMAL).apply { tag = "lib_lang_" + (l ?: "all"); setOnClickListener { lang = l; render() } } }))
        body.addView(UiKit.chips(this, (listOf<String?>(null) + CodeLib.cats(all)).map { c ->
            UiKit.chip(this, c ?: "Saari categories", if (c == cat) UiKit.ChipKind.WARN else UiKit.ChipKind.NORMAL).apply { setOnClickListener { cat = c; render() } } }))
        val p = ForgeStore.current(this)
        body.addView(UiKit.text(this, if (p == null) "Project: koi nahi — pehle App Builder / Mixer se app banao, phir ➕ chalega." else "➕ jayega: ${p.name} (${p.stack.chip})", 12.5f, UiKit.DIM))
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(list)
        renderList()
    }

    private fun renderList() {
        val l = list ?: return
        l.removeAllViews()
        val res = CodeLib.search(MixerAssets.snippets(this), query, lang, cat)
        l.addView(UiKit.text(this, "${res.size} mile" + if (res.size > 40) " (pehle 40 dikh rahe, search aur likho)" else "", 12.5f, UiKit.DIM).apply { tag = "lib_count" })
        for (s in res.take(40)) l.addView(card(s), UiKit.lp(this, 8))
    }

    private fun card(s: CodeLib.Snippet): View {
        val box = UiKit.box(this)
        box.tag = "lib_card_" + s.id
        box.addView(UiKit.text(this, s.title, 16f, UiKit.TEXT, bold = true))
        box.addView(UiKit.text(this, CodeLib.langLabel(s.lang) + " · " + s.cat + " · " + s.file.substringAfterLast('/'), 12f, UiKit.ACCENT, bold = true))
        box.addView(UiKit.text(this, "💡 " + s.hi, 14f, UiKit.TEXT))
        if (s.use.isNotBlank()) box.addView(UiKit.text(this, "▶ " + s.use, 12.5f, UiKit.DIM))
        val code = MixerAssets.code(this, s)
        val shown = if (s.id in open) code else code.lines().filter { !it.startsWith("package ") && !it.startsWith("import ") }.dropWhile { it.isBlank() }.take(10).joinToString("\n") + "\n…"
        val tv = TextView(this).apply { text = shown; typeface = Typeface.MONOSPACE; textSize = 11.5f; setTextColor(0xFFE2E8F0.toInt()); setPadding(UiKit.dp(this@CodeLibraryActivity, 10), UiKit.dp(this@CodeLibraryActivity, 8), UiKit.dp(this@CodeLibraryActivity, 10), UiKit.dp(this@CodeLibraryActivity, 8)) }
        val hs = HorizontalScrollView(this).apply { addView(tv); background = UiKit.bg(this@CodeLibraryActivity, 0xFF0B1220.toInt(), 12, 0x33FFFFFF, 1f) }
        hs.setOnClickListener { if (!open.add(s.id)) open.remove(s.id); renderList() }
        tv.setOnClickListener { if (!open.add(s.id)) open.remove(s.id); renderList() }
        box.addView(hs, UiKit.lp(this, 6))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(UiKit.secondary(this, "📋 Copy") { copy(s, code) }.apply { tag = "lib_copy_" + s.id }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = UiKit.dp(this@CodeLibraryActivity, 6) })
        row.addView(UiKit.secondary(this, "➕ Project mein") { addToProject(s, code) }.apply { tag = "lib_add_" + s.id }, LinearLayout.LayoutParams(0, -2, 1f))
        box.addView(row, UiKit.lp(this, 6))
        return box
    }

    private fun copy(s: CodeLib.Snippet, code: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(s.title, code.replace("package __PKG__;", "package com.example.app;").replace("package __PKG__", "package com.example.app")))
        Toast.makeText(this, "📋 Copy ho gaya (package apna daal lena)", Toast.LENGTH_SHORT).show()
    }

    private fun addToProject(s: CodeLib.Snippet, code: String) {
        val p = ForgeStore.current(this)
        if (p == null) { Toast.makeText(this, "Pehle koi app banao (App Builder / Mixer)", Toast.LENGTH_LONG).show(); return }
        val (np, msg) = CodeLib.addTo(p, s, code, System.currentTimeMillis())
        if (np != null) { ForgeStore.save(this, np); ForgeStore.addChat(this, "Friday", msg + " — CodeAssist mein dobara bhejne ke liye \"CodeAssist mein bhejo\" bolo.") }
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        lastMessage = msg
    }

    var lastMessage: String? = null
}
