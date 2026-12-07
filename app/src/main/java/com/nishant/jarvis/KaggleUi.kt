package com.nishant.jarvis

import android.app.Activity
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.LinearLayout

/** v1.48 ☁️ Kaggle bits of UI: the live/off chip on the AI Photo Edit screen and the one-time code field in Settings. */
object KaggleUi {
    /** "☁️ Kaggle GPU: live ✅ / off" chip; tap = check again, long-press = open his Kaggle notebooks. */
    fun statusChip(a: Activity, into: LinearLayout) {
        val holder = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        into.addView(holder)
        fun put(text: String, kind: UiKit.ChipKind, help: String?) {
            holder.removeAllViews()
            holder.addView(UiKit.chips(a, listOf(UiKit.chip(a, text, kind).apply {
                setOnClickListener { KaggleNet.forget(); check(a, ::put) }
                setOnLongClickListener { KaggleEdit.openNotebooks(a); true }
            })))
            if (help != null) holder.addView(UiKit.helper(a, help))
        }
        if (!KaggleEdit.on(a)) { put(KaggleSay.OFF + " (Settings mein band)", UiKit.ChipKind.NORMAL, null); return }
        put(KaggleSay.CHECKING, UiKit.ChipKind.NORMAL, null)
        check(a, ::put)
    }

    private fun check(a: Activity, put: (String, UiKit.ChipKind, String?) -> Unit) {
        val work = {
            val code = KaggleEdit.code(a)
            val k = KaggleNet.live(code)
            val last = if (k == null) KaggleNet.latest(code) else null
            a.runOnUiThread {
                if (k != null) put(KaggleSay.LIVE, UiKit.ChipKind.OK, "Edit tere Kaggle GPU pe hoga (~1-2 min, koi limit nahi).")
                else put(KaggleSay.OFF, UiKit.ChipKind.NORMAL, KaggleSay.off(last) + " (Chip ko dabake rakho = Kaggle kholo.)")
            }
        }
        if (AiEdit.syncForTests && !KaggleEdit.allowInTests) return
        Thread { try { work() } catch (_: Throwable) {} }.start()
    }

    /** Settings → Image + 3D: the Kaggle code (already filled with his notebook's code), on/off, check, open Kaggle. */
    fun settings(a: Activity, adv: LinearLayout) {
        adv.addView(Ui.section(a, "Kaggle GPU (AI Photo Edit)"))
        adv.addView(Ui.body(a, "Tera free Kaggle notebook chalu ho to AI Photo Edit wahi se hota hai (koi daily limit nahi). Code notebook ke end mein dikhta hai; pehle se bhara hai.", dim = true, size = 13f))
        val f = Ui.field(a, "jv… (Kaggle code)", KaggleEdit.code(a))
        f.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { KaggleEdit.setCode(a, s?.toString() ?: "") }
        })
        adv.addView(f)
        adv.addView(Ui.toggle(a, "Kaggle se edit (pehle)", "Notebook chalu ho to AI Photo Edit pehle Kaggle GPU pe", KaggleEdit.on(a)) { KaggleEdit.setOn(a, it) })
        val res = Ui.body(a, "", size = 13f).apply { visibility = View.GONE }
        adv.addView(Ui.button(a, "☁️ Kaggle check karo") {
            res.visibility = View.VISIBLE; res.text = KaggleSay.CHECKING
            Thread {
                val k = try { KaggleNet.live(KaggleEdit.code(a), fresh = true) } catch (_: Throwable) { null }
                val last = if (k == null) try { KaggleNet.latest(KaggleEdit.code(a)) } catch (_: Throwable) { null } else null
                a.runOnUiThread { res.text = if (k != null) KaggleSay.live(k, System.currentTimeMillis() / 1000) else KaggleSay.off(last) }
            }.start()
        })
        adv.addView(res)
        adv.addView(Ui.button(a, "Kaggle kholo") { KaggleEdit.openNotebooks(a) })
    }
}
