package __PKG__

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.view.View
import android.view.animation.OvershootInterpolator

object SnAnimsKt {
    fun fadeIn(v: View, ms: Long = 300) {
        v.alpha = 0f
        v.visibility = View.VISIBLE
        v.animate().alpha(1f).setDuration(ms).start()
    }

    fun fadeOut(v: View) {
        v.animate().alpha(0f).setDuration(250).withEndAction { v.visibility = View.GONE }.start()
    }

    fun shake(v: View) {
        ObjectAnimator.ofFloat(v, "translationX", 0f, 25f, -25f, 18f, -18f, 8f, -8f, 0f).setDuration(450).start()
    }

    fun pulse(v: View) {
        AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(v, "scaleX", 1f, 1.15f, 1f),
                ObjectAnimator.ofFloat(v, "scaleY", 1f, 1.15f, 1f)
            )
            duration = 300
            start()
        }
    }

    fun popIn(v: View) {
        v.scaleX = 0f
        v.scaleY = 0f
        v.animate().scaleX(1f).scaleY(1f).setInterpolator(OvershootInterpolator()).setDuration(350).start()
    }

    fun slideUp(v: View) {
        v.translationY = 200f
        v.alpha = 0f
        v.animate().translationY(0f).alpha(1f).setDuration(350).start()
    }
}
