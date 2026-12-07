package __PKG__

import android.app.Activity
import android.content.SharedPreferences
import android.os.Bundle
import android.util.TypedValue
import android.widget.ProgressBar
import android.view.View
import android.widget.Button
import android.widget.TextView

/** ❓ Quiz: GK sawaal, 4 options, score aur best score save. */
class MxQuizActivity : Activity() {
    private class Q(val text: String, val options: List<String>, val answer: Int)

    private val questions = listOf(
        Q("India ki rajdhani kya hai?", listOf("Mumbai", "New Delhi", "Kolkata", "Chennai"), 1),
        Q("Normal saal mein kitne din hote hain?", listOf("360", "365", "366", "364"), 1),
        Q("Sabse bada planet kaunsa hai?", listOf("Earth", "Mars", "Jupiter", "Saturn"), 2),
        Q("Android kis company ka hai?", listOf("Apple", "Microsoft", "Google", "Nokia"), 2),
        Q("Taj Mahal kis shehar mein hai?", listOf("Delhi", "Agra", "Jaipur", "Lucknow"), 1),
        Q("Paani ka formula kya hai?", listOf("CO2", "H2O", "O2", "NaCl"), 1),
        Q("Cricket team mein kitne khiladi khelte hain?", listOf("9", "10", "11", "12"), 2),
        Q("Bharat ka rashtriya pakshi kaunsa hai?", listOf("Tota", "Mor", "Kabootar", "Chidiya"), 1),
        Q("12 × 12 kitna hota hai?", listOf("124", "144", "132", "154"), 1),
        Q("Computer ka 'dimaag' kise kehte hain?", listOf("RAM", "CPU", "Mouse", "Monitor"), 1)
    )

    private lateinit var prefs: SharedPreferences
    private var order: List<Int> = emptyList()
    private var pos = 0
    private var score = 0
    private var answered = false
    private lateinit var opts: List<Button>
    private lateinit var progress: TextView
    private lateinit var question: TextView
    private lateinit var feedback: TextView
    private lateinit var best: TextView
    private lateinit var next: Button
    private lateinit var bar: ProgressBar
    private lateinit var play: View
    private lateinit var result: View

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = getSharedPreferences("app", MODE_PRIVATE)
        UiKit.theme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.mx_quiz)
        UiKit.polish(this)
        findViewById<View>(R.id.mx_back).setOnClickListener { finish() }
        progress = findViewById<TextView>(R.id.mx_quiz_progress)
        question = findViewById<TextView>(R.id.mx_quiz_question)
        feedback = findViewById<TextView>(R.id.mx_quiz_feedback)
        best = findViewById<TextView>(R.id.mx_quiz_best)
        next = findViewById<Button>(R.id.mx_quiz_next)
        bar = findViewById<ProgressBar>(R.id.mx_quiz_bar)
        play = findViewById<View>(R.id.mx_quiz_play)
        result = findViewById<View>(R.id.mx_quiz_result)
        opts = listOf(R.id.mx_quiz_opt1, R.id.mx_quiz_opt2, R.id.mx_quiz_opt3, R.id.mx_quiz_opt4).map { findViewById<Button>(it) }
        opts.forEachIndexed { i, b -> b.setOnClickListener { answer(i) } }
        next.setOnClickListener {
            pos++
            if (pos >= order.size) finishQuiz() else showQuestion()
        }
        findViewById<View>(R.id.mx_quiz_restart).setOnClickListener { start() }
        start()
    }

    private fun start() {
        order = questions.indices.shuffled()
        pos = 0
        score = 0
        play.visibility = View.VISIBLE
        result.visibility = View.GONE
        showQuestion()
    }

    private fun bestScore() = prefs.getInt("mx_quiz_best", 0)

    private fun showQuestion() {
        val q = questions[order[pos]]
        answered = false
        progress.text = "Sawaal ${pos + 1} / ${order.size}   ·   Score: $score"
        question.text = q.text
        opts.forEachIndexed { i, b ->
            b.text = "${'A' + i})  ${q.options[i]}"
            b.isEnabled = true
            b.setBackgroundResource(R.drawable.kit_btn_outline)
            b.setTextColor(attrColor(R.attr.kitPrimary))
            UiKit.enter(b, 40L * i)
        }
        bar.progress = pos * 100 / order.size
        feedback.text = ""
        next.visibility = View.INVISIBLE
        best.text = "🏆 Best score: ${bestScore()} / ${questions.size}"
    }

    private fun answer(choice: Int) {
        if (answered) return
        answered = true
        val q = questions[order[pos]]
        opts.forEach { it.isEnabled = false }
        opts[q.answer].text = "✅  ${q.options[q.answer]}"
        opts[q.answer].setBackgroundResource(R.drawable.kit_btn)
        opts[q.answer].setTextColor(attrColor(R.attr.kitOnPrimary))
        UiKit.pop(opts[q.answer])
        if (choice == q.answer) {
            score++
            feedback.text = "✅ Sahi jawab! Shabaash"
        } else {
            opts[choice].text = "❌  ${q.options[choice]}"
            opts[choice].setBackgroundResource(R.drawable.kit_btn_danger)
            opts[choice].setTextColor(0xFFFFFFFF.toInt())
            feedback.text = "❌ Galat — sahi jawab: ${q.options[q.answer]}"
        }
        progress.text = "Sawaal ${pos + 1} / ${order.size}   ·   Score: $score"
        next.text = if (pos + 1 >= order.size) "Result dekho 🏁" else "Agla ➡"
        next.visibility = View.VISIBLE
        bar.progress = (pos + 1) * 100 / order.size
    }

    private fun finishQuiz() {
        val total = order.size
        val oldBest = bestScore()
        val record = score > oldBest
        if (record) prefs.edit().putInt("mx_quiz_best", score).apply()
        play.visibility = View.GONE
        result.visibility = View.VISIBLE
        UiKit.enter(result, 0)
        UiKit.pop(findViewById(R.id.mx_quiz_result_emoji))
        findViewById<TextView>(R.id.mx_quiz_result_emoji).text = when {
            score == total -> "🏆"
            score * 2 >= total -> "🎉"
            else -> "💪"
        }
        findViewById<TextView>(R.id.mx_quiz_result_score).text = "$score / $total"
        var msg = when {
            score == total -> "Full marks! Tum genius ho"
            score * 2 >= total -> "Badhiya khela!"
            else -> "Koi baat nahi, phir try karo"
        }
        if (record) msg += "\nNaya best score! 🎊"
        findViewById<TextView>(R.id.mx_quiz_result_msg).text = msg
        best.text = "🏆 Best score: ${maxOf(oldBest, score)} / $total"
    }
    private fun attrColor(attr: Int): Int {
        val tv = TypedValue()
        theme.resolveAttribute(attr, tv, true)
        return tv.data
    }
}
