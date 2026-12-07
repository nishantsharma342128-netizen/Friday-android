package __PKG__

/** Pure-Kotlin quiz logic; plug into any UI. */
class SnQuizKt(questions: List<Q>) {
    data class Q(val text: String, val options: List<String>, val correct: Int)

    private val list = questions.shuffled()
    var index = 0
        private set
    var score = 0
        private set

    fun current(): Q? = list.getOrNull(index)
    val finished get() = index >= list.size
    val total get() = list.size

    /** Returns true if the chosen option was right. */
    fun answer(option: Int): Boolean {
        val q = current() ?: return false
        val ok = option == q.correct
        if (ok) score++
        index++
        return ok
    }

    fun resultText() = "Score: $score / $total " + when {
        score == total -> "🏆 Perfect!"
        score * 2 >= total -> "👍 Badhiya"
        else -> "📚 Aur practice karo"
    }

    companion object {
        fun sample() = listOf(
            Q("Bharat ki rajdhani?", listOf("Mumbai", "Delhi", "Kolkata", "Chennai"), 1),
            Q("2 + 2 x 2 = ?", listOf("8", "6", "4", "10"), 1),
            Q("Android kis company ka hai?", listOf("Apple", "Microsoft", "Google", "Samsung"), 2)
        )
    }
}
