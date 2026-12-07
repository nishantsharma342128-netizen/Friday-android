package __PKG__

import android.app.Activity
import android.content.SharedPreferences
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.TextView
import java.math.BigDecimal
import java.math.MathContext

/** 🧮 Calculator: + − × ÷ %, chaining (2 + 3 × 4 = step by step), 0 se divide pe message. */
class MxCalcActivity : Activity() {
    private lateinit var prefs: SharedPreferences
    private lateinit var display: TextView
    private lateinit var expr: TextView
    private var cur = "0"
    private var acc = 0.0
    private var op: String? = null
    private var fresh = true

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = getSharedPreferences("app", MODE_PRIVATE)
        UiKit.theme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.mx_calc)
        UiKit.polish(this)
        findViewById<View>(R.id.mx_back).setOnClickListener { finish() }
        display = findViewById<TextView>(R.id.mx_calc_display)
        expr = findViewById<TextView>(R.id.mx_calc_expr)
        val buttons = intArrayOf(R.id.mx_calc_clear, R.id.mx_calc_del, R.id.mx_calc_pct, R.id.mx_calc_div, R.id.mx_calc_b7, R.id.mx_calc_b8, R.id.mx_calc_b9, R.id.mx_calc_mul, R.id.mx_calc_b4, R.id.mx_calc_b5, R.id.mx_calc_b6, R.id.mx_calc_sub, R.id.mx_calc_b1, R.id.mx_calc_b2, R.id.mx_calc_b3, R.id.mx_calc_add, R.id.mx_calc_b0, R.id.mx_calc_dot, R.id.mx_calc_eq)
        for (id in buttons) {
            findViewById<Button>(id).setOnClickListener { v -> press((v as Button).text.toString()) }
        }
        val last = prefs.getString("mx_calc_last", "") ?: ""
        if (last.isNotEmpty()) expr.text = "Pichhla: $last"
        display.text = cur
    }

    private fun reset() {
        cur = "0"
        acc = 0.0
        op = null
        fresh = true
    }

    private fun press(k: String) {
        when {
            k.length == 1 && k[0].isDigit() -> {
                if (fresh || cur == "0") cur = k else if (cur.length < 15) cur += k
                fresh = false
            }
            k == "." -> {
                if (fresh) {
                    cur = "0."
                    fresh = false
                } else if (!cur.contains(".")) cur += "."
            }
            k == "C" -> {
                reset()
                expr.text = ""
            }
            k == "⌫" -> if (!fresh) {
                cur = if (cur.length > 1) cur.dropLast(1) else "0"
                if (cur == "-" || cur.isEmpty()) cur = "0"
            }
            k == "%" -> {
                val v = parse(cur)
                cur = fmt(if (op == "+" || op == "−") acc * v / 100.0 else v / 100.0)
                fresh = false
            }
            k == "=" -> {
                val o = op ?: return
                val left = fmt(acc)
                val r = apply(acc, o, parse(cur)) ?: return
                val line = "$left $o $cur = ${fmt(r)}"
                expr.text = line
                prefs.edit().putString("mx_calc_last", line).apply()
                cur = fmt(r)
                acc = r
                op = null
                fresh = true
            }
            else -> { // + − × ÷
                val o = op
                if (o != null && !fresh) {
                    val r = apply(acc, o, parse(cur)) ?: return
                    acc = r
                    cur = fmt(r)
                } else if (o == null) {
                    acc = parse(cur)
                }
                op = k
                fresh = true
                expr.text = "${fmt(acc)} $k"
            }
        }
        display.text = cur
        if (k == "=") UiKit.pop(display)
    }

    private fun fail(msg: String): Double? {
        expr.text = msg
        reset()
        display.text = "Error"
        return null
    }

    private fun apply(a: Double, o: String, b: Double): Double? {
        val r = when (o) {
            "+" -> a + b
            "−" -> a - b
            "×" -> a * b
            else -> {
                if (b == 0.0) return fail("0 se divide nahi hota 🙅")
                a / b
            }
        }
        if (r.isNaN() || r.isInfinite()) return fail("Number bahut bada ho gaya")
        return r
    }

    private fun parse(s: String): Double = s.toDoubleOrNull() ?: 0.0

    private fun fmt(v: Double): String {
        if (v == Math.rint(v) && Math.abs(v) < 1e15) return v.toLong().toString()
        val s = BigDecimal(v).round(MathContext(12)).stripTrailingZeros().toPlainString()
        return if (s.length > 18) v.toString() else s
    }
}
