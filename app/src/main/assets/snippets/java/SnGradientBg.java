package __PKG__;

import android.graphics.drawable.GradientDrawable;
import android.view.View;

/** Rounded gradient / solid backgrounds created in code. */
public final class SnGradientBg {
    private SnGradientBg() {}

    public static void apply(View v, int startColor, int endColor, float radiusDp) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{startColor, endColor});
        g.setCornerRadius(radiusDp * v.getResources().getDisplayMetrics().density);
        v.setBackground(g);
    }

    public static void rounded(View v, int color, float radiusDp, int strokeColor) {
        float d = v.getResources().getDisplayMetrics().density;
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusDp * d);
        if (strokeColor != 0) g.setStroke(Math.round(2 * d), strokeColor);
        v.setBackground(g);
    }
}
