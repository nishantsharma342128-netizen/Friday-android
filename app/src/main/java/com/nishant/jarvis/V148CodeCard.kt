package com.nishant.jarvis

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.max
import kotlin.math.min

/**
 * v1.48 FRIDAY code card: a real dark code window (macOS-style rounded window, 3 dots, file name, monospace
 * syntax-coloured lines with line numbers, soft shadow, typewriter reveal + orange cursor) instead of plain yellow text.
 * It travels in the edit as a [TextLayer] with an id in [ID0]..[ID0]+999 so the Studio, StudioEdits JSON and the
 * export carry it unchanged: text = code lines joined by '\n', size = window width as a fraction of the frame width,
 * (x, y) = window centre. ProPainter.drawLayer hands such layers to [draw]; V146AE.layerBox uses [box].
 */
object V148CodeCard {
    const val ID0 = 48_000
    const val WIDTH = 0.62f
    private const val FW = 1080f
    private const val FH = 1920f

    fun isCode(l: TextLayer) = l.id in ID0 until ID0 + 1000

    /** 2-3 short real-looking lines for the v2 keyword (falls back to the planner's one-liner). */
    fun snippet(key: String, label: String): String = when (key) {
        "code" -> if (label.startsWith("def")) "def main():\n    print(\"Friday\")" else "for i in range(10):\n    print(i)"
        "error" -> if (label.contains("fixed", true) || label.contains('✓')) "if bug:\n    fix()  # ✓ fixed" else "print(naam)\n# ✗ NameError: line 7"
        else -> if (label.contains('\n')) label else if (label.startsWith("print")) "name = \"Nishant\"\n$label" else label
    }.lines().take(4).joinToString("\n") { it.take(26) }

    fun lines(l: TextLayer) = l.text.split('\n').take(4).ifEmpty { listOf("") }

    /** Window height in px for [n] lines at window width [wpx]. */
    fun heightPx(n: Int, wpx: Float) = wpx * (0.105f + 0.11f + n * 0.10f)

    fun box(l: TextLayer): V146FEdit.Box {
        val w = l.size.coerceIn(0.25f, 0.95f)
        val h = heightPx(lines(l).size, w * FW) / FH
        return V146FEdit.Box(l.x - w / 2, l.y - h / 2, l.x + w / 2, l.y + h / 2)
    }

    fun layer(id: Int, text: String, t: Long, dur: Long, x: Float, y: Float, w: Float = WIDTH) =
        TextLayer(ID0 + (id % 1000), text, t, dur, x, y, w, 0xFF1E1E2E.toInt(), t = t)

    // ------------------------------------------------------------------ syntax colours (One Dark-ish + his orange cursor)
    const val BG = 0xFF1E1F2B.toInt(); const val BAR = 0xFF2A2C3B.toInt(); const val EDGE = 0xFF3B3E52.toInt()
    const val KW = 0xFFC678DD.toInt(); const val FN = 0xFF61AFEF.toInt(); const val STR = 0xFF98C379.toInt(); const val NUM = 0xFFD19A66.toInt()
    const val COM = 0xFF7F848E.toInt(); const val ERR = 0xFFE06C75.toInt(); const val OK = 0xFF28C840.toInt(); const val TXT = 0xFFDCDFE4.toInt()
    const val ORANGE = 0xFFFA963D.toInt()
    private val KEYWORDS = setOf("for", "in", "if", "else", "elif", "def", "return", "while", "import", "from", "class", "and", "or", "not", "True", "False", "None", "fun", "val", "var", "let", "const")
    private val BUILTINS = setOf("print", "range", "len", "input", "fix", "main", "str", "int", "println")

