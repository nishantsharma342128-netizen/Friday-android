package __PKG__;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Home screen made by ISHA App Mixer (JARVIS): a button for every screen you picked. */
public class MainActivity extends Activity {
    static final String[][] ITEMS = {
/*@ITEMS*/
    };
    static final boolean TABS = __TABS__;
    private SharedPreferences prefs;
    private boolean darkAtStart;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        darkAtStart = UiKit.isDark(this);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
/*@GATE*/
        setContentView(R.layout.mx_home);
        findViewById(R.id.mx_theme).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { UiKit.toggleDark(MainActivity.this); }
        });
        ((TextView) findViewById(R.id.mx_theme)).setText(darkAtStart ? "☀️" : "🌙");
        ((TextView) findViewById(R.id.mx_sub)).setText(ITEMS.length + " screens · kisi pe tap karo ✨");
        LinearLayout grid = (LinearLayout) findViewById(R.id.mx_grid);
        for (int i = 0; i < ITEMS.length; i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.addView(card(ITEMS[i], i), cell());
            if (i + 1 < ITEMS.length) row.addView(card(ITEMS[i + 1], i + 1), cell());
            else row.addView(new View(this), cell());
            grid.addView(row);
        }
        LinearLayout tabs = (LinearLayout) findViewById(R.id.mx_tabs);
        if (TABS && ITEMS.length > 0) {
            tabs.setVisibility(View.VISIBLE);
            tabs.addView(tab(new String[]{"home", "🏠", "Home"}, true), tabCell());
            for (int i = 0; i < ITEMS.length && i < 4; i++) tabs.addView(tab(ITEMS[i], false), tabCell());
        }
        UiKit.polish(this);
    }

    @Override
    protected void onRestart() {
        super.onRestart();
        if (UiKit.isDark(this) != darkAtStart) recreate();
    }

    private LinearLayout.LayoutParams cell() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(6), dp(6), dp(6), dp(6));
        return lp;
    }

    private LinearLayout.LayoutParams tabCell() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(3), 0, dp(3), 0);
        return lp;
    }

    private int attrColor(int attr) {
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(attr, tv, true);
        return tv.data;
    }

    /** A feature card: emoji tile, title, "Kholo →". */
    private View card(final String[] item, int index) {
        LinearLayout c = new LinearLayout(this, null, 0, R.style.Kit_Card_Clickable);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(16), dp(16), dp(18));
        TextView e = new TextView(this, null, 0, R.style.Kit_IconTile);
        e.setText(item[1]);
        e.setGravity(Gravity.CENTER);
        c.addView(e, new LinearLayout.LayoutParams(dp(52), dp(52)));
        TextView t = new TextView(this, null, 0, R.style.Kit_Subtitle);
        t.setText(item[2]);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tl.topMargin = dp(14);
        c.addView(t, tl);
        TextView s = new TextView(this, null, 0, R.style.Kit_Caption);
        s.setText("Kholo  →");
        c.addView(s);
        c.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { open(item[0]); }
        });
        UiKit.press(c);
        UiKit.enter(c, 60L * index);
        return c;
    }

    private TextView tab(final String[] item, boolean selected) {
        TextView b = new TextView(this, null, 0, R.style.Kit_Tab);
        b.setText(item[1] + "\n" + item[2]);
        b.setGravity(Gravity.CENTER);
        b.setClickable(true);
        if (selected) {
            b.setBackgroundResource(R.drawable.kit_tab_selected);
            b.setTextColor(attrColor(R.attr.kitPrimary));
        }
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (!"home".equals(item[0])) open(item[0]); }
        });
        return b;
    }

    private void open(String id) {
        Class<?> c = target(id);
        if (c == null) return;
        startActivity(new Intent(this, c));
        if (TABS) overridePendingTransition(0, 0);
    }

    private Class<?> target(String id) {
/*@ROUTES*/
        return null;
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
}
