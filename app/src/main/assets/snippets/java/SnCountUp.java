package __PKG__;

import android.animation.ValueAnimator;
import android.view.animation.DecelerateInterpolator;
import android.widget.TextView;

/** Animates an integer in a TextView. */
public final class SnCountUp {
    private SnCountUp() {}

    public static ValueAnimator run(final TextView tv, int from, int to, long ms) {
        ValueAnimator va = ValueAnimator.ofInt(from, to);
        va.setDuration(ms);
        va.setInterpolator(new DecelerateInterpolator());
        va.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                tv.setText(String.valueOf(a.getAnimatedValue()));
            }
        });
        va.start();
        return va;
    }
}
