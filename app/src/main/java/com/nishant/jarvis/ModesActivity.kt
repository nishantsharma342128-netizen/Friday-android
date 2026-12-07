package com.nishant.jarvis

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

/**
 * v1.56 "🎛️ Modes" screen: big card per mode (icon, colour, what it does, ▶ On, active badge), ✏️ edit, ➕ Naya mode banao.
 * Editor: naam, icon, rang, AI, swabhaav, steps (add from a plain-Hinglish picker, ↑ ↓ reorder, ✕ remove, tap = options), Save,
 * "Default pe reset" (built-ins), Delete. One activity, three pages (list / edit / pick) so it stays simple ("massy na ho").
 */
class ModesActivity : Activity() {
    companion object {
        const val EXTRA_EDIT = "edit"      // mode id, or "new"
        const val EXTRA_PICK = "pick"      // tests / previews: open the step picker over the editor
    }
    private enum class Page { LIST, EDIT, PICK }
    private var page = Page.LIST
    private var draft: Modes.Mode? = null
    private var draftIsNew = false
    private lateinit var root: FrameLayout
    private lateinit var body: LinearLayout
    private lateinit var footer: LinearLayout
    private val store get() = ModesAndroid.store(this)
    private val listener: () -> Unit = { if (page == Page.LIST) render() }
    private fun dp(v: Int) = UiKit.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val (r, b, f) = UiKit.screen(this); root = r; body = b; footer = f
        setContentView(root); Perms.applyInsets(root)
        intent.getStringExtra(EXTRA_EDIT)?.let { id -> openEditor(if (id == "new") null else store.byId(id)) }
        if (intent.getBooleanExtra(EXTRA_PICK, false) && draft != null) page = Page.PICK
        render()
    }
    override fun onResume() { super.onResume(); ModesAndroid.on(listener); if (page == Page.LIST) render() }
    override fun onPause() { ModesAndroid.off(listener); super.onPause() }
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { when (page) { Page.PICK -> { page = Page.EDIT; render() }; Page.EDIT -> { page = Page.LIST; draft = null; render() }; else -> @Suppress("DEPRECATION") super.onBackPressed() } }

    private fun render() {
        body.removeAllViews(); footer.removeAllViews()
        when (page) { Page.LIST -> renderList(); Page.EDIT -> renderEdit(); Page.PICK -> renderPick() }
    }

    private fun tint(c: Int, a: Int) = (c and 0x00FFFFFF) or (a shl 24)

    // ------------------------------------------------------------------ list
    private fun renderList() {
        body.addView(UiKit.appBar(this, "🎛️ Modes", { finish() }))
        body.addView(UiKit.helper(this, "Ek tap = poora phone us mood mein. “Mode band karo” bolo to sab wapas pehle jaisa.").apply { setPadding(dp(2), 0, 0, dp(4)) })
        val active = store.active()
        if (active != null) body.addView(activeBanner(active))
        for (m in store.all()) body.addView(card(m, m.id == active?.id))
        val hidden = store.hiddenBuiltins()
        if (hidden.isNotEmpty()) body.addView(UiKit.ghost(this, "↺ Hataye hue wapas lao: " + hidden.joinToString(", ") { it.icon + " " + it.name }) {
            hidden.forEach { store.resetToDefault(it.id) }; ModesAndroid.changed(); render() })
        body.addView(UiKit.box(this).apply {
            addView(UiKit.label(this@ModesActivity, "🎙️ Bolke bhi"))
            addView(UiKit.helper(this@ModesActivity, "“coding mode on” · “Friday chill mode” · “work mode chalu karo”\n“mode band karo” · “kaunsa mode chal raha hai”\n“naya mode banao Gym: DND on, music chalao, brightness full”"))
        })
        footer.addView(UiKit.primary(this, "➕ Naya mode banao") { openEditor(null); render() }.apply { contentDescription = "Naya mode banao" })
    }

    private fun activeBanner(m: Modes.Mode): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(10), dp(10), dp(10)); layoutParams = UiKit.lp(this@ModesActivity, 8)
        background = UiKit.bg(this@ModesActivity, tint(m.color, 0x33), 18, m.color, 2f)
        addView(UiKit.text(this@ModesActivity, "● ${m.chip} chalu hai", 16f, UiKit.TEXT, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        addView(UiKit.secondary(this@ModesActivity, "✋ Band karo") { ModesAndroid.stop(this@ModesActivity); render() }.apply { layoutParams = LinearLayout.LayoutParams(-2, dp(52)) })
    }

    private fun card(m: Modes.Mode, on: Boolean): View {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(12), dp(14), dp(10)); minimumHeight = dp(140)
            background = UiKit.bg(this@ModesActivity, if (on) tint(m.color, 0x2A) else UiKit.SURFACE, 22, if (on) m.color else UiKit.STROKE, if (on) 2.5f else 1.5f)
            layoutParams = UiKit.lp(this@ModesActivity, 12); contentDescription = m.title
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(TextView(this).apply { text = m.icon; textSize = 30f; gravity = Gravity.CENTER; background = UiKit.bg(this@ModesActivity, tint(m.color, 0x40), 18, m.color, 1.5f) },
            LinearLayout.LayoutParams(dp(64), dp(64)).apply { marginEnd = dp(14) })
        val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(UiKit.text(this, m.title, 20f, UiKit.TEXT, black = true))
        if (on) head.addView(UiKit.text(this, "● CHALU", 12f, Color.BLACK, bold = true).apply { setPadding(dp(8), dp(2), dp(8), dp(2)); background = UiKit.bg(this@ModesActivity, m.color, 10) },
            LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        tx.addView(head)
        tx.addView(UiKit.text(this, m.summary(), 14f, UiKit.DIM).apply { maxLines = 2 })
        if (m.note.isNotBlank()) tx.addView(UiKit.text(this, "ℹ️ " + m.note, 12f, 0xFF7FA3A8.toInt()).apply { maxLines = 2 })
        top.addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
        c.addView(top)
        val btns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        val go = android.widget.Button(this).apply {
            text = if (on) "✋ Band karo" else "▶ On"; isAllCaps = false; textSize = 17f; typeface = android.graphics.Typeface.DEFAULT_BOLD; stateListAnimator = null
            setTextColor(if (on) UiKit.TEXT else Color.BLACK); background = UiKit.bg(this@ModesActivity, if (on) UiKit.SURFACE2 else m.color, 16, if (on) m.color else 0, if (on) 1.5f else 0f)
            minHeight = dp(54); minimumHeight = dp(54); contentDescription = (if (on) "Band karo " else "On ") + m.title
            setOnClickListener { if (on) { ModesAndroid.stop(this@ModesActivity); render() } else ModesAndroid.startFromUi(this@ModesActivity, m) { render() } }
        }
        btns.addView(go, LinearLayout.LayoutParams(0, dp(54), 1.4f).apply { marginEnd = dp(10) })
        btns.addView(UiKit.secondary(this, "✏️ Edit") { openEditor(m); render() }.apply { contentDescription = "Edit " + m.title; layoutParams = LinearLayout.LayoutParams(0, dp(54), 1f) })
        c.addView(btns)
        return c
    }

    // ------------------------------------------------------------------ editor
    private var nameField: EditText? = null
    private fun openEditor(m: Modes.Mode?) {
        draftIsNew = m == null
        draft = m ?: Modes.Mode("", "", "⚡", Modes.COLORS[6], Modes.KEEP, Modes.KEEP, emptyList())
        page = Page.EDIT
    }
    private fun keepName() { val f = nameField ?: return; draft = draft?.copy(name = f.text.toString().trim()) }

    private fun renderEdit() {
        val d = draft ?: return
        body.addView(UiKit.appBar(this, if (draftIsNew) "➕ Naya mode" else "✏️ ${d.title} badlo", { page = Page.LIST; draft = null; render() }))
        body.addView(UiKit.section(this, "Naam"))
        nameField = UiKit.field(this, "Jaise: Gym, Padhai, Drive", d.name).also { body.addView(it) }
        body.addView(UiKit.section(this, "Icon"))
        body.addView(UiKit.chips(this, Modes.ICONS.map { ic -> TextView(this).apply {
            text = ic; textSize = 24f; gravity = Gravity.CENTER; minWidth = dp(52); minHeight = dp(52)
            background = UiKit.bg(this@ModesActivity, if (ic == d.icon) tint(d.color, 0x55) else UiKit.SURFACE, 14, if (ic == d.icon) d.color else UiKit.STROKE, if (ic == d.icon) 2.5f else 1f)
            contentDescription = "Icon $ic"; setOnClickListener { keepName(); draft = draft?.copy(icon = ic); render() } } }))
        body.addView(UiKit.section(this, "Rang"))
        body.addView(UiKit.chips(this, Modes.COLORS.map { col -> View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(col); if (col == d.color) setStroke(dp(4), Color.WHITE) }
            minimumWidth = dp(48); minimumHeight = dp(48); layoutParams = android.view.ViewGroup.LayoutParams(dp(48), dp(48)); contentDescription = "Rang"
            setOnClickListener { keepName(); draft = draft?.copy(color = col); render() } } }))
        body.addView(UiKit.section(this, "Kaunsa AI"))
        body.addView(UiKit.chips(this, listOf(Modes.KEEP to "Jaisa hai", Persona.JARVIS to "Friday").map { (id, lb) ->
            pill(lb, d.persona == id, d.color) { keepName(); draft = draft?.copy(persona = id); render() } }))
        body.addView(UiKit.section(this, "Swabhaav"))
        body.addView(UiKit.chips(this, (listOf(Modes.KEEP to "Jaisa hai") + CharacterStore.TONES.map { it.id to "${it.emoji} ${it.label}" }).map { (id, lb) ->
            pill(lb, d.nature == id, d.color) { keepName(); draft = draft?.copy(nature = id); render() } }))
        body.addView(UiKit.section(this, "Steps (upar se neeche, isi order mein chalenge)"))
        if (d.steps.isEmpty()) body.addView(UiKit.helper(this, "Abhi koi step nahi — neeche “➕ Step jodo” dabao."))
        d.steps.forEachIndexed { i, s -> body.addView(stepRow(i, s, d.steps.size)) }
        body.addView(UiKit.secondary(this, "➕ Step jodo") { keepName(); page = Page.PICK; render() }.apply { contentDescription = "Step jodo" })
        if (d.id == "game") body.addView(UiKit.helper(this, "ℹ️ " + Modes.GAME_NOTE))
        if (d.builtin) body.addView(UiKit.ghost(this, "↺ Default pe reset") { store.resetToDefault(d.id)?.let { draft = it }; ModesAndroid.changed(); toast("Default pe aa gaya"); render() })
        if (!draftIsNew) body.addView(UiKit.ghost(this, if (d.builtin) "🗑️ Is mode ko hatao" else "🗑️ Delete") {
            if (store.delete(d.id)) { ModesAndroid.changed(); toast("${d.title} hata diya"); page = Page.LIST; draft = null; render() } else toast("Chalu mode delete nahi hota — pehle band karo") })
        footer.addView(UiKit.primary(this, "💾 Save") { save() }.apply { contentDescription = "Save" })
    }

    private fun pill(label: String, on: Boolean, color: Int, click: () -> Unit) = TextView(this).apply {
        text = label; textSize = 15f; setTextColor(if (on) Color.BLACK else UiKit.TEXT); typeface = android.graphics.Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        setPadding(dp(14), 0, dp(14), 0); minHeight = dp(48); background = UiKit.bg(this@ModesActivity, if (on) color else UiKit.SURFACE2, 22, if (on) color else UiKit.STROKE2, 1f)
        contentDescription = label; setOnClickListener { click() }
    }

    private fun stepRow(i: Int, s: Modes.Step, n: Int): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(60); setPadding(dp(4), dp(4), dp(4), dp(4))
            background = UiKit.bg(this@ModesActivity, UiKit.SURFACE, 16, UiKit.STROKE, 1f); layoutParams = UiKit.lp(this@ModesActivity, 8)
        }
        row.addView(CheckBox(this).apply { isChecked = s.on; contentDescription = "Step ${i + 1} on/off"
            setOnCheckedChangeListener { _, b -> keepName(); setStep(i, s.copy(on = b)) } })
        row.addView(LinearLayout(this).apply { orientation = LinearLayout.VERTICAL
            addView(UiKit.text(this@ModesActivity, "${i + 1}. " + s.line(), 15f, if (s.on) UiKit.TEXT else UiKit.DIM, bold = true))
            if (s.kind.arg != Modes.Arg.NONE) addView(UiKit.text(this@ModesActivity, "tap karke badlo", 12f, UiKit.DIM))
            isClickable = true; setOnClickListener { keepName(); editArg(s) { setStep(i, it); render() } } }, LinearLayout.LayoutParams(0, -2, 1f))
        fun mini(t: String, desc: String, en: Boolean, f: () -> Unit) = TextView(this).apply { text = t; textSize = 18f; gravity = Gravity.CENTER; setTextColor(UiKit.TEXT); contentDescription = desc
            alpha = if (en) 1f else 0.3f; isEnabled = en; setOnClickListener { keepName(); f(); render() } }
        row.addView(mini("↑", "Upar", i > 0) { move(i, -1) }, LinearLayout.LayoutParams(dp(44), dp(52)))
        row.addView(mini("↓", "Neeche", i < n - 1) { move(i, 1) }, LinearLayout.LayoutParams(dp(44), dp(52)))
        row.addView(mini("✕", "Hatao", true) { draft = draft?.let { it.copy(steps = it.steps.filterIndexed { j, _ -> j != i }) } }, LinearLayout.LayoutParams(dp(44), dp(52)))
        return row
    }
    private fun setStep(i: Int, s: Modes.Step) { draft = draft?.let { d -> d.copy(steps = d.steps.mapIndexed { j, x -> if (j == i) s else x }) } }
    private fun move(i: Int, by: Int) { draft = draft?.let { d -> val l = d.steps.toMutableList(); val j = i + by; if (j in l.indices) { val t = l[i]; l[i] = l[j]; l[j] = t }; d.copy(steps = l) } }

    /** Step options: % slider, choice list, text, minutes. */
    private fun editArg(s: Modes.Step, done: (Modes.Step) -> Unit) {
        val k = s.kind
        try { when (k.arg) {
            Modes.Arg.NONE -> {}
            Modes.Arg.ONOFF -> AlertDialog.Builder(this).setTitle(k.emoji + " " + k.label).setItems(arrayOf("ON", "OFF")) { _, w -> done(s.copy(arg = if (w == 0) "on" else "off")) }.show()
            Modes.Arg.CHOICE -> AlertDialog.Builder(this).setTitle(k.emoji + " " + k.label).setItems(k.choices.map { it.second }.toTypedArray()) { _, w -> done(s.copy(arg = k.choices[w].first)) }.show()
            Modes.Arg.PCT -> {
                val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(10), dp(20), 0) }
                val v = TextView(this).apply { textSize = 22f; gravity = Gravity.CENTER }
                val sb = SeekBar(this).apply { max = 100; progress = s.arg.toIntOrNull() ?: 100; minimumHeight = dp(48)
                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener { override fun onProgressChanged(b: SeekBar?, p: Int, u: Boolean) { v.text = "$p%" }
                        override fun onStartTrackingTouch(b: SeekBar?) {}; override fun onStopTrackingTouch(b: SeekBar?) {} }) }
                v.text = "${sb.progress}%"; box.addView(v); box.addView(sb)
                val b = AlertDialog.Builder(this).setTitle(k.emoji + " " + k.label).setView(box).setPositiveButton("Theek hai") { _, _ -> done(s.copy(arg = sb.progress.toString())) }
                if (k == Modes.Kind.BRIGHTNESS) b.setNeutralButton("Auto") { _, _ -> done(s.copy(arg = "auto")) }
                b.show()
            }
            Modes.Arg.TEXT, Modes.Arg.MINUTES -> {
                val f = EditText(this).apply { setText(s.arg); if (k.arg == Modes.Arg.MINUTES) inputType = InputType.TYPE_CLASS_NUMBER; hint = k.help }
                AlertDialog.Builder(this).setTitle(k.emoji + " " + k.label).setMessage(k.help).setView(f)
                    .setPositiveButton("Theek hai") { _, _ -> val t = f.text.toString().trim(); done(s.copy(arg = if (k.arg == Modes.Arg.MINUTES) (t.toIntOrNull()?.coerceIn(1, 600) ?: 25).toString() else t)) }.show()
            }
        } } catch (_: Throwable) {}
    }

    private fun save() {
        keepName()
        val d0 = draft ?: return
        val d = if (d0.id.isBlank()) d0.copy(id = store.newId(d0.name)) else d0
        val err = store.save(d)
        if (err != null) { toast(err); return }
        // editing the mode that is on: the new steps apply next time it is turned on
        toast("${d.title} save ho gaya" + if (store.activeId() == d.id) " (agli baar On karne pe lagega)" else "")
        ModesAndroid.changed(); page = Page.LIST; draft = null; render()
    }

    // ------------------------------------------------------------------ step picker
    private fun renderPick() {
        body.addView(UiKit.appBar(this, "➕ Step chuno", { page = Page.EDIT; render() }))
        body.addView(UiKit.helper(this, "Jo kaam mode chalu hote hi ho, wo chuno. Baad mein tap karke % / time badal sakte ho."))
        val groups = listOf(
            "Phone" to listOf(Modes.Kind.DND, Modes.Kind.BRIGHTNESS, Modes.Kind.RINGER, Modes.Kind.VOLUME, Modes.Kind.TIMEOUT, Modes.Kind.TORCH, Modes.Kind.WIFI, Modes.Kind.BLUETOOTH),
            "Kholo" to listOf(Modes.Kind.OPEN_APP, Modes.Kind.CAMERA, Modes.Kind.SCREEN),
            "Music, time, bolna" to listOf(Modes.Kind.MUSIC, Modes.Kind.MUSIC_STOP, Modes.Kind.TIMER, Modes.Kind.REMINDERS, Modes.Kind.ALARM_CHECK, Modes.Kind.SAY))
        for ((g, kinds) in groups) {
            body.addView(UiKit.section(this, g))
            for (k in kinds) body.addView(UiKit.valueRow(this, k.emoji, k.label, k.help, "") {
                val st = Modes.Step(k)
                draft = draft?.let { it.copy(steps = it.steps + st) }
                page = Page.EDIT; render()
                val idx = (draft?.steps?.size ?: 1) - 1
                if (k.arg != Modes.Arg.NONE) editArg(st) { setStep(idx, it); render() }
            })
        }
    }

    private fun toast(s: String) { try { android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show() } catch (_: Throwable) {} }
}
