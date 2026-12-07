package __PKG__

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object SnDatesKt {
    fun now(pattern: String = "dd MMM yyyy, hh:mm a"): String = format(System.currentTimeMillis(), pattern)

    fun format(millis: Long, pattern: String): String = SimpleDateFormat(pattern, Locale.getDefault()).format(Date(millis))

    fun ago(millis: Long): String {
        val s = (System.currentTimeMillis() - millis) / 1000
        return when {
            s < 60 -> "abhi"
            s < 3600 -> "${s / 60} min pehle"
            s < 86400 -> "${s / 3600} ghante pehle"
            else -> "${s / 86400} din pehle"
        }
    }

    fun mmss(sec: Long) = String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60)

    fun greeting(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
        in 5..11 -> "Good morning ☀️"
        in 12..16 -> "Good afternoon 🌤"
        in 17..20 -> "Good evening 🌆"
        else -> "Good night 🌙"
    }
}
