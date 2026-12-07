package __PKG__

import android.graphics.drawable.GradientDrawable
import android.view.View

object SnGradientKt {
    fun apply(v: View, start: Int, end: Int, radiusDp: Float = 16f) {
        v.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(start, end)).apply {
            cornerRadius = radiusDp * v.resources.displayMetrics.density
        }
    }

    fun rounded(v: View, color: Int, radiusDp: Float = 12f, strokeColor: Int? = null) {
        val d = v.resources.displayMetrics.density
        v.background = GradientDrawable().apply {
            setColor(color)
            cornerRadius = radiusDp * d
            strokeColor?.let { setStroke((2 * d).toInt(), it) }
        }
    }
}
