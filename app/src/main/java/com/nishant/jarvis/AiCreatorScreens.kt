package com.nishant.jarvis

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.speech.RecognizerIntent
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** v1.22 AI Creator screens (EDITH): list + AI web app starters, create/edit form, chat with a custom AI. */
internal object AiUi {
    fun init(a: Activity) { Prefs.init(a); McuStore.init(a); AiStore.init(a); StudioStore.init(a) }
    fun avatar(a: Activity, ai: AiCreator.Ai, sizeDp: Int = 48): TextView = UiKit.text(a, ai.emoji, (sizeDp / 2).toFloat(), Color.WHITE).apply {
        gravity = Gravity.CENTER; background = UiKit.bg(a, ai.color, sizeDp / 2, Color.WHITE, 1f)
        layoutParams = LinearLayout.LayoutParams(UiKit.dp(a, sizeDp), UiKit.dp(a, sizeDp))
    }
    fun honesty(a: Activity) = UiKit.helper(a, "Sach: tumhari banayi AI ka dimaag Gemini (tumhari free key) hai — wo zinda/sentient nahi. Sab AI ek hi free limit share karti hain. Sab kuch sirf is phone pe save hota hai.")
}

class AiCreatorActivity : Activity() {
    lateinit var body: LinearLayout; private set
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); AiUi.init(this)
        val (root, c, f) = UiKit.screen(this); setContentView(root); Perms.applyInsets(root)
        c.addView(UiKit.appBar(this, "🧪 AI Creator (Friday)", { finish() }))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; c.addView(body)
        f.addView(UiKit.primary(this, "➕ Nayi AI banao") { startActivity(Intent(this, AiFormActivity::class.java)) })
    }
    override fun onResume() { super.onResume(); render() }
    fun render() {
        val c = body; c.removeAllViews()
        val list = AiStore.all()
        c.addView(UiKit.helper(this, "Apni khud ki AI banao — naam, kaam, personality, awaaz. Phir bolo \"ROCKY, aaj ka workout\" ya \"ROCKY se baat karo\". Har AI sirf apna kaam karegi, baaki Friday ko degi."))
        c.addView(UiKit.section(this, "Meri AI (${list.size}/${AiCreator.MAX})"))
        if (list.isEmpty()) c.addView(UiKit.box(this).apply { addView(UiKit.text(this@AiCreatorActivity, "Abhi koi AI nahi. Bolo: \"Friday, ek AI bana jiska naam ROCKY ho, gym trainer, Hindi mein bole\"", 14.5f, UiKit.DIM)) })
        for (ai in list) {
            val box = UiKit.box(this)
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(AiUi.avatar(this, ai))
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(UiKit.dp(this@AiCreatorActivity, 12), 0, 0, 0) }
            col.addView(UiKit.text(this, ai.name, 17f, UiKit.TEXT, bold = true))
            col.addView(UiKit.text(this, "${ai.role} · ${ai.language} · ${VoiceCatalog.get(ai.voice)?.name ?: ai.voice}", 13.5f, UiKit.DIM))
            row.addView(col, LinearLayout.LayoutParams(0, -2, 1f)); box.addView(row)
            box.addView(UiKit.chips(this, listOf(
                UiKit.chip(this, "💬 Chat", UiKit.ChipKind.WARN).apply { isClickable = true; setOnClickListener { startActivity(Intent(this@AiCreatorActivity, AiChatActivity::class.java).putExtra("id", ai.id)) } },
                UiKit.chip(this, "🎙️ Bol ke baat").apply { isClickable = true; setOnClickListener { AiStore.active = ai.id; startActivity(Intent(this@AiCreatorActivity, VoiceChatActivity::class.java)) } },
                UiKit.chip(this, "✏️ Edit").apply { isClickable = true; setOnClickListener { startActivity(Intent(this@AiCreatorActivity, AiFormActivity::class.java).putExtra("id", ai.id)) } },
                UiKit.chip(this, "📤 Share").apply { isClickable = true; setOnClickListener { StudioUi.share(this@AiCreatorActivity, AiCreator.exportJson(listOf(ai))) } }))
            )
            c.addView(box)
        }
        c.addView(UiKit.section(this, "Share / backup"))
        c.addView(UiKit.valueRow(this, "📤", "Export (JSON)", "Saari AI ek JSON mein — dost ko bhejo ya backup", "Share") { StudioUi.share(this, AiCreator.exportJson(AiStore.all())) })
        c.addView(UiKit.valueRow(this, "📥", "Import (JSON)", "Kisi ki bheji AI JSON paste karo", "Paste") { importDialog() })
        c.addView(UiKit.section(this, "🌐 AI wale web apps (Friday)"))
        c.addView(UiKit.helper(this, "Ye web apps ke andar AI hai. App use karne wala apni Gemini key daalta hai (uske phone mein hi save) — tumhari key kabhi code ya ZIP mein nahi jaati. Preview mein tumhari key safe bridge se chalti hai."))
        for (t in EdithAiApps.ALL) c.addView(UiKit.valueRow(this, t.emoji, t.name, t.helper, "Banao") { startActivity(Intent(this, EdithActivity::class.java).putExtra(EdithActivity.EXTRA_TEMPLATE, t.id)) })
        c.addView(AiUi.honesty(this).apply { layoutParams = UiKit.lp(this@AiCreatorActivity, 12) })
    }
    private fun importDialog() {
        val f = EditText(this).apply { hint = "{ \"type\": \"jarvis-custom-ai\", ... }"; minLines = 4; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE }
        AlertDialog.Builder(this).setTitle("AI import karo").setView(f).setPositiveButton("Import") { _, _ -> Toast.makeText(this, AiStore.import(f.text.toString()), Toast.LENGTH_LONG).show(); render() }
            .setNegativeButton("Cancel", null).show()
    }
}

