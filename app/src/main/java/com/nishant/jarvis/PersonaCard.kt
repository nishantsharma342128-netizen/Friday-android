package com.nishant.jarvis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface

/** v1.54: "kaun kya karega" card — JARVIS / FRIDAY / EDITH columns from the ONE owner map + an example handoff chip. */
object PersonaCard {
    data class Col(val who: String, val title: String, val color: Int, val items: List<String>)
    val COLS = listOf(
        Col(Persona.JARVIS, "Phone control", Color.rgb(0, 229, 255), listOf("Apps kholna / band", "Call, WhatsApp, SMS", "Torch, wifi, volume, DND", "Alarm, timer, reminder", "Notes, memory (yaad)", "Maps, rasta, mausam", "Remote Friday", "General baat-cheet")),
        Col(Persona.FRIDAY, "YouTube / Insta / video", Color.rgb(255, 138, 61), listOf("Auto edit, Edit Anything", "Export, reels, Studio", "Thumbnail, captions", "Post queue, auto-post", "Content ideas, script", "Channel stats, latest video", "Video reminder", "Image / 3D banana")),
        Col(Persona.EDITH, "Coding", Color.rgb(168, 85, 247), listOf("Code likhna, bug fix", "Website / web app", "Android app builder", "Code Studio, run", "Site publish", "Tab build", "Gadget designer", "App Idea Lab")))

    fun render(w: Int = 1080): Bitmap {
        val pad = 48f; val gap = 24f; val colW = (w - 2 * pad - 2 * gap) / 3f
        val h = 1500
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b); c.drawColor(Color.rgb(8, 12, 20))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.WHITE; p.textSize = 60f; p.typeface = Typeface.DEFAULT_BOLD
        c.drawText("Kaun kya karega", pad, 120f, p)
        p.typeface = Typeface.DEFAULT; p.textSize = 32f; p.color = Color.rgb(150, 165, 185)
        c.drawText("Friday v1.54 · jiska kaam, wahi karega", pad, 172f, p)
        var x = pad; val top = 230f; val bottom = 1180f
        for (col in COLS) {
            val r = RectF(x, top, x + colW, bottom)
            p.style = Paint.Style.FILL; p.color = Color.argb(38, Color.red(col.color), Color.green(col.color), Color.blue(col.color)); c.drawRoundRect(r, 28f, 28f, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = col.color; c.drawRoundRect(r, 28f, 28f, p)
            p.style = Paint.Style.FILL; p.color = col.color; p.typeface = Typeface.DEFAULT_BOLD; p.textSize = 46f
            c.drawText(PersonaOwner.display(col.who), x + 24f, top + 70f, p)
            p.textSize = 26f; p.typeface = Typeface.DEFAULT; p.color = Color.WHITE
            wrap(col.title, colW - 48f, p).forEachIndexed { i, s -> c.drawText(s, x + 24f, top + 115f + i * 32f, p) }
            var y = top + 200f
            p.textSize = 27f; p.color = Color.rgb(225, 232, 240)
            for (it in col.items) {
                p.color = col.color; c.drawCircle(x + 32f, y - 9f, 6f, p); p.color = Color.rgb(225, 232, 240)
                val lines = wrap(it, colW - 70f, p)
                lines.forEachIndexed { i, s -> c.drawText(s, x + 50f, y + i * 33f, p) }
                y += 33f * lines.size + 30f
            }
            x += colW + gap
        }
        // example handoff chip
        p.textSize = 30f; p.color = Color.rgb(150, 165, 185); p.typeface = Typeface.DEFAULT
        c.drawText("Galat AI ko bola? Wo khud sahi wale ko de dega:", pad, 1250f, p)
        val you = "Tum: \"Friday, Rahul ko WhatsApp bhejo\""
        chip(c, p, pad, 1280f, you, Color.rgb(40, 48, 62), Color.WHITE)
        chip(c, p, pad, 1370f, "Friday: Ye Friday ka kaam hai — Friday bhej raha hai.", Color.rgb(255, 138, 61), Color.rgb(20, 12, 4))
        return b
    }
    private fun chip(c: Canvas, p: Paint, x: Float, y: Float, s: String, bg: Int, fg: Int) {
        p.textSize = 32f; p.typeface = Typeface.DEFAULT_BOLD
        val tw = p.measureText(s); val r = RectF(x, y, x + tw + 56f, y + 72f)
        p.color = bg; p.style = Paint.Style.FILL; c.drawRoundRect(r, 36f, 36f, p)
        p.color = fg; c.drawText(s, x + 28f, y + 47f, p)
    }
    fun wrap(s: String, max: Float, p: Paint): List<String> {
        val out = ArrayList<String>(); var cur = ""
        for (w in s.split(" ")) { val t = if (cur.isEmpty()) w else "$cur $w"; if (p.measureText(t) <= max) cur = t else { if (cur.isNotEmpty()) out += cur; cur = w } }
        if (cur.isNotEmpty()) out += cur
        return out
    }
}
