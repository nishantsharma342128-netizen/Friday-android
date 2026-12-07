package com.nishant.jarvis

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * v1.16 Settings › Memory: what JARVIS/FRIDAY/EDITH remember about Nishant ("yaad rakhna …") — view, add, delete — plus each
 * persona's conversation context, the answer cache and today's free-quota estimate.
 */
class MemoryActivity : Activity() {
    private lateinit var list: LinearLayout
    private lateinit var countLabel: TextView
    private lateinit var ctxBox: LinearLayout
    private lateinit var quotaBox: LinearLayout

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Prefs.init(this); BrainEngine.init(this)
        val (root, c, foot) = UiKit.screen(this)
        c.addView(UiKit.appBar(this, "🧠 Memory", { finish() }))
        c.addView(UiKit.secondary(this, "🙋 Jo Friday ne mere baare mein seekha →") { startActivity(android.content.Intent(this, ProfileActivity::class.java)) }.apply { layoutParams = UiKit.lp(this@MemoryActivity, 6) })   // v1.33 Yaadein & profile
        c.addView(UiKit.helper(this, "Teeno AI ye baatein yaad rakhte hain aur jawab dete waqt dhyan mein rakhte hain. Sab sirf tumhare phone mein save hai. Friday khud bhi zaroori baatein yaad rakhta hai (naam, number, pasand, birthday) — yahin dikhti hain, ✕ se hata sakte ho. OTP, password, card aur bank ki baatein kabhi save nahi hoti."))
        c.addView(UiKit.toggleRow(this, "🧠", "AI ko ye yaad rakhne do", "OFF karoge to yaadein save rahengi, par AI ko nahi bheji jayengi", Prefs.memoryOn) { Prefs.memoryOn = it })
        countLabel = UiKit.section(this, "")
        c.addView(countLabel)
        val add = UiKit.field(this, "Nayi baat (jaise: mera channel Phone to Code hai)", "")
        c.addView(add)
        c.addView(UiKit.secondary(this, "＋ Yaad rakho") { val t = add.text.toString().trim(); if (t.length >= 3) { BrainEngine.memory.add(t); add.setText(""); render() } })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        c.addView(list)
        c.addView(UiKit.helper(this, "Bolke bhi: “yaad rakhna kal exam hai”, “kya yaad hai mere baare mein”, “bhool jao ki kal exam hai”.").apply { setPadding(0, UiKit.dp(this@MemoryActivity, 8), 0, 0) })
        c.addView(UiKit.section(this, "Baatcheet ka context"))
        c.addView(UiKit.helper(this, "Har AI pichli ~12 baatein yaad rakhta hai (purani baatein chhoti summary mein), taaki “aur example do” jaisa follow-up chale."))
        ctxBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        c.addView(ctxBox)
        c.addView(UiKit.section(this, "Free AI quota (aaj)"))
        quotaBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        c.addView(quotaBox)
        foot.addView(UiKit.ghost(this, "🗑️ Saari yaadein delete karo") {
            if (BrainEngine.memory.size == 0) { toast("Memory pehle se khaali hai"); return@ghost }
            AlertDialog.Builder(this).setTitle("Saari yaadein delete?").setMessage("${BrainEngine.memory.size} baatein hamesha ke liye hat jayengi.")
                .setPositiveButton("Delete") { _, _ -> BrainEngine.memory.clear(); render() }.setNegativeButton("Rehne do", null).show()
        })
        setContentView(root)
        render()
    }

    override fun onResume() { super.onResume(); if (::list.isInitialized) render() }

    private val df = SimpleDateFormat("d MMM, h:mm a", Locale.ENGLISH)

    fun render() {
        val facts = BrainEngine.memory.all().reversed()
        countLabel.text = "Tumhare baare mein yaad (${facts.size})".uppercase(Locale.ROOT)
        list.removeAllViews()
        if (facts.isEmpty()) list.addView(UiKit.box(this).apply { addView(UiKit.text(this@MemoryActivity, "Abhi kuch yaad nahi. Bolo: “yaad rakhna mera channel Phone to Code hai”.", 15f, UiKit.DIM)) })
        for (f in facts) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = UiKit.bg(this@MemoryActivity, UiKit.SURFACE, 14, UiKit.STROKE, 1f)
                setPadding(UiKit.dp(this@MemoryActivity, 14), UiKit.dp(this@MemoryActivity, 10), UiKit.dp(this@MemoryActivity, 6), UiKit.dp(this@MemoryActivity, 10)); layoutParams = UiKit.lp(this@MemoryActivity, 8) }
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
            col.addView(UiKit.text(this, "📌 " + f.text, 16f, UiKit.TEXT))
            col.addView(UiKit.text(this, "Bataya: " + df.format(Date(f.time)), 12.5f, UiKit.DIM))
            row.addView(col)
            row.addView(UiKit.text(this, "✕", 20f, UiKit.ERR, bold = true).apply { setPadding(UiKit.dp(this@MemoryActivity, 14), UiKit.dp(this@MemoryActivity, 6), UiKit.dp(this@MemoryActivity, 10), UiKit.dp(this@MemoryActivity, 6)); contentDescription = "Delete"
                setOnClickListener { BrainEngine.memory.delete(f.id); toast("Bhool gaye: ${f.text.take(40)}"); render() } })
            list.addView(row)
        }
        ctxBox.removeAllViews()
        for ((p, label) in listOf(Persona.JARVIS to "Friday")) {
            val n = BrainEngine.convo.count(p); val sum = BrainEngine.convo.summary(p).lines().count { it.isNotBlank() }
            ctxBox.addView(UiKit.valueRow(this, if (p == Persona.FRIDAY) "🧡" else if (p == Persona.EDITH) "💜" else "💙", label,
                if (n == 0) "Koi baat nahi" else "$n baatein yaad" + (if (sum > 0) " + $sum purani summary mein" else ""), if (n > 0) "Saaf karo" else "") { if (n > 0) { BrainEngine.convo.clear(p); toast("$label ka context saaf"); render() } })
        }
        quotaBox.removeAllViews()
        val m = BrainEngine.meter
        val left = m.remaining(Gemini.CHAT_MODELS)
        quotaBox.addView(UiKit.box(this, warn = m.low(Gemini.CHAT_MODELS)).apply {
            addView(UiKit.text(this@MemoryActivity, "Aaj ${m.usedToday()} AI calls hui · lagbhag $left bache (andaza)", 15f, UiKit.TEXT, bold = true))
            addView(UiKit.text(this@MemoryActivity, "Reset: ${m.resetIst()} · ${BrainEngine.cache.size} jawab cache mein (wahi sawaal dobara = 0 call). Time, calculator, battery, memory hamesha free.", 13f, UiKit.DIM))
        })
        quotaBox.addView(UiKit.ghost(this, "Cache saaf karo") { BrainEngine.cache.clear(); toast("Cache saaf"); render() })
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