class AiFormActivity : Activity() {
    lateinit var body: LinearLayout; private set
    var editing: AiCreator.Ai? = null
    // form state
    var name = ""; var role = ""; var kind = AiCreator.Kind.FRIEND; var personality = "friendly, helpful"; var language = "Hinglish"; var voice = "boss:madhur"
    var color = AiCreator.COLORS[0]; var emoji = "🤖"; var greeting = ""; var dos = ""; var donts = ""; var shared = false; var female = false
    private val fields = HashMap<String, EditText>()
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); AiUi.init(this)
        val (root, c, f) = UiKit.screen(this); setContentView(root); Perms.applyInsets(root)
        editing = intent?.getStringExtra("id")?.let { AiStore.get(it) }
        c.addView(UiKit.appBar(this, if (editing != null) "✏️ ${editing!!.name} edit" else "🧪 Nayi AI", { finish() }))
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; c.addView(body)
        editing?.let { load(it) } ?: intent?.getStringExtra("draft_text")?.let { AiCreator.parseCreate(it)?.let { d -> fill(d) } }
        f.addView(UiKit.primary(this, "💾 Save") { save() })
        render()
    }
    private fun load(a: AiCreator.Ai) { name = a.name; role = a.role; kind = a.kind; personality = a.personality; language = a.language; voice = a.voice; color = a.color; emoji = a.emoji
        greeting = a.greeting; dos = a.dos.joinToString("\n"); donts = a.donts.joinToString("\n"); shared = a.sharedMemory; female = a.female }
    fun fill(d: AiCreator.Draft) { name = d.name; role = d.role; kind = d.kind; personality = d.personality; language = d.language; female = d.female
        voice = AiCreator.defaultVoice(d.female, d.language); emoji = d.kind.emoji; greeting = AiCreator.greetingFor(d.name, d.kind, d.language) }
    private fun grab() { fields["name"]?.let { name = it.text.toString() }; fields["role"]?.let { role = it.text.toString() }; fields["pers"]?.let { personality = it.text.toString() }
        fields["greet"]?.let { greeting = it.text.toString() }; fields["dos"]?.let { dos = it.text.toString() }; fields["donts"]?.let { donts = it.text.toString() } }
    private fun field(key: String, hint: String, value: String, multi: Boolean = false) = UiKit.field(this, hint, value).also { e ->
        if (multi) { e.isSingleLine = false; e.minLines = 2; e.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE }; fields[key] = e; body.addView(e) }
    fun render() {
        val c = body; c.removeAllViews(); fields.clear()
        c.addView(UiKit.section(this, "Ek line mein bolo / likho"))
        val quick = UiKit.field(this, "ek AI bana jiska naam ROCKY ho, gym trainer, Hindi mein bole", ""); c.addView(quick)
        c.addView(MainRow.row(this, listOf(UiKit.chip(this, "🎙️ Bolo").apply { isClickable = true; setOnClickListener { listen() } }, View(this),
            UiKit.chip(this, "✨ Form bharo", UiKit.ChipKind.WARN).apply { isClickable = true; setOnClickListener { val d = AiCreator.parseCreate(quick.text.toString().let { if (AiCreator.isCreate(it)) it else "ek AI bana $it" })
                if (d == null) Toast.makeText(this@AiFormActivity, "Naam samajh nahi aaya — \"jiska naam ROCKY ho\" jaisa bolo", Toast.LENGTH_LONG).show() else { fill(d); render() } } })))
        c.addView(UiKit.section(this, "Pehchaan"))
        val prev = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; layoutParams = UiKit.lp(this@AiFormActivity, 6) }
        prev.addView(AiUi.avatar(this, AiCreator.Ai("x", name.ifBlank { "?" }, role, kind, personality, language, voice, color, emoji, "", emptyList(), emptyList(), shared, female, 0), 56))
        prev.addView(UiKit.text(this, "  ${name.ifBlank { "Naam" }} · ${kind.label}", 16f, UiKit.TEXT, bold = true)); c.addView(prev)
        field("name", "Naam (jaise ROCKY)", name)
        field("role", "Kaam (jaise gym trainer, maths teacher)", role)
        c.addView(UiKit.helper(this, "Category (yahi decide karta hai ye kis sawaal ka jawab degi):"))
        c.addView(UiKit.chips(this, AiCreator.Kind.entries.map { k -> UiKit.chip(this, k.emoji + " " + k.label, if (k == kind) UiKit.ChipKind.WARN else UiKit.ChipKind.NORMAL).apply { isClickable = true; setOnClickListener { grab(); kind = k; if (emoji == "🤖") emoji = k.emoji; render() } } }))
        field("pers", "Personality (funny, strict, calm…)", personality)
        c.addView(UiKit.section(this, "Bhasha aur awaaz"))
        c.addView(UiKit.chips(this, AiCreator.LANGUAGES.map { l -> UiKit.chip(this, l, if (l == language) UiKit.ChipKind.WARN else UiKit.ChipKind.NORMAL).apply { isClickable = true; setOnClickListener { grab(); language = l; render() } } }))
        c.addView(UiKit.chips(this, listOf(false, true).map { fm -> UiKit.chip(this, if (fm) "👩 Female" else "👨 Male", if (fm == female) UiKit.ChipKind.WARN else UiKit.ChipKind.NORMAL).apply { isClickable = true; setOnClickListener { grab(); female = fm; voice = AiCreator.defaultVoice(fm, language); render() } } }))
        c.addView(UiKit.valueRow(this, "🔊", "Awaaz", VoiceCatalog.label(voice), "Badlo") { grab(); pickVoice() })
        c.addView(UiKit.section(this, "Look"))
        c.addView(UiKit.chips(this, AiCreator.EMOJIS.map { e -> UiKit.chip(this, e, if (e == emoji) UiKit.ChipKind.WARN else UiKit.ChipKind.NORMAL).apply { isClickable = true; setOnClickListener { grab(); emoji = e; render() } } }))
        c.addView(UiKit.chips(this, AiCreator.COLORS.map { col -> TextView(this).apply { text = if (col == color) "✓" else " "; gravity = Gravity.CENTER; setTextColor(Color.BLACK)
            background = UiKit.bg(this@AiFormActivity, col, 18, Color.WHITE, if (col == color) 3f else 0f); layoutParams = LinearLayout.LayoutParams(UiKit.dp(this@AiFormActivity, 36), UiKit.dp(this@AiFormActivity, 36))
            minWidth = UiKit.dp(this@AiFormActivity, 36); minHeight = UiKit.dp(this@AiFormActivity, 36); isClickable = true; contentDescription = "colour"; setOnClickListener { grab(); color = col; render() } } }))
        c.addView(UiKit.section(this, "Baat-cheet"))
        field("greet", "Greeting (pehli line)", greeting.ifBlank { AiCreator.greetingFor(name.ifBlank { "AI" }, kind, language) })
        field("dos", "Hamesha karo (har line ek rule)", dos, true)
        field("donts", "Kabhi mat karo (har line ek rule)", donts, true)
        c.addView(UiKit.toggleRow(this, "🧠", "Mere baare mein jaanti ho (shared memory)", "On: Friday ne jo seekha (pasand, interests) wo is AI ko context mein milega", shared) { shared = it })
        editing?.let { e ->
            c.addView(UiKit.secondary(this, "💬 ${e.name} se chat") { startActivity(Intent(this, AiChatActivity::class.java).putExtra("id", e.id)) }.apply { layoutParams = UiKit.lp(this@AiFormActivity, 12) })
            c.addView(UiKit.ghost(this, "🗑️ Delete ${e.name}") { AlertDialog.Builder(this).setTitle("${e.name} delete karein?").setPositiveButton("Delete") { _, _ -> AiStore.delete(e.id); finish() }.setNegativeButton("Cancel", null).show() })
        }
        c.addView(AiUi.honesty(this).apply { layoutParams = UiKit.lp(this@AiFormActivity, 12) })
    }
    private fun pickVoice() {
        val list = VoiceCatalog.ALL
        AlertDialog.Builder(this).setTitle("Awaaz chuno").setItems(list.map { "${it.name} · ${it.note}" }.toTypedArray()) { _, i -> voice = list[i].id; render() }.show()
    }
    private fun listen() {
        try { startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN"), 71) }
        catch (_: Exception) { Toast.makeText(this, "Voice input nahi mila — likh do", Toast.LENGTH_SHORT).show() }
    }
    @Deprecated("framework") override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(req, res, data)
        val t = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return
        AiCreator.parseCreate(if (AiCreator.isCreate(t)) t else "ek AI bana $t")?.let { fill(it); render() } ?: Toast.makeText(this, "\"$t\" — naam samajh nahi aaya", Toast.LENGTH_LONG).show()
    }
    fun save(): String? {
        grab()
        val now = System.currentTimeMillis()
        val ai = AiCreator.Ai(editing?.id ?: AiStore.newId(), name, role.ifBlank { kind.label }, kind, personality.ifBlank { "friendly, helpful" }, language, voice, color, emoji,
            greeting.ifBlank { AiCreator.greetingFor(name, kind, language) }, dos.lines().map { it.trim() }.filter { it.isNotBlank() }, donts.lines().map { it.trim() }.filter { it.isNotBlank() }, shared, female, editing?.created ?: now)
        val err = AiStore.save(ai)
        if (err != null) { Toast.makeText(this, err, Toast.LENGTH_LONG).show(); return err }
        McuStore.log(Persona.EDITH, (if (editing == null) "nayi AI banayi: " else "AI update ki: ") + ai.name)
        Toast.makeText(this, "${ai.name} save ho gayi ${ai.emoji}", Toast.LENGTH_SHORT).show()
        if (editing == null) startActivity(Intent(this, AiChatActivity::class.java).putExtra("id", ai.id))
        finish(); return null
    }
}