    /** (text, colour) tokens of one line. */
    fun tokens(line: String): List<Pair<String, Int>> {
        val out = ArrayList<Pair<String, Int>>()
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '#' -> { val rest = line.substring(i); out.add(rest to if (rest.contains('✗') || rest.contains("Error")) ERR else if (rest.contains('✓')) OK else COM); i = line.length }
                c == '"' || c == '\'' -> { val j = line.indexOf(c, i + 1).let { if (it < 0) line.length - 1 else it }; out.add(line.substring(i, j + 1) to STR); i = j + 1 }
                c.isDigit() -> { var j = i; while (j < line.length && (line[j].isDigit() || line[j] == '.')) j++; out.add(line.substring(i, j) to NUM); i = j }
                c.isLetter() || c == '_' -> {
                    var j = i; while (j < line.length && (line[j].isLetterOrDigit() || line[j] == '_')) j++
                    val w = line.substring(i, j)
                    out.add(w to when { w in KEYWORDS -> KW; w in BUILTINS || (j < line.length && line[j] == '(') -> FN; w.endsWith("Error") -> ERR; else -> TXT }); i = j
                }
                c == '✗' -> { out.add("✗" to ERR); i++ }
                c == '✓' -> { out.add("✓" to OK); i++ }
                else -> { out.add(c.toString() to TXT); i++ }
            }
        }
        return out
    }

    private val mono: Typeface by lazy { try { Typeface.create(Typeface.MONOSPACE, Typeface.BOLD) } catch (_: Throwable) { Typeface.MONOSPACE } }
    private val sans: Typeface by lazy { try { Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) } catch (_: Throwable) { Typeface.DEFAULT_BOLD } }

    /** Draws the window for layer [l] at edit time [t] on a [w]x[h] canvas (ProPainter: 1080x1920). */
    fun draw(c: Canvas, l: TextLayer, t: Long, w: Int = 1080, h: Int = 1920, fileName: String = "main.py") {
        val d = t - l.t
        if (d < 0 || d >= l.dur) return
        val inK = ProPainter.easeOut(d / 220f)
        val outK = ProPainter.easeOut((l.t + l.dur - t) / 180f)
        val k = min(inK, outK)
        if (k <= 0.01f) return
        val b = box(l)
        val r = RectF(b.l * w, b.t * h, b.r * w, b.b * h)
        val wpx = r.width()
        val alpha = (255 * k).toInt().coerceIn(0, 255)
        val sc = 0.88f + 0.12f * k
        val ls = lines(l)
        c.save()
        c.translate(r.centerX(), r.centerY()); c.scale(sc, sc); c.translate(-r.centerX(), -r.centerY() - (1f - k) * 30f)
        val rad = wpx * 0.045f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // shadow + window
        p.color = BG; p.alpha = alpha
        p.setShadowLayer(wpx * 0.05f, 0f, wpx * 0.025f, ProPainter.withAlpha(Color.BLACK, 0.55f * k))
        c.drawRoundRect(r, rad, rad, p)
        p.clearShadowLayer()
        // title bar
        val barH = wpx * 0.105f
        c.save(); c.clipRect(r.left, r.top, r.right, r.top + barH)
        p.color = BAR; p.alpha = alpha; c.drawRoundRect(r, rad, rad, p); c.restore()
        p.color = EDGE; p.alpha = alpha; p.style = Paint.Style.STROKE; p.strokeWidth = max(1.5f, wpx * 0.003f)
        c.drawRoundRect(r, rad, rad, p); c.drawLine(r.left, r.top + barH, r.right, r.top + barH, p); p.style = Paint.Style.FILL
        val dotR = barH * 0.16f
        for ((i, col) in listOf(0xFFFF5F57.toInt(), 0xFFFEBC2E.toInt(), 0xFF28C840.toInt()).withIndex()) {
            p.color = col; p.alpha = alpha; c.drawCircle(r.left + barH * 0.55f + i * dotR * 3.2f, r.top + barH / 2, dotR, p)
        }
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = sans; textSize = barH * 0.42f; color = 0xFF9DA1B4.toInt(); this.alpha = alpha; textAlign = Paint.Align.CENTER }
        c.drawText(fileName, r.centerX(), r.top + barH / 2 - (tp.ascent() + tp.descent()) / 2, tp)
        // code lines: line numbers + tokens, typewriter reveal, orange cursor
        val lineH = wpx * 0.10f
        val padX = wpx * 0.06f
        val numW = wpx * 0.075f
        val cp = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = mono; textSize = lineH * 0.72f }
        val maxW = wpx - padX * 2 - numW
        val widest = ls.maxOf { cp.measureText(it) }
        if (widest > maxW) cp.textSize *= maxW / widest
        val total = ls.sumOf { it.length }
        var budget = ((d - 120) / 700f * total).toInt().coerceIn(0, total)
        val showAll = d > 820
        if (showAll) budget = total
        var y = r.top + barH + wpx * 0.05f + lineH * 0.74f
        var cursorX = -1f; var cursorY = 0f
        for ((li, line) in ls.withIndex()) {
            cp.color = 0xFF5C6370.toInt(); cp.alpha = alpha
            c.drawText("${li + 1}", r.left + padX * 0.6f, y, cp)
            var x = r.left + padX + numW
            for ((tok, col) in tokens(line)) {
                if (budget <= 0) break
                val s = if (tok.length > budget) tok.substring(0, budget) else tok
                budget -= s.length
                cp.color = col; cp.alpha = alpha
                c.drawText(s, x, y, cp)
                x += cp.measureText(s)
                cursorX = x; cursorY = y
            }
            if (budget <= 0 && cursorX < 0) { cursorX = r.left + padX + numW; cursorY = y }
            y += lineH
        }
        if (cursorX >= 0 && ((d / 380) % 2L == 0L || !showAll)) {
            p.color = ORANGE; p.alpha = alpha
            c.drawRect(cursorX + 3f, cursorY - cp.textSize * 0.78f, cursorX + 3f + cp.textSize * 0.5f, cursorY + cp.textSize * 0.12f, p)
        }
        c.restore()
    }
}
