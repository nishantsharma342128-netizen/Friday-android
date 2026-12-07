package __PKG__;

import android.graphics.Typeface;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** BaseAdapter that builds two-line rows in code (no layout file needed). */
public final class SnCardAdapter extends BaseAdapter {
    private final List<String[]> rows = new ArrayList<>();

    public void add(String title, String sub) { rows.add(new String[]{title, sub}); notifyDataSetChanged(); }

    public void remove(int pos) { rows.remove(pos); notifyDataSetChanged(); }

    @Override public int getCount() { return rows.size(); }
    @Override public Object getItem(int p) { return rows.get(p); }
    @Override public long getItemId(int p) { return p; }

    @Override public View getView(int pos, View convert, ViewGroup parent) {
        LinearLayout box;
        if (convert instanceof LinearLayout) {
            box = (LinearLayout) convert;
        } else {
            box = new LinearLayout(parent.getContext());
            box.setOrientation(LinearLayout.VERTICAL);
            int p = (int) (14 * parent.getResources().getDisplayMetrics().density);
            box.setPadding(p, p, p, p);
            TextView t = new TextView(parent.getContext());
            t.setTextSize(17);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            TextView s = new TextView(parent.getContext());
            s.setTextSize(13);
            s.setAlpha(0.7f);
            box.addView(t);
            box.addView(s);
        }
        ((TextView) box.getChildAt(0)).setText(rows.get(pos)[0]);
        ((TextView) box.getChildAt(1)).setText(rows.get(pos)[1]);
        return box;
    }
}
