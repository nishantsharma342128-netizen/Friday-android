package __PKG__;

import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.view.View;
import android.view.animation.OvershootInterpolator;

/** One-line ObjectAnimator effects. */
public final class SnViewAnims {
    private SnViewAnims() {}

    public static void fadeIn(View v) {
        v.setAlpha(0f);
        v.setVisibility(View.VISIBLE);
        v.animate().alpha(1f).setDuration(300).start();
    }

    public static void fadeOut(final View v) {
        v.animate().alpha(0f).setDuration(250).withEndAction(new Runnable() {
            @Override public void run() { v.setVisibility(View.GONE); }
        }).start();
    }

    public static void pulse(View v) {
        AnimatorSet s = new AnimatorSet();
        s.playTogether(ObjectAnimator.ofFloat(v, "scaleX", 1f, 1.15f, 1f),
                ObjectAnimator.ofFloat(v, "scaleY", 1f, 1.15f, 1f));
        s.setDuration(300);
        s.start();
    }

    public static void shake(View v) {
        ObjectAnimator.ofFloat(v, "translationX", 0, 25, -25, 18, -18, 8, -8, 0).setDuration(450).start();
    }

    public static void popIn(View v) {
        v.setScaleX(0f);
        v.setScaleY(0f);
        v.animate().scaleX(1f).scaleY(1f).setInterpolator(new OvershootInterpolator()).setDuration(350).start();
    }

    public static void spin(View v) { ObjectAnimator.ofFloat(v, "rotation", 0f, 360f).setDuration(600).start(); }
}
