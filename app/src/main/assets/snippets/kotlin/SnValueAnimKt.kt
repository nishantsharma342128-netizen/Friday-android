package __PKG__

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.view.View
import android.widget.TextView

object SnValueAnimKt {
    fun countUp(tv: TextView, from: Int, to: Int, ms: Long = 1000) {
        ValueAnimator.ofInt(from, to).apply {
            duration = ms
            addUpdateListener { tv.text = it.animatedValue.toString() }
            start()
        }
    }

    fun fadeColor(v: View, fromColor: Int, toColor: Int, ms: Long = 600) {
        ValueAnimator.ofObject(ArgbEvaluator(), fromColor, toColor).apply {
            duration = ms
            addUpdateListener { v.setBackgroundColor(it.animatedValue as Int) }
            start()
        }
    }
}
