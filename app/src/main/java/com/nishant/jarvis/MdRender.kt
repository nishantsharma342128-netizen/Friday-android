package com.nishant.jarvis

import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan

/**
 * v1.16: renders the AI's light markdown on screen — **bold**, *italic*, `code`, ``` code blocks ```, "- " bullets, "1." steps,
 * "#" headings — as Android spans (no library). [plain] strips the markers (captions / speech).
 */
object MdRender {
    fun render(md: String, color: Int, codeBg: Int = 0xFF0B2A33.toInt(), codeColor: Int = 0xFF9FF3FF.toInt(), indentPx: Int = 28): SpannableStringBuilder {
        val out = SpannableStringBuilder()
        val lines = md.replace("\r", "").split('\n')
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            if (line.trimStart().startsWith("```")) {
                val code = ArrayList<String>(); i++
                while (i < lines.size && !lines[i].trimStart().startsWith("```")) { code.add(lines[i]); i++ }
                i++ // closing fence
                val st = out.length
                out.append(code.joinToString("\n").ifEmpty { " " })
                out.setSpan(TypefaceSpan("monospace"), st, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                out.setSpan(BackgroundColorSpan(codeBg), st, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                out.setSpan(ForegroundColorSpan(codeColor), st, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                out.setSpan(RelativeSizeSpan(0.92f), st, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                out.append('\n')
                continue
            }
            val st = out.length
            val bullet = Regex("^\\s*[-*•]\\s+(.*)$").find(line)
            val num = Regex("^\\s*(\\d+)[.)]\\s+(.*)$").find(line)
            val head = Regex("^\\s*#{1,6}\\s+(.*)$").find(line)
            when {
                head != null -> { inline(out, head.groupValues[1], codeBg, codeColor); out.setSpan(StyleSpan(Typeface.BOLD), st, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); out.setSpan(RelativeSizeSpan(1.08f), st, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
                bullet != null -> { out.append("•  "); inline(out, bullet.groupValues[1], codeBg, codeColor); out.setSpan(LeadingMarginSpan.Standard(indentPx / 2, indentPx + indentPx / 2), st, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
                num != null -> { out.append(num.groupValues[1] + ".  "); inline(out, num.groupValues[2], codeBg, codeColor); out.setSpan(LeadingMarginSpan.Standard(indentPx / 2, indentPx + indentPx / 2), st, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
                else -> inline(out, line, codeBg, codeColor)
            }
            if (i < lines.size - 1) out.append('\n')
            i++
        }
        while (out.isNotEmpty() && out[out.length - 1] == '\n') out.delete(out.length - 1, out.length)
        out.setSpan(ForegroundColorSpan(color), 0, out.length, Spanned.SPAN_INCLUSIVE_EXCLUSIVE.let { Spanned.SPAN_EXCLUSIVE_EXCLUSIVE })
        // code spans set earlier keep their own colour (they were applied first, later span wins only if same priority) → re-apply
        reapplyCodeColor(out, codeColor)
        return out
    }

    private fun reapplyCodeColor(out: SpannableStringBuilder, codeColor: Int) {
        for (sp in out.getSpans(0, out.length, TypefaceSpan::class.java)) out.setSpan(ForegroundColorSpan(codeColor), out.getSpanStart(sp), out.getSpanEnd(sp), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private val INLINE = Regex("\\*\\*(.+?)\\*\\*|__(.+?)__|`([^`]+)`|(?<![*\\w])\\*(?!\\s)(.+?)(?<!\\s)\\*(?![*\\w])")

    private fun inline(out: SpannableStringBuilder, s: String, codeBg: Int, codeColor: Int) {
        var last = 0
        for (m in INLINE.findAll(s)) {
            out.append(s, last, m.range.first)
            val st = out.length
            when {
                m.groups[1] != null || m.groups[2] != null -> { out.append(m.groups[1]?.value ?: m.groups[2]!!.value); out.setSpan(StyleSpan(Typeface.BOLD), st, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
                m.groups[3] != null -> { out.append(m.groups[3]!!.value); out.setSpan(TypefaceSpan("monospace"), st, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE); out.setSpan(BackgroundColorSpan(codeBg), st, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
                else -> { out.append(m.groups[4]!!.value); out.setSpan(StyleSpan(Typeface.ITALIC), st, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
            }
            last = m.range.last + 1
        }
        out.append(s, last, s.length)
    }

    /** Markers out (for captions / the overlay / speech): "**Bold** `x`" → "Bold x". */
    fun plain(md: String): String = md.replace(Regex("```[a-zA-Z]*\\n?"), "").replace("**", "").replace("__", "").replace("`", "")
        .replace(Regex("(?m)^\\s*#{1,6}\\s+"), "").replace(Regex("(?m)^\\s*[-*]\\s+"), "• ").trim()
}

object MdLook {
    /** Worth rendering as a block (bullets, steps, code, several paragraphs, bold). */
    fun structured(s: String) = s.contains("```") || s.contains("**") || Regex("(?m)^\\s*(?:[-*•]|\\d+[.)])\\s").containsMatchIn(s) || s.trim().contains("\n\n")
}

/** v1.16: full-screen reader for one long answer (rendered markdown, selectable, Copy / Share). */
object AnswerSheet {
    fun show(a: android.app.Activity, who: String, text: String): android.app.Dialog {
        val d = android.app.Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val (root, body, foot) = UiKit.screen(a)
        body.addView(UiKit.appBar(a, "📖 $who ka jawab", { d.dismiss() }))
        body.addView(android.widget.TextView(a).apply {
            setText(MdRender.render(text, UiKit.TEXT), android.widget.TextView.BufferType.SPANNABLE); textSize = 16.5f; setLineSpacing(0f, 1.2f); setTextIsSelectable(true)
            setPadding(0, Ui.dp(a, 8), 0, Ui.dp(a, 16)) })
        val row = android.widget.LinearLayout(a).apply { orientation = android.widget.LinearLayout.HORIZONTAL }
        row.addView(UiKit.secondary(a, "📋 Copy") {
            (a.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("jawab", MdRender.plain(text)))
            android.widget.Toast.makeText(a, "Copy ho gaya", android.widget.Toast.LENGTH_SHORT).show()
        }.apply { layoutParams = android.widget.LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = Ui.dp(a, 6) } })
        row.addView(UiKit.secondary(a, "↗ Share") {
            try { a.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, MdRender.plain(text)), "Share")) } catch (_: Exception) {}
        }.apply { layoutParams = android.widget.LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = Ui.dp(a, 6) } })
        foot.addView(row)
        d.setContentView(root)
        d.show()
        return d
    }
}