class AiChatActivity : Activity() {
    lateinit var ai: AiCreator.Ai; private set
    lateinit var list: LinearLayout; private set
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    var speakOut = true
    var waiting = false
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); AiUi.init(this)
        ai = intent?.getStringExtra("id")?.let { AiStore.get(it) } ?: run { finish(); return }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(UiKit.BG) }
        setContentView(root); Perms.applyInsets(root)
        val bar = UiKit.appBar(this, "${ai.emoji} ${ai.name}", { finish() }); root.addView(bar)
        root.addView(UiKit.text(this, "${ai.role} · ${ai.language} · sirf apna kaam, baaki Friday ko", 13.5f, UiKit.DIM).apply { setPadding(UiKit.dp(this@AiChatActivity, 18), 0, UiKit.dp(this@AiChatActivity, 18), UiKit.dp(this@AiChatActivity, 6)) })
        scroll = ScrollView(this); list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(UiKit.dp(this@AiChatActivity, 14), 0, UiKit.dp(this@AiChatActivity, 14), UiKit.dp(this@AiChatActivity, 10)) }
        scroll.addView(list); root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(UiKit.dp(this@AiChatActivity, 14), 0, UiKit.dp(this@AiChatActivity, 14), 0) }
        tools.addView(UiKit.chip(this, "🔊 Bol ke jawab: ON").apply { isClickable = true; setOnClickListener { speakOut = !speakOut; (it as TextView).text = if (speakOut) "🔊 Bol ke jawab: ON" else "🔇 Bol ke jawab: OFF" } })
        tools.addView(View(this), LinearLayout.LayoutParams(UiKit.dp(this, 8), 1))
        tools.addView(UiKit.chip(this, "🎙️ Voice chat").apply { isClickable = true; setOnClickListener { AiStore.active = ai.id; startActivity(Intent(this@AiChatActivity, VoiceChatActivity::class.java)) } })
        tools.addView(View(this), LinearLayout.LayoutParams(UiKit.dp(this, 8), 1))
        tools.addView(UiKit.chip(this, "🧹").apply { isClickable = true; contentDescription = "Chat saaf karo"; setOnClickListener { AiStore.clearChat(ai.id); render() } })
        root.addView(tools)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(UiKit.dp(this@AiChatActivity, 14), UiKit.dp(this@AiChatActivity, 6), UiKit.dp(this@AiChatActivity, 14), UiKit.dp(this@AiChatActivity, 12)) }
        input = UiKit.field(this, "${ai.name} se poochho…", "")
        row.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(UiKit.chip(this, "🎤").apply { isClickable = true; contentDescription = "Bolo"; setOnClickListener { listen() } }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = UiKit.dp(this@AiChatActivity, 6) })
        row.addView(UiKit.chip(this, "➤", UiKit.ChipKind.WARN).apply { isClickable = true; contentDescription = "Bhejo"; setOnClickListener { send(input.text.toString()) } }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = UiKit.dp(this@AiChatActivity, 6) })
        root.addView(row)
        render()
    }
    fun render() {
        list.removeAllViews()
        val chat = AiStore.chat(ai.id)
        list.addView(bubble(false, ai.greeting))
        for ((w, t) in chat) list.addView(bubble(w == "you", t))
        if (waiting) list.addView(bubble(false, "…"))
        list.addView(UiKit.helper(this, "Sach: ${ai.name} ek AI hai (Gemini), zinda nahi. Free limit Friday ke saath share hoti hai.").apply { setPadding(0, UiKit.dp(this@AiChatActivity, 10), 0, 0) })
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }
    private fun bubble(you: Boolean, t: String): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = if (you) Gravity.END else Gravity.START; layoutParams = UiKit.lp(this@AiChatActivity, 8)
        if (!you) addView(AiUi.avatar(this@AiChatActivity, ai, 34))
        addView(UiKit.text(this@AiChatActivity, t, 15f, if (you) UiKit.ON_ACCENT else UiKit.TEXT).apply {
            setPadding(UiKit.dp(this@AiChatActivity, 12), UiKit.dp(this@AiChatActivity, 8), UiKit.dp(this@AiChatActivity, 12), UiKit.dp(this@AiChatActivity, 8)); setTextIsSelectable(true)
            background = UiKit.bg(this@AiChatActivity, if (you) UiKit.ACCENT else UiKit.SURFACE2, 16); maxWidth = UiKit.dp(this@AiChatActivity, 280)
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = UiKit.dp(this@AiChatActivity, 8) })
    }
    fun send(t0: String) {
        val t = t0.trim(); if (t.isBlank() || waiting) return
        input.setText(""); waiting = true; render()
        AiHooks.ask(this, ai, t, { waiting = false; if (!isFinishing) render() }, speakOut)
        // the handoff path answers synchronously through onReply too
    }
    private fun listen() {
        try { startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN"), 72) }
        catch (_: Exception) { Toast.makeText(this, "Voice input nahi mila", Toast.LENGTH_SHORT).show() }
    }
    @Deprecated("framework") override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(req, res, data)
        data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { send(it) }
    }
}
