package __PKG__

import java.text.NumberFormat
import java.util.Locale

object SnStringKt {
    fun titleCase(s: String) = s.split(" ").joinToString(" ") { w ->
        w.lowercase().replaceFirstChar { it.uppercase() }
    }

    fun rupees(amount: Double): String = NumberFormat.getCurrencyInstance(Locale("en", "IN")).format(amount)

    fun wordCount(s: String) = s.trim().split(Regex("\\s+")).count { it.isNotEmpty() }

    fun isPalindrome(s: String): Boolean {
        val clean = s.lowercase().filter { it.isLetterOrDigit() }
        return clean == clean.reversed()
    }

    fun initials(name: String) = name.trim().split(" ").filter { it.isNotEmpty() }.take(2)
        .joinToString("") { it.first().uppercase() }

    fun shorten(s: String, max: Int) = if (s.length <= max) s else s.take(max - 1) + "…"
}
