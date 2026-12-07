package __PKG__

import android.app.Activity
import android.content.SharedPreferences
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.TextView
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var display: TextView
    private lateinit var history: TextView
    private lateinit var prefs: SharedPreferences
    private var expr = ""
    private var justEvaluated = false

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = getSharedPreferences("app", MODE_PRIVATE)
        UiKit.theme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        display = findViewById<TextView>(R.id.display)
        history = findViewById<TextView>(R.id.history)
        val keys = intArrayOf(
            R.id.b0, R.id.b1, R.id.b2, R.id.b3, R.id.b4, R.id.b5, R.id.b6, R.id.b7, R.id.b8, R.id.b9,
            R.id.bDot, R.id.bPlus, R.id.bMinus, R.id.bMul, R.id.bDiv, R.id.bPercent
        )
        val append = View.OnClickListener { v -> press((v as Button).text.toString()) }
        for (id in keys) findViewById<View>(id).setOnClickListener(append)
        findViewById<View>(R.id.bClear).setOnClickListener {
            expr = ""
            history.text = ""
            show()
        }
        findViewById<View>(R.id.bBack).setOnClickListener {
            if (expr.isNotEmpty()) expr = expr.dropLast(1)
            show()
        }
        findViewById<View>(R.id.bEquals).setOnClickListener { evaluate() }
        findViewById<View>(R.id.bTheme).setOnClickListener { UiKit.toggleDark(this) }
        expr = savedInstanceState?.getString("expr", "") ?: ""
        show()
        UiKit.polish(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("expr", expr)
    }

    private fun press(key: String) {
        val k = key.replace("×", "*").replace("÷", "/").replace("−", "-")
        val op = k in OPS
        if (justEvaluated && !op) expr = ""
        justEvaluated = false
        if (op && expr.isNotEmpty() && expr.last() in OPS) expr = expr.dropLast(1)
        if (op && expr.isEmpty() && k != "-") return
        expr += k
        show()
    }

    private fun evaluate() {
        if (expr.isEmpty()) return
        try {
            val r = Parser(expr).parse()
            history.text = pretty(expr) + " ="
            expr = format(r)
            justEvaluated = true
            show()
            UiKit.pop(display)
            return
        } catch (e: Exception) {
            history.text = getString(R.string.error)
            UiKit.snack(this, getString(R.string.error))
        }
        show()
    }

    private fun show() {
        display.text = if (expr.isEmpty()) "0" else pretty(expr)
    }

    companion object {
        private const val OPS = "+-*/%"

        fun pretty(s: String): String = s.replace("*", "×").replace("/", "÷")

        fun format(d: Double): String {
            if (d.isNaN() || d.isInfinite()) return "0"
            if (d == Math.rint(d) && Math.abs(d) < 1e15) return d.toLong().toString()
            return String.format(Locale.US, "%.8f", d).trimEnd('0').trimEnd('.')
        }
    }

    /** Chhota parser: + - * / % aur unary minus. */
    private class Parser(private val s: String) {
        private var pos = 0

        fun parse(): Double {
            val v = expr()
            if (pos != s.length) throw IllegalArgumentException("bad input")
            return v
        }

        private fun expr(): Double {
            var v = term()
            while (pos < s.length) {
                when (s[pos]) {
                    '+' -> { pos++; v += term() }
                    '-' -> { pos++; v -= term() }
                    else -> return v
                }
            }
            return v
        }

        private fun term(): Double {
            var v = factor()
            while (pos < s.length) {
                when (s[pos]) {
                    '*' -> { pos++; v *= factor() }
                    '/' -> {
                        pos++
                        val d = factor()
                        if (d == 0.0) throw ArithmeticException("div0")
                        v /= d
                    }
                    '%' -> { pos++; v /= 100.0 }
                    else -> return v
                }
            }
            return v
        }

        private fun factor(): Double {
            if (pos < s.length && s[pos] == '-') {
                pos++
                return -factor()
            }
            val start = pos
            while (pos < s.length && (s[pos].isDigit() || s[pos] == '.')) pos++
            if (start == pos) throw IllegalArgumentException("number expected")
            return s.substring(start, pos).toDouble()
        }
    }
}
