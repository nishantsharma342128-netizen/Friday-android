package __PKG__;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.AdapterView;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * ISHA Design Kit helpers (no libraries). Call UiKit.theme(this) before super.onCreate(),
 * and UiKit.polish(this) after setContentView(): pressed buttons/cards shrink a little,
 * screens fade + slide in. UiKit.snack(this, "Saved") shows a rounded message at the bottom.
 */
public final class UiKit {
    private UiKit() { }

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("app", Context.MODE_PRIVATE);
    }

    /** Dark if the user chose it (◐), otherwise follow the phone. */
    public static boolean isDark(Context c) {
        SharedPreferences p = prefs(c);
        if (p.contains("dark")) return p.getBoolean("dark", false);
        int night = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return night == Configuration.UI_MODE_NIGHT_YES;
    }

    /** Call before super.onCreate(). */
    public static void theme(Activity a) {
        a.setTheme(isDark(a) ? R.style.AppTheme_Dark : R.style.KitLight);
    }

    public static void toggleDark(Activity a) {
        prefs(a).edit().putBoolean("dark", !isDark(a)).apply();
        a.recreate();
    }

    public static int dp(Context c, float v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
    }

    /** Press feedback + entrance animation for the whole screen. Call after setContentView(). */
    public static void polish(Activity a) {
        ViewGroup content = (ViewGroup) a.findViewById(android.R.id.content);
        if (content == null) return;
        pressAll(content);
        View root = content.getChildCount() > 0 ? content.getChildAt(0) : null;
        if (root instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) root;
            for (int i = 0; i < g.getChildCount(); i++) enter(g.getChildAt(i), 40 * i);
        } else if (root != null) {
            enter(root, 0);
        }
    }

    /** Every clickable view in the tree shrinks a little while pressed. */
    public static void pressAll(View v) {
        if (v instanceof AdapterView) return;
        if (v.isClickable() && !(v instanceof ViewGroup && ((ViewGroup) v).getChildCount() > 6)) press(v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) pressAll(g.getChildAt(i));
        }
    }

    public static void press(final View v) {
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View view, MotionEvent e) {
                int act = e.getActionMasked();
                if (act == MotionEvent.ACTION_DOWN) {
                    view.animate().scaleX(0.96f).scaleY(0.96f).setDuration(90).start();
                } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                    view.animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(new OvershootInterpolator(2f)).start();
                }
                return false;
            }
        });
    }

    /** Fade + slide up. */
    public static void enter(View v, long delayMs) {
        v.setAlpha(0f);
        v.setTranslationY(dp(v.getContext(), 18));
        v.animate().alpha(1f).translationY(0f).setStartDelay(delayMs).setDuration(320)
                .setInterpolator(new DecelerateInterpolator(1.6f)).start();
    }

    /** Small pop (e.g. a counter number changing). */
    public static void pop(View v) {
        v.setScaleX(0.85f);
        v.setScaleY(0.85f);
        v.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(new OvershootInterpolator(3f)).start();
    }

    /** A rounded message that slides up from the bottom (nicer than a Toast). */
    public static void snack(Activity a, CharSequence text) {
        final FrameLayout content = (FrameLayout) a.findViewById(android.R.id.content);
        if (content == null) return;
        final TextView t = new TextView(a);
        t.setText(text);
        t.setTextColor(0xFFFFFFFF);
        t.setTextSize(14);
        t.setPadding(dp(a, 20), dp(a, 14), dp(a, 20), dp(a, 14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF01E293B);
        bg.setCornerRadius(dp(a, 16));
        t.setBackground(bg);
        t.setElevation(dp(a, 10));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        lp.setMargins(dp(a, 16), 0, dp(a, 16), dp(a, 24));
        content.addView(t, lp);
        t.setTranslationY(dp(a, 80));
        t.setAlpha(0f);
        t.animate().translationY(0f).alpha(1f).setDuration(250).start();
        t.postDelayed(new Runnable() {
            @Override public void run() {
                t.animate().translationY(dp(t.getContext(), 80)).alpha(0f).setDuration(220).withEndAction(new Runnable() {
                    @Override public void run() { content.removeView(t); }
                }).start();
            }
        }, 2200);
    }

    /** A list row built in code: emoji avatar circle, title, subtitle, chevron. */
    public static LinearLayout row(Context c, String emoji, String title, String subtitle, boolean chevron) {
        LinearLayout row = new LinearLayout(c, null, 0, R.style.Kit_ListRow);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(c, 72));
        row.setClickable(true);
        row.setFocusable(true);
        TextView av = new TextView(c, null, 0, R.style.Kit_Avatar);
        av.setText(emoji);
        av.setGravity(Gravity.CENTER);
        row.addView(av, new LinearLayout.LayoutParams(dp(c, 46), dp(c, 46)));
        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tl.leftMargin = dp(c, 14);
        TextView t1 = new TextView(c, null, 0, R.style.Kit_Subtitle);
        t1.setText(title);
        texts.addView(t1);
        if (subtitle != null && subtitle.length() > 0) {
            TextView t2 = new TextView(c, null, 0, R.style.Kit_Caption);
            t2.setText(subtitle);
            texts.addView(t2);
        }
        row.addView(texts, tl);
        if (chevron) {
            ImageView ch = new ImageView(c);
            ch.setImageResource(R.drawable.kit_ic_chevron);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(dp(c, 20), dp(c, 20));
            cl.leftMargin = dp(c, 8);
            row.addView(ch, cl);
        }
        press(row);
        return row;
    }

    /** Empty state: big emoji in a soft circle, title, hint. */
    public static LinearLayout empty(Context c, String emoji, String title, String text) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(c, 24), dp(c, 32), dp(c, 24), dp(c, 32));
        TextView e = new TextView(c, null, 0, R.style.Kit_EmptyEmoji);
        e.setText(emoji);
        e.setGravity(Gravity.CENTER);
        box.addView(e, new LinearLayout.LayoutParams(dp(c, 112), dp(c, 112)));
        TextView t = new TextView(c, null, 0, R.style.Kit_EmptyTitle);
        t.setText(title);
        t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tp.topMargin = dp(c, 16);
        box.addView(t, tp);
        TextView s = new TextView(c, null, 0, R.style.Kit_EmptyText);
        s.setText(text);
        s.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sp.topMargin = dp(c, 6);
        box.addView(s, sp);
        return box;
    }

    /** A card container (rounded, soft shadow) built in code. */
    public static LinearLayout card(Context c) {
        LinearLayout card = new LinearLayout(c, null, 0, R.style.Kit_Card);
        card.setOrientation(LinearLayout.VERTICAL);
        int p = dp(c, 16);
        card.setPadding(p, p, p, p + dp(c, 2));
        return card;
    }
}
